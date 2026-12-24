package app.liveinterpreter;

import android.app.Application;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import java.io.IOException;
import java.lang.Character.UnicodeScript;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONObject;

/** Owns the conversation: capture, uploads, ordering and translation. State lives on the main thread. */
public final class LiveApp extends Application {
    // Translation modes, as stored in "translationMode".
    static final int LOCAL = 0;
    static final int ORIGINAL = 1;
    static final int CLOUD = 2;
    static final int GEMMA = 3;

    static final int MAX_PENDING = 12;
    private static final String WAITING_FOR_PACK = "Waiting for the language pack…";
    private static final String ORIGINAL_ONLY = "Original only";

    static final class Entry {
        String text;
        final String hint;
        /** Up to four earlier lines, sent as context. */
        final ArrayList<String> previous;
        String source;
        String translated = "";
        String note = "";
        int parts = 1;
        /** The clip was cut mid-phrase, so the next clip belongs to the same line. */
        boolean more;
        boolean draft;
        boolean busy;
        boolean example;
        boolean google;
        boolean gemma;
        boolean luna;

        Entry(String text, String hint, ArrayDeque<String> context) {
            this.text = text;
            this.hint = hint;
            previous = new ArrayList<>(context);
            source = Language.source(text, hint);
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService audio = Executors.newFixedThreadPool(3);
    private final ExecutorService translation = Executors.newSingleThreadExecutor();
    final ExecutorService disk = Executors.newSingleThreadExecutor();

    SharedPreferences prefs;
    TranscriptStore store;
    CloudBudget budget;
    BackendClient backend;
    int mode;
    Runnable observer;
    Consumer<String> voice;
    Runnable serviceFinished;

    final ArrayList<Entry> entries = new ArrayList<>();
    private final ArrayDeque<String> context = new ArrayDeque<>();
    /** Clips are numbered as recorded. Results wait here until every earlier clip has arrived. */
    private final TreeMap<Long, Entry> received = new TreeMap<>();
    private final ArrayDeque<Entry> waiting = new ArrayDeque<>();
    private Entry partial;
    private long next;
    private long delivered;
    private long gap = -1;
    private int pendingText;
    private int settling;
    /** Raised to abandon every result still on its way. */
    private volatile long epoch;
    volatile long gemmaRetry;

    AudioCapture capture;
    int generation;
    boolean inService;
    boolean starting;
    boolean recording;
    boolean stopping;
    boolean finishing;
    private boolean muted;

    private LocalTranslation local;
    boolean prepared;
    boolean preparing;

    long started;
    boolean saving;
    boolean saveAfterStop;
    String lastError = "";

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("connection", 0);
        store = new TranscriptStore(this);
        budget = new CloudBudget(prefs);
        mode = prefs.getInt("translationMode", LOCAL);
        try {
            backend = new BackendClient(prefs.getString("endpoint", ""), prefs.getString("access", ""),
                    prefs.getBoolean("cloudflareWhisper", false));
            backend.supportsOpenAI = prefs.getBoolean("hasOpenAI", true);
            backend.supportsGemma = prefs.getBoolean("hasGemma", false);
        } catch (IllegalArgumentException e) {
            // Not set up yet.
        }
    }

    private void postIfCurrent(long requestEpoch, Runnable action) {
        main.post(() -> {
            if (requestEpoch == epoch) action.run();
        });
    }

    int pace() {
        return prefs.getInt("pace", SpeechGate.CONVERSATION);
    }

    boolean useLocalBackup() {
        return budget.reserveForSpeech() || SystemClock.elapsedRealtime() < gemmaRetry;
    }

    void sensitivity(int value) {
        prefs.edit().putInt("micMode", value).apply();
        if (capture != null) capture.setSensitivity(value);
    }

    long pending() {
        return next - delivered + pendingText;
    }

    int outstanding() {
        return (int) pending() + waiting.size();
    }

    boolean active() {
        return starting || capture != null;
    }

    void changed() {
        if (settling != 0) return;
        if (!active() && pending() == 0 && waiting.isEmpty()) finishing = false;
        if (observer != null) observer.run();
        if (saveAfterStop && !active() && pending() == 0) {
            saveAfterStop = false;
            save();
        }
    }

    void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    /** Adds a line that only holds a message. Repeats are ignored until speech gets through. */
    void error(String message) {
        if (message.equals(lastError)) return;
        lastError = message;
        Entry entry = new Entry("", "", context);
        entry.note = message;
        entries.add(entry);
        changed();
    }

    // Microphone

    void start(boolean background) {
        if (active() || backend == null || saveAfterStop || finishing) return;
        generation++;
        lastError = "";
        inService = background;
        if (mode == LOCAL && !prepared && !preparing) prepareModel();
        if (background) {
            starting = true;
            try {
                startForegroundService(new Intent(this, ListeningService.class)
                        .setAction(ListeningService.START)
                        .putExtra("generation", generation));
            } catch (RuntimeException e) {
                startupFailed();
            }
        } else {
            beginCapture();
        }
        changed();
    }

