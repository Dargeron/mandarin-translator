package app.liveinterpreter;

import android.os.Handler;
import android.os.SystemClock;
import java.io.IOException;
import java.lang.Character.UnicodeScript;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * The conversation on the listening screen: uploads clips, puts the results in order, joins clips
 * into lines, translates them, and stores every change. State belongs to the main thread.
 */
final class Conversation {
    /** Clips that may wait for an answer at once. Forty are at most six minutes of speech and 12 MB. */
    static final int MAX_CLIPS = 40;
    private static final int MAX_TRANSLATIONS = 40;
    /** After this long, listening again starts a new conversation. */
    private static final long STALE = 4 * 60 * 60 * 1000L;
    private static final int LINE_CHARACTERS = 2_400;
    private static final long MANUAL = -1;
    private static final long AUTOMATIC = -2;

    static final String LISTENING_ON = "Listening for the rest…";
    static final String TRANSLATING = "Translating…";
    static final String WAITING_FOR_PACK = "Waiting for the language pack…";
    static final String NOT_TRANSLATED = "Not translated";

    /** What came back for one clip, or the end of a line. Results are handled in recording order. */
    private static final class Result {
        final String transcript;
        final String hint;
        final String error;
        final boolean more;
        final int bytes;
        final boolean end;

        Result(String transcript, String hint, String error, boolean more, int bytes, boolean end) {
            this.transcript = transcript;
            this.hint = hint;
            this.error = error;
            this.more = more;
            this.bytes = bytes;
            this.end = end;
        }

        static Result end() {
            return new Result("", "", "", false, 0, true);
        }
    }

    private final LiveApp app;
    private final Handler main;
    private final ExecutorService audio = Executors.newFixedThreadPool(3);
    private final ExecutorService translation = Executors.newFixedThreadPool(3);

    final ArrayList<Line> lines = new ArrayList<>();
    private final ArrayDeque<String> context = new ArrayDeque<>();
    private final TreeMap<Long, Result> received = new TreeMap<>();
    private final ArrayDeque<Line> waitingForPack = new ArrayDeque<>();
    private Line open;
    private int openBytes;
    /** Numbers given to clips and line ends, and how many of them have been handled. */
    private long next;
    private long delivered;
    private int clips;
    private int translations;
    /** The number of a clip that was dropped, so its neighbours aren't joined across the hole. */
    private long gap = -1;
    /** Raised to abandon every result still on its way. */
    private volatile long epoch;
    private volatile long gemmaPausedUntil;
    private volatile boolean offline;
    private String lastError = "";
    /** Batches changes, so that one event causes one redraw. */
    private int settling;

    private LocalTranslation local;
    boolean packReady;
    boolean packLoading;

    // Translations to read aloud, by the order of their lines.
    private long nextSpoken;
    private long speechOrder;
    private final HashMap<Long, String> toSpeak = new HashMap<>();

    /** The database row, created on the disk thread by the first write. */
    private static final class Slot {
        volatile long id = -1;
    }

    // Storage
    private Slot slot = new Slot();
    private long started;
    private long lastSpoken;
    private long nextPosition;
    boolean saved;
    private boolean restored;
    private boolean storageFailed;
    private final Runnable store = this::storeChanges;

    Conversation(LiveApp app, Handler main) {
        this.app = app;
        this.main = main;
    }

    // What the screen shows

    int unfinishedClips() {
        return clips;
    }

    int unfinished() {
        return clips + translations + waitingForPack.size();
    }

    boolean offline() {
        return offline && clips + translations > 0;
    }

    /** Lines that the user spoke, without messages and samples. */
    int spokenLines() {
        int count = 0;
        for (Line line : lines) if (!line.notice && !line.example) count++;
        return count;
    }

    long epoch() {
        return epoch;
    }

    void changed() {
        if (settling > 0) return;
        main.removeCallbacks(store);
        main.postDelayed(store, 250);
        app.changed();
    }

    private void postIfCurrent(long requestEpoch, Runnable action) {
        main.post(() -> {
            if (requestEpoch == epoch) action.run();
        });
    }

    /** Adds a message. Repeats are left out until speech gets through again. */
    void notice(String message) {
        if (message.equals(lastError)) return;
        lastError = message;
        lines.add(Line.notice(message));
        changed();
    }

    // Transcription