    void startupFailed() {
        inService = false;
        starting = false;
        error("Background listening unavailable. Check permissions or turn off screen-off listening.");
        changed();
    }

    void beginCapture() {
        starting = false;
        BackendClient client = backend;
        capture = new AudioCapture(pace(), epoch,
                (wav, more, clipEpoch) -> postIfCurrent(clipEpoch, () -> queuePhrase(client, wav, more)),
                () -> main.post(() -> {
                    recording = !stopping;
                    changed();
                }),
                error -> main.post(() -> captureFinished(error)));
        capture.setSensitivity(prefs.getInt("micMode", SpeechGate.AUTO));
        capture.setMuted(muted);
        capture.start();
    }

    private void captureFinished(String error) {
        inService = false;
        recording = false;
        stopping = false;
        if (delivered == next) finalizePartial();
        capture = null;
        if (serviceFinished != null) serviceFinished.run();
        if (error != null) error(error);
        changed();
    }

    void mute(boolean muted) {
        this.muted = muted;
        if (capture != null) capture.setMuted(muted);
    }

    void stop() {
        if (starting) {
            inService = false;
            starting = false;
            stopService(new Intent(this, ListeningService.class));
        }
        if (capture != null && !stopping) {
            stopping = true;
            recording = false;
            finishing = true;
            capture.stop();
        }
        changed();
    }

    // Transcription

    private void queuePhrase(BackendClient client, byte[] wav, boolean more) {
        if (next - delivered >= MAX_PENDING) {
            gap = next;
            error("The connection fell behind. Some speech was skipped.");
            return;
        }
        long clipEpoch = epoch;
        long clip = next++;
        changed();
        audio.execute(() -> transcribe(client, wav, more, clip, clipEpoch));
    }

    private void transcribe(BackendClient client, byte[] wav, boolean more, long clip, long clipEpoch) {
        if (clipEpoch != epoch) return;
        try {
            JSONObject result = client.transcribe(wav);
            if (client.cloudflareWhisper) budget.whisper(wav.length);
            if (clipEpoch != epoch) return;
            if (client.cloudflareWhisper && Language.wrongScript(result.optString("transcript"))) {
                result = client.retryMandarin(wav);
                budget.whisper(Math.min(BackendClient.MAX_WAV_BYTES, wav.length + BackendClient.ONSET_BYTES));
            }
            String transcript = result.optString("transcript").trim();
            String hint = result.optString("hint");
            postIfCurrent(clipEpoch, () -> receive(clip, transcript, hint, "", more));
        } catch (Exception e) {
            postIfCurrent(clipEpoch, () -> receive(clip, "", "", MainActivity.errorText(e), false));
        }
    }

    private void receive(long clip, String transcript, String hint, String error, boolean more) {
        if (clip < delivered) return;
        if (Language.wrongScript(transcript)) {
            error = "Couldn’t recognize this clip as Mandarin or English.";
            transcript = "";
        }
        settling++;
        try {
            deliver(clip, transcript, hint, error, more);
        } finally {
            settling--;
            changed();
        }
    }

    private void deliver(long clip, String transcript, String hint, String error, boolean more) {
        Entry result = new Entry(transcript, hint, new ArrayDeque<>());
        result.note = error;
        result.more = more;
        received.put(clip, result);
        for (Entry entry; (entry = received.remove(delivered)) != null; ) {
            delivered++;
            if (!entry.note.isEmpty() || entry.text.isEmpty()) {
                finalizePartial();
                if (!entry.note.isEmpty()) error(entry.note);
                continue;
            }
            lastError = "";
            if (started == 0) started = System.currentTimeMillis();
            append(entry);
            boolean continues = entry.more && delivered != gap
                    && partial.parts < (pace() == SpeechGate.LONG ? 3 : 2);
            if (continues) {
                partial.draft = true;
                partial.note = "Listening for the rest…";
            } else {
                finalizePartial();
            }
        }
        if (!active() && delivered == next) finalizePartial();
    }

    /** Joins the entry to the open line, or starts a new one. */
    private void append(Entry entry) {
        if (partial != null && (!partial.source.equals(entry.source) || entry.source.isEmpty()
                || partial.text.length() + entry.text.length() >= 2_400)) {
            finalizePartial();
        }
        if (partial == null) {
            partial = entry;
            entry.previous.addAll(context);
            entries.add(entry);
            return;
        }
        String before = partial.text;
        boolean latinJoin = UnicodeScript.of(before.codePointBefore(before.length())) == UnicodeScript.LATIN
                && UnicodeScript.of(entry.text.codePointAt(0)) == UnicodeScript.LATIN;
        boolean space = Language.ENGLISH.equals(entry.source) || latinJoin;
        partial.text = before + (space ? " " : "") + entry.text;
        partial.parts++;
    }