    /** Called when the user starts listening. */
    void resume() {
        lastError = "";
        offline = false;
        if (lastSpoken > 0 && System.currentTimeMillis() - lastSpoken > STALE && spokenLines() > 0) {
            keep();
            startOver();
            app.toast("Your earlier conversation is in History.");
        }
        if (app.prefs.engine() == Prefs.DEVICE) preparePack();
    }

    /** Opens a connection while the first phrase is still being spoken. */
    void warmUp(BackendClient client) {
        audio.execute(client::warmUp);
    }

    void clip(BackendClient client, byte[] wav, boolean more) {
        if (clips >= MAX_CLIPS) {
            gap = next;
            notice("The connection is too slow. Some speech was skipped.");
            return;
        }
        long clipEpoch = epoch;
        long number = next++;
        clips++;
        changed();
        audio.execute(() -> transcribe(client, wav, more, number, clipEpoch));
    }

    void lineEnded() {
        receive(next++, Result.end());
    }

    private BackendClient.Watch watch(long requestEpoch) {
        return new BackendClient.Watch() {
            @Override
            public boolean cancelled() {
                return requestEpoch != epoch;
            }

            @Override
            public void offline() {
                postIfCurrent(requestEpoch, () -> {
                    if (offline) return;
                    offline = true;
                    changed();
                });
            }
        };
    }

    private void transcribe(BackendClient client, byte[] wav, boolean more, long number, long clipEpoch) {
        if (clipEpoch != epoch) return;
        Result result;
        try {
            BackendClient.Watch watch = watch(clipEpoch);
            JSONObject answer = BackendClient.persist(watch, () -> client.transcribe(wav));
            offline = false;
            if (client.cloudflareWhisper) app.budget.whisper(wav.length);
            String retry = client.cloudflareWhisper
                    ? Language.retry(answer.optString("transcript"), answer.optString("detected")) : "";
            if (!retry.isEmpty() && clipEpoch == epoch) {
                answer = BackendClient.persist(watch, () -> client.retry(wav, retry));
                app.budget.whisper(Math.min(BackendClient.MAX_WAV_BYTES, wav.length + BackendClient.ONSET_BYTES));
            }
            String transcript = answer.optString("transcript").trim();
            String error = "";
            if (Language.wrongScript(transcript)) {
                error = "One phrase wasn’t recognised as Mandarin or English.";
                transcript = "";
            } else if (Language.phantom(transcript)) {
                transcript = "";
            }
            result = new Result(transcript, answer.optString("hint"), error, more, wav.length, false);
        } catch (Exception e) {
            result = new Result("", "", Errors.text(e), more, wav.length, false);
        }
        Result outcome = result;
        postIfCurrent(clipEpoch, () -> {
            clips--;
            receive(number, outcome);
        });
    }

    private void receive(long number, Result result) {
        received.put(number, result);
        settling++;
        try {
            for (Result ready; (ready = received.remove(delivered)) != null; ) {
                delivered++;
                handle(ready);
            }
            if (!app.microphone.active() && delivered == next) closeLine();
        } finally {
            settling--;
        }
        changed();
    }

    private void handle(Result result) {
        if (result.end) {
            closeLine();
            return;
        }
        if (!result.error.isEmpty()) {
            closeLine();
            notice(result.error);
            return;
        }
        // A clip without words doesn't break up a line that goes on after it.
        if (result.transcript.isEmpty()) {
            if (!result.more) closeLine();
            return;
        }
        lastError = "";
        append(result);
        // A line holds about 9 to 18 seconds of speech, or twice that at the slowest pace.
        int full = BackendClient.MAX_WAV_BYTES * 95 / 100 * (app.prefs.pace() == SpeechGate.LONG ? 2 : 1);
        if (!result.more || delivered == gap || openBytes >= full) closeLine();
    }

    private void append(Result result) {
        String source = Language.source(result.transcript, result.hint);
        if (open != null && (!open.source.equals(source) || source.isEmpty()
                || open.text.length() + result.transcript.length() >= LINE_CHARACTERS)) {
            closeLine();
        }
        lastSpoken = System.currentTimeMillis();
        if (started == 0) started = lastSpoken;
        openBytes += result.bytes;
        if (open == null) {
            openBytes = result.bytes;
            open = new Line(result.transcript, source, result.hint, context);
            open.state = Line.State.OPEN;
            open.note = LISTENING_ON;
            lines.add(open);
            return;
        }
        String before = unfinished(open.text);
        boolean latinJoin = UnicodeScript.of(before.codePointBefore(before.length())) == UnicodeScript.LATIN
                && UnicodeScript.of(result.transcript.codePointAt(0)) == UnicodeScript.LATIN;
        boolean space = Language.ENGLISH.equals(source) || latinJoin;
        open.text = before + (space ? " " : "") + result.transcript;
    }

    /**
     * Whisper ends every clip like a sentence, also when the speaker only paused. Where the line
     * goes on, a full stop would mislead the reader and the translator, so it becomes a comma.
     */
    static String unfinished(String text) {
        String start = text.replaceFirst("(\\.{3}|…+)$", "");
        if (start.isEmpty()) return text;
        return start.endsWith("。") ? start.substring(0, start.length() - 1) + "，" : start;
    }

    /** Ends the open line, if there is one, and sends it for translation. */
    void closeLine() {
        Line line = open;
        if (line == null) return;
        open = null;
        line.state = Line.State.DONE;
        line.note = "";
        context.addLast(line.text);
        if (context.size() > 4) context.removeFirst();
        if (app.prefs.engine() != Prefs.TRANSCRIPT_ONLY && !line.source.isEmpty()) {
            request(line, app.prefs.engine(), AUTOMATIC);
        }
    }

    // Translation

    /** Gemma is unavailable, or today's allowance is kept for Whisper. */
    boolean usesBackup() {
        return app.budget.reserveForSpeech() || SystemClock.elapsedRealtime() < gemmaPausedUntil;
    }

    void retryGemma() {
        gemmaPausedUntil = 0;
    }

    /** Asks again, with the chosen engine, for a line that has no translation. */
    void translateAgain(Line line) {
        int engine = app.prefs.engine();
        if (line.source.isEmpty()) return;
        request(line, engine == Prefs.TRANSCRIPT_ONLY ? Prefs.DEVICE : engine, MANUAL);
    }

    /** Asks OpenAI for a better translation. Costs money. */
    void refine(Line line) {
        request(line, Prefs.LUNA, MANUAL);
    }

    /**
     * The order is a place in the queue for reading aloud: {@link #AUTOMATIC} takes the next one,
     * {@link #MANUAL} takes none, and a fallback passes on the one it got.
     */
    private void request(Line line, int engine, long order) {
        if (!start(line, engine, order) && order >= 0) speakInOrder(order, null);
        changed();
    }

    private boolean start(Line line, int engine, long order) {
        BackendClient client = app.backend;
        if (client == null || line.example || line.notice || line.luna && engine == Prefs.LUNA) return false;
        if (line.state != Line.State.DONE) {
            // Luna may take over a line that waits for the language pack.
            if (engine != Prefs.LUNA || !waitingForPack.remove(line)) return false;
            line.state = Line.State.DONE;
            line.note = "";
        }
        if (engine == Prefs.LUNA && !client.supportsOpenAI) return false;
        if (engine == Prefs.GEMMA && usesBackup()) engine = Prefs.DEVICE;
        if (engine == Prefs.DEVICE && !packReady) {
            line.state = Line.State.TRANSLATING;
            line.note = WAITING_FOR_PACK;
            waitingForPack.addLast(line);
            preparePack();
            return false;
        }
        if (translations >= MAX_TRANSLATIONS) {
            line.note = NOT_TRANSLATED;
            return false;
        }
        translations++;
        line.state = Line.State.TRANSLATING;
        line.note = TRANSLATING;
        Job job = new Job(line, engine, order == AUTOMATIC ? speechOrder++ : order, client);
        translation.execute(() -> run(job));
        return true;
    }

    /** A translation request, with everything the background thread needs. */
    private final class Job {
        final Line line;
        final int engine;
        final long order;
        final BackendClient client;
        final long jobEpoch = epoch;
        final int session = app.microphone.session();
        final String text;
        final String source;
        final String hint;
        final List<String> previous;

        Job(Line line, int engine, long order, BackendClient client) {
            this.line = line;
            this.engine = engine;
            this.order = order;
            this.client = client;
            text = line.text;
            source = line.source;
            hint = line.hint;
            previous = new ArrayList<>(line.previous);
        }
    }