    private void remember(String line) {
        context.addLast(line);
        if (context.size() > 4) context.removeFirst();
    }

    /** Closes the open line and sends it for translation. */
    private void finalizePartial() {
        Entry entry = partial;
        if (entry == null) return;
        partial = null;
        entry.draft = false;
        entry.note = "";
        remember(entry.text);
        if (mode == CLOUD) {
            translate(entry, true, true);
        } else if (mode == GEMMA && !entry.source.isEmpty() && !useLocalBackup()) {
            request(entry, GEMMA, true);
        } else if ((mode == LOCAL || mode == GEMMA) && !entry.source.isEmpty()) {
            device(entry, true);
        }
    }

    // Translation

    private void device(Entry entry, boolean automatic) {
        if (prepared) {
            translate(entry, false, automatic);
            return;
        }
        if (mode == GEMMA && !preparing) prepareModel();
        if (preparing) {
            entry.note = WAITING_FOR_PACK;
            waiting.addLast(entry);
        } else {
            unavailable(entry);
        }
    }

    void prepareModel() {
        if (preparing || prepared) return;
        preparing = true;
        changed();
        try {
            if (local == null) local = new LocalTranslation();
            local.prepare().addOnCompleteListener(task -> modelReady(task.isSuccessful()));
        } catch (LinkageError | RuntimeException e) {
            modelReady(false);
        }
    }

    private void modelReady(boolean ready) {
        preparing = false;
        prepared = ready;
        while (!waiting.isEmpty()) {
            Entry entry = waiting.removeFirst();
            if (ready) translate(entry, false, false); else unavailable(entry);
        }
        if (!ready && mode == LOCAL) toast("Language pack unavailable. Retry on Wi-Fi in Settings.");
        changed();
    }

    void cancelWaiting() {
        while (!waiting.isEmpty()) waiting.removeFirst().note = ORIGINAL_ONLY;
    }

    private void unavailable(Entry entry) {
        entry.note = "Device translation unavailable. Try reconnecting on Wi-Fi.";
    }

    void translate(Entry entry, boolean cloud, boolean automatic) {
        request(entry, cloud ? CLOUD : LOCAL, automatic);
    }

    /** Automatic requests carry context and may be read aloud. Manual ones do neither. */
    private void request(Entry entry, int engine, boolean automatic) {
        boolean cloud = engine == CLOUD;
        if (cloud && backend != null && !backend.supportsOpenAI) return;
        if (entry.draft || entry.busy || entry.luna || backend == null || entry.example) return;
        if (pendingText >= MAX_PENDING) {
            if (entry.translated.isEmpty()) {
                entry.note = "Translation queue full · original kept";
            } else {
                toast("Try again in a moment.");
            }
            return;
        }
        if (cloud) waiting.remove(entry);
        pendingText++;
        entry.busy = true;
        entry.note = cloud ? "Luna…" : engine == GEMMA ? "Gemma…" : "Translating…";
        Job job = new Job(entry, engine, automatic);
        changed();
        translation.execute(() -> run(job));
    }

    /** A translation request, with everything the background thread needs. */
    private final class Job {
        final Entry entry;
        final int engine;
        final boolean automatic;
        final BackendClient client = backend;
        final long jobEpoch = epoch;
        final int jobGeneration = generation;
        final String text;
        final String source;
        final ArrayList<String> previous;

        Job(Entry entry, int engine, boolean automatic) {
            this.entry = entry;
            this.engine = engine;
            this.automatic = automatic;
            text = entry.text;
            source = entry.source;
            previous = automatic ? new ArrayList<>(entry.previous) : new ArrayList<>();
        }

        /** Still the same listening session, so the result may be read aloud. */
        boolean speakable() {
            return automatic && jobGeneration == generation;
        }
    }

    private void run(Job job) {
        if (job.jobEpoch != epoch) return;
        try {
            String source = job.source;
            String translated;
            if (job.engine == GEMMA) {
                if (useLocalBackup()) {
                    postIfCurrent(job.jobEpoch, () -> fallback(job));
                    return;
                }
                translated = gemma(job);
            } else if (job.engine == CLOUD) {
                JSONObject result = job.client.translate(job.text, job.entry.hint, job.previous);
                source = result.getString("sourceLanguage");
                translated = result.getString("translation");
            } else {
                translated = local.translate(source, job.text);
            }
            String finalSource = source;
            main.post(() -> translated(job, finalSource, translated));
        } catch (Exception | LinkageError e) {
            if (job.engine == GEMMA) {
                postIfCurrent(job.jobEpoch, () -> {
                    gemmaRetry = SystemClock.elapsedRealtime() + 60_000;
                    fallback(job);
                });
                return;
            }
            String message = job.engine == CLOUD && e instanceof Exception
                    ? MainActivity.errorText((Exception) e) : "Device translation unavailable";
            postIfCurrent(job.jobEpoch, () -> {
                job.entry.busy = false;
                job.entry.note = message;
                if (!job.entry.translated.isEmpty()) toast(message);
                pendingText--;
                changed();
            });
        }
    }