    private void run(Job job) {
        if (job.jobEpoch != epoch) return;
        try {
            String source = job.source;
            String translated;
            BackendClient.Watch watch = watch(job.jobEpoch);
            if (job.engine == Prefs.GEMMA) {
                translated = gemma(job, watch);
            } else if (job.engine == Prefs.LUNA) {
                JSONObject answer = BackendClient.persist(watch, () -> job.client.translate(job.text, job.hint, job.previous));
                source = answer.getString("sourceLanguage");
                translated = answer.getString("translation").trim();
                app.budget.luna(job.text, job.previous, translated);
            } else {
                translated = local.translate(source, job.text);
            }
            if (job.engine != Prefs.DEVICE) offline = false;
            String finalSource = source;
            postIfCurrent(job.jobEpoch, () -> translated(job, finalSource, translated));
        } catch (Exception | LinkageError e) {
            postIfCurrent(job.jobEpoch, () -> failed(job, e));
        }
    }

    private String gemma(Job job, BackendClient.Watch watch) throws Exception {
        JSONObject answer = BackendClient.persist(watch, () -> job.client.gemma(job.text, job.source, job.previous));
        String translated = answer.getString("translation").trim();
        if (!answer.getString("sourceLanguage").equals(job.source) || translated.isEmpty()) throw new IOException();
        long estimate = CloudBudget.tokens(job.text) + 64;
        for (String line : job.previous) estimate += CloudBudget.tokens(line) + 1;
        app.budget.gemma(answer.optLong("inputTokens", estimate),
                answer.optLong("outputTokens", CloudBudget.tokens(translated) + 1));
        return translated;
    }

    private void translated(Job job, String source, String translated) {
        translations--;
        Line line = job.line;
        line.state = Line.State.DONE;
        String speak = null;
        if (translated.isEmpty() || "skip".equals(source)) {
            line.note = line.translated() ? "" : NOT_TRANSLATED;
        } else {
            line.source = source;
            line.translated = translated;
            line.google = job.engine == Prefs.DEVICE;
            line.gemma = job.engine == Prefs.GEMMA;
            line.luna = job.engine == Prefs.LUNA;
            line.note = "";
            boolean live = job.session == app.microphone.session() && app.microphone.recording();
            if (live && Language.ENGLISH.equals(source)) speak = translated;
        }
        if (job.order >= 0) speakInOrder(job.order, speak);
        changed();
    }

    /** Translations arrive in any order. They are read aloud in the order they were spoken. */
    private void speakInOrder(long order, String text) {
        toSpeak.put(order, text == null ? "" : text);
        for (String ready; (ready = toSpeak.remove(nextSpoken)) != null; nextSpoken++) {
            if (!ready.isEmpty() && app.prefs.readAloud()) app.speaker.queue(ready);
        }
    }

    private void failed(Job job, Throwable problem) {
        translations--;
        job.line.state = Line.State.DONE;
        if (job.engine == Prefs.GEMMA) {
            boolean usedUp = problem instanceof BackendClient.Refused && ((BackendClient.Refused) problem).allowanceUsedUp();
            gemmaPausedUntil = SystemClock.elapsedRealtime() + (usedUp ? 30 * 60_000 : 60_000);
            request(job.line, Prefs.DEVICE, job.order);
            return;
        }
        if (job.order >= 0) speakInOrder(job.order, null);
        String message = job.engine == Prefs.LUNA && problem instanceof Exception
                ? Errors.text((Exception) problem) : "The language pack couldn’t translate this.";
        if (job.line.translated()) {
            job.line.note = "";
            app.toast(message);
        } else {
            job.line.note = message;
        }
        changed();
    }

    /** Downloads the on-device language pack if it isn't there yet. */
    void preparePack() {
        if (packReady || packLoading) return;
        packLoading = true;
        try {
            if (local == null) local = app.localTranslation();
            local.prepare().addOnCompleteListener(task -> packFinished(task.isSuccessful()));
        } catch (LinkageError | RuntimeException e) {
            main.post(() -> packFinished(false));
        }
        changed();
    }

    private void packFinished(boolean ready) {
        packLoading = false;
        packReady = ready;
        ArrayList<Line> waiting = new ArrayList<>(waitingForPack);
        waitingForPack.clear();
        for (Line line : waiting) {
            line.state = Line.State.DONE;
            line.note = "";
            if (ready) request(line, Prefs.DEVICE, MANUAL);
            else line.note = "The language pack isn’t downloaded. Connect to Wi-Fi, then try again.";
        }
        changed();
    }

    // Conversation