    private String gemma(Job job) throws Exception {
        JSONObject result = job.client.gemma(job.text, job.source, job.previous);
        String translated = result.getString("translation").trim();
        if (!result.getString("sourceLanguage").equals(job.source) || translated.isEmpty()) {
            throw new IOException();
        }
        long estimate = approxTokens(job.text) + 64;
        for (String line : job.previous) estimate += approxTokens(line) + 1;
        budget.gemma(result.optLong("inputTokens", estimate),
                result.optLong("outputTokens", approxTokens(translated) + 1));
        return translated;
    }

    private void translated(Job job, String source, String translated) {
        boolean cloud = job.engine == CLOUD;
        // Paid usage counts even if the result was cancelled.
        if (cloud) recordUsage(job.text, job.previous, translated);
        if (job.jobEpoch != epoch) return;
        Entry entry = job.entry;
        if (translated.isEmpty() || "skip".equals(source)) {
            entry.note = ORIGINAL_ONLY;
            if (!entry.translated.isEmpty()) toast("Luna kept the original.");
        } else {
            entry.source = source;
            entry.translated = translated;
            entry.google = job.engine == LOCAL;
            entry.gemma = job.engine == GEMMA;
            entry.luna = cloud;
            entry.note = "";
            if (job.speakable() && Language.ENGLISH.equals(source) && recording && !stopping && voice != null) {
                voice.accept(translated);
            }
        }
        entry.busy = false;
        pendingText--;
        changed();
    }

    private void fallback(Job job) {
        job.entry.busy = false;
        pendingText--;
        device(job.entry, job.speakable());
        changed();
    }

    /** About four ASCII characters per token, and one token per Chinese character. */
    static long approxTokens(String text) {
        int ascii = 0;
        int other = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) < 128) ascii++; else other++;
        }
        return (ascii + 3) / 4 + other;
    }

    private void recordUsage(String text, List<String> previous, String translated) {
        long input = approxTokens(text) + 260;
        for (String line : previous) {
            input += approxTokens(line.substring(0, Math.min(550, line.length()))) + 2;
        }
        long output = approxTokens(translated) + 12;
        prefs.edit()
                .putLong("lunaCalls", prefs.getLong("lunaCalls", 0) + 1)
                .putLong("lunaTenthsMicro", prefs.getLong("lunaTenthsMicro", 0) + input + output * 5)
                .apply();
    }

    // Conversation

    private void invalidate() {
        epoch++;
        if (capture != null) capture.reset(epoch);
        delivered = next;
        gap = -1;
        received.clear();
        waiting.clear();
        pendingText = 0;
        finishing = false;
    }

    /** Gives up on unfinished results and keeps the captions already visible. */
    void cancelPending() {
        if (saveAfterStop || active()) return;
        invalidate();
        if (partial != null) {
            remember(partial.text);
            partial = null;
        }
        for (Entry entry : entries) {
            if (entry.busy || entry.draft || WAITING_FOR_PACK.equals(entry.note)) {
                entry.draft = false;
                entry.busy = false;
                entry.note = entry.translated.isEmpty() ? ORIGINAL_ONLY : "";
            }
        }
        changed();
    }

    void clear() {
        if (saveAfterStop) return;
        invalidate();
        partial = null;
        entries.clear();
        context.clear();
        started = 0;
        lastError = "";
        changed();
    }

    /** Stops first if needed, then saves once the last results are in. */
    void save() {
        if (saving || saveAfterStop) return;
        if (active() || pending() != 0) {
            saveAfterStop = true;
            stop();
            return;
        }
        ArrayList<TranscriptStore.Row> rows = new ArrayList<>();
        for (Entry entry : entries) {
            if (!entry.text.isEmpty() && !entry.example) {
                rows.add(new TranscriptStore.Row(entry.text, entry.translated, entry.google, entry.source));
            }
        }
        if (rows.isEmpty()) {
            toast("No spoken lines to save yet.");
            return;
        }
        long time = started == 0 ? System.currentTimeMillis() : started;
        saving = true;
        changed();
        disk.execute(() -> {
            String message;
            try {
                store.save(time, rows);
                message = "Saved " + rows.size() + " lines in History";
            } catch (RuntimeException e) {
                message = "Couldn’t save. Check free space and try again.";
            }
            String result = message;
            main.post(() -> {
                toast(result);
                saving = false;
                changed();
            });
        });
    }
}