    private void invalidate() {
        epoch++;
        app.microphone.reset(epoch);
        delivered = next;
        gap = -1;
        clips = 0;
        translations = 0;
        received.clear();
        waitingForPack.clear();
        toSpeak.clear();
        nextSpoken = speechOrder;
        offline = false;
    }

    /** Gives up on unfinished results. Lines that are already visible stay. */
    void cancelUnfinished() {
        invalidate();
        if (open != null) {
            context.addLast(open.text);
            if (context.size() > 4) context.removeFirst();
            open = null;
        }
        for (Line line : lines) {
            if (line.state == Line.State.DONE) continue;
            line.state = Line.State.DONE;
            line.note = line.translated() ? "" : NOT_TRANSLATED;
        }
        changed();
    }

    /** Leaves an empty page. Lines that were saved stay in History; others are deleted. */
    void startOver() {
        storeChanges();
        invalidate();
        open = null;
        lines.clear();
        context.clear();
        started = 0;
        lastSpoken = 0;
        nextPosition = 0;
        lastError = "";
        saved = false;
        Slot old = slot;
        slot = new Slot();
        app.disk.execute(() -> {
            try {
                if (old.id >= 0) app.store.close(old.id);
            } catch (RuntimeException e) {
                main.post(() -> app.toast("The old conversation couldn’t be closed. Check free space."));
            }
        });
        changed();
    }

    /** Shows this conversation in History, where later lines join it as they are spoken. */
    void keep() {
        if (saved || spokenLines() == 0) return;
        saved = true;
        storeChanges();
        Slot kept = slot;
        app.disk.execute(() -> {
            try {
                app.store.keep(kept.id);
            } catch (RuntimeException e) {
                main.post(() -> {
                    if (slot == kept) saved = false;
                    app.toast("Couldn’t save. Check free space and try again.");
                    app.changed();
                });
            }
        });
        app.changed();
    }

    /** History deleted this conversation while it was still on the listening screen. */
    void deleted(long conversation) {
        if (conversation != slot.id) return;
        slot = new Slot();
        lines.clear();
        startOver();
    }

    /** Writes every line that differs from what the database holds. Cheap when nothing does. */
    void storeChanges() {
        main.removeCallbacks(store);
        ArrayList<Long> positions = new ArrayList<>();
        ArrayList<TranscriptStore.Row> rows = new ArrayList<>();
        ArrayList<Line> changed = new ArrayList<>();
        for (Line line : lines) {
            if (line.notice || line.example) continue;
            TranscriptStore.Row row = line.row();
            if (row.equals(line.stored)) continue;
            if (line.position < 0) line.position = nextPosition++;
            positions.add(line.position);
            rows.add(row);
            changed.add(line);
            line.stored = row;
        }
        if (rows.isEmpty()) return;
        Slot target = slot;
        long start = started == 0 ? System.currentTimeMillis() : started;
        long now = System.currentTimeMillis();
        app.disk.execute(() -> {
            try {
                if (target.id < 0) target.id = app.store.begin(start);
                app.store.write(target.id, now, positions, rows);
                main.post(() -> storageFailed = false);
            } catch (RuntimeException e) {
                main.post(() -> storageProblem(changed));
            }
        });
    }

    private void storageProblem(List<Line> unwritten) {
        // Try again with the next change.
        for (Line line : unwritten) line.stored = null;
        if (storageFailed) return;
        storageFailed = true;
        app.toast("This conversation can’t be stored. Check free space.");
    }

    /** Puts back the conversation that was on screen when the app last ran. */
    void restore(TranscriptStore.Current current) {
        restored = true;
        if (current == null || current.rows.isEmpty()) {
            app.changed();
            return;
        }
        ArrayList<Line> earlier = new ArrayList<>();
        for (int i = 0; i < current.rows.size(); i++) {
            Line line = Line.restored(current.rows.get(i), current.positions.get(i));
            if (!line.translated() && !line.source.isEmpty() && app.prefs.engine() != Prefs.TRANSCRIPT_ONLY) line.note = NOT_TRANSLATED;
            earlier.add(line);
        }
        for (Line line : earlier.subList(Math.max(0, earlier.size() - 4), earlier.size())) context.addLast(line.text);
        slot.id = current.id;
        started = current.started;
        lastSpoken = current.updated;
        saved = current.saved;
        nextPosition = current.positions.get(current.positions.size() - 1) + 1;
        lines.addAll(0, earlier);
        app.changed();
    }

    boolean restored() {
        return restored;
    }
}
