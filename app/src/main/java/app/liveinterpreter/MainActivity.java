package app.liveinterpreter;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

/** The listening screen. It shows what {@link LiveApp} holds, and survives nothing by itself. */
public final class MainActivity extends Screen {
    private static final int REQUEST_MICROPHONE = 1;
    private static final int REQUEST_NOTIFICATIONS = 2;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable observer = this::refresh;
    private ListView list;
    private LinesAdapter lines;
    private View empty;
    private TextView emptyChinese;
    private TextView latest;
    private View far;
    private TextView farText;
    private TextView status;
    private TextView detail;
    private TextView cancel;
    private View badge;
    private ListenButton listen;
    private TextView listenLabel;
    private TextView pinyin;
    private TextView save;
    private TextView more;
    private PopupWindow popup;
    /** The newest line stays in view, until the user scrolls back. */
    private boolean following = true;
    private boolean userScrolls;
    private int linesWhenLeft;
    private int placeToReturn = -1;
    private int offsetToReturn;
    private boolean startWhenResumed;
    private final Sample sample = new Sample();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        list = findViewById(R.id.lines);
        empty = findViewById(R.id.empty);
        emptyChinese = findViewById(R.id.empty_chinese);
        latest = findViewById(R.id.latest);
        far = findViewById(R.id.far);
        farText = findViewById(R.id.far_text);
        status = findViewById(R.id.status);
        detail = findViewById(R.id.detail);
        cancel = findViewById(R.id.cancel);
        badge = findViewById(R.id.badge);
        listen = findViewById(R.id.listen);
        listenLabel = findViewById(R.id.listen_label);
        pinyin = findViewById(R.id.pinyin);
        save = findViewById(R.id.save);
        more = findViewById(R.id.more);
        TextView reading = findViewById(R.id.reading);
        reading.setCompoundDrawablesWithIntrinsicBounds(null, new LetterIcon(this), null, null);

        lines = new LinesAdapter(this, list, app.conversation.lines, false);
        listen.setMeter(() -> {
            showStatus();
            return app.microphone.level();
        });
        listen.setOnClickListener(v -> toggleListening());
        pinyin.setOnClickListener(v -> {
            app.prefs.put("pinyin", !app.prefs.pinyin());
            restyle();
        });
        reading.setOnClickListener(v -> openReading(reading));
        save.setOnClickListener(v -> {
            app.conversation.keep();
            app.toast("Saved in History. New lines will be added there too.");
        });
        more.setOnClickListener(v -> openMore());
        cancel.setOnClickListener(v -> app.conversation.cancelUnfinished());
        latest.setOnClickListener(v -> follow());
        findViewById(R.id.connect).setOnClickListener(v -> openSettings());
        findViewById(R.id.sample).setOnClickListener(v -> sample.play());
        list.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            // Which layout fits depends on the width that is really there.
            if (r - l != oldR - oldL) main.post(() -> {
                restyle();
                returnToPlace();
            });
            else if (b - t != oldB - oldT && following) main.post(lines::notifyDataSetChanged);
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int state) {
                userScrolls = state != SCROLL_STATE_IDLE;
                if (!userScrolls) checkFollowing();
            }

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                if (userScrolls) checkFollowing();
            }
        });
        if (state != null) {
            following = state.getBoolean("following", true);
            linesWhenLeft = state.getInt("linesWhenLeft");
            lines.open(state.getInt("open", -1));
            startWhenResumed = state.getBoolean("startWhenResumed");
        }
        setFollowing(following);
        restyle();
        if (state != null && !following) {
            placeToReturn = state.getInt("position");
            offsetToReturn = state.getInt("offset");
        }
    }

    /** Scrolls to where the user was before the screen was rebuilt, once the rows have their size. */
    private void returnToPlace() {
        if (placeToReturn < 0) return;
        int position = placeToReturn;
        placeToReturn = -1;
        main.post(() -> list.setSelectionFromTop(position, offsetToReturn));
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("following", following);
        state.putInt("linesWhenLeft", linesWhenLeft);
        state.putInt("open", lines.openPosition());
        state.putBoolean("startWhenResumed", startWhenResumed);
        state.putInt("position", list.getFirstVisiblePosition());
        state.putInt("offset", list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop());
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.observe(observer);
        restyle();
    }

    @Override
    protected void onResume() {
        super.onResume();
        app.speaker.onVoiceMissing = () -> VoiceHelp.show(this);
        if (startWhenResumed) {
            startWhenResumed = false;
            startListening();
        }
    }

    @Override
    protected void onStop() {
        app.ignore(observer);
        sample.finish();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (popup != null) popup.dismiss();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // Reading

    private void restyle() {
        boolean on = app.prefs.pinyin();
        pinyin.setCompoundDrawablesWithIntrinsicBounds(null, new PinyinIcon(this, on), null, null);
        pinyin.setSelected(on);
        pinyin.setContentDescription(on ? "Pinyin, on" : "Pinyin, off");
        lines.restyle();
        refresh();
    }

    /** Brings the screen up to date. Cheap: only rows that differ do any work. */
    private void refresh() {
        if (isDestroyed()) return;
        lines.notifyDataSetChanged();
        int count = lines.getCount();
        if (!following && count > linesWhenLeft) {
            int added = count - linesWhenLeft;
            latest.setText(added == 1 ? "1 new line" : added + " new lines");
        } else {
            latest.setText("Latest");
        }
        visible(latest, !following && count > 0);
        showEmpty(count == 0);
        showFar();
        visible(badge, app.conversation.lines.stream().anyMatch(line -> line.google));
        showStatus();
        showControls();
    }

    private void showEmpty(boolean show) {
        visible(empty, show);
        if (!show) return;
        boolean connected = app.backend != null;
        CharSequence greeting = "请讲";
        if (app.prefs.pinyin() && app.pinyin != null) {
            greeting = RubySpan.annotate("请讲", app.pinyin.annotate("请讲"), getResources().getFont(R.font.pinyin), getColor(R.color.soft));
        }
        if (!greeting.toString().contentEquals(emptyChinese.getText()) || emptyChinese.getTag() != greeting.getClass()) {
            emptyChinese.setText(greeting);
            emptyChinese.setTag(greeting.getClass());
        }
        TextView body = findViewById(R.id.empty_body);
        body.setText(connected
                ? "Tap Listen and talk. Each side appears here in Chinese and English, and the newest line is always at the bottom."
                : "Speech is written down and translated by a Worker, a small server in your own Cloudflare account. Connect one to begin.");
        visible(findViewById(R.id.connect), !connected);
    }

    /** The upper half for the person opposite: the newest line that has Chinese. */
    private void showFar() {
        boolean across = app.prefs.layout() == Prefs.ACROSS_TABLE;
        visible(far, across);
        if (!across) return;
        String text = "请讲";
        for (int i = lines.getCount() - 1; i >= 0; i--) {
            if (lines.getItem(i).chinese().isEmpty() || lines.getItem(i).notice) continue;
            text = lines.getItem(i).chinese();
            break;
        }
        if (!text.contentEquals(farText.getText())) farText.setText(text);
    }

    private void checkFollowing() {
        int count = list.getChildCount();
        boolean atEnd = count == 0 || list.getLastVisiblePosition() == lines.getCount() - 1
                && list.getChildAt(count - 1).getBottom() <= list.getHeight() - list.getPaddingBottom() + dp(24);
        if (atEnd == following) return;
        if (following) linesWhenLeft = lines.getCount();
        setFollowing(atEnd);
        refresh();
    }

    private void setFollowing(boolean follow) {
        following = follow;
        // With this mode, every change keeps the end of the list in place.
        list.setTranscriptMode(follow ? ListView.TRANSCRIPT_MODE_ALWAYS_SCROLL : ListView.TRANSCRIPT_MODE_DISABLED);
    }

    private void follow() {
        setFollowing(true);
        refresh();
    }

    private void openReading(View anchor) {
        popup = popup(R.layout.popup_reading, anchor, 330);
        View content = popup.getContentView();
        SeekBar size = content.findViewById(R.id.size);
        size.setMax(Prefs.MAX_TEXT - Prefs.MIN_TEXT);
        size.setProgress(app.prefs.textSize(getResources().getConfiguration()) - Prefs.MIN_TEXT);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean byUser) {
                app.prefs.put("textSize", progress + Prefs.MIN_TEXT);
                restyle();
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        content.findViewById(R.id.smaller).setOnClickListener(v -> size.setProgress(size.getProgress() - 2));
        content.findViewById(R.id.larger).setOnClickListener(v -> size.setProgress(size.getProgress() + 2));
        int[] choices = {R.id.layout_automatic, R.id.layout_side, R.id.layout_stacked, R.id.layout_across};
        RadioGroup layouts = content.findViewById(R.id.layouts);
        layouts.check(choices[Math.min(app.prefs.layout(), choices.length - 1)]);
        layouts.setOnCheckedChangeListener((group, id) -> {
            for (int i = 0; i < choices.length; i++) if (choices[i] == id) app.prefs.put("layout", i);
            restyle();
        });
    }

    // Conversation

    private void openMore() {
        popup = popup(R.layout.popup_more, more, 250);
        View content = popup.getContentView();
        View startOver = content.findViewById(R.id.new_conversation);
        startOver.setEnabled(lines.getCount() > 0);
        startOver.setAlpha(startOver.isEnabled() ? 1 : 0.4f);
        startOver.setOnClickListener(v -> {
            popup.dismiss();
            newConversation();
        });
        content.findViewById(R.id.history).setOnClickListener(v -> {
            popup.dismiss();
            startActivity(new Intent(this, HistoryActivity.class));
        });
        content.findViewById(R.id.settings).setOnClickListener(v -> {
            popup.dismiss();
            openSettings();
        });
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private void newConversation() {
        int unsaved = app.conversation.saved ? 0 : app.conversation.spokenLines();
        if (unsaved == 0) {
            startOver();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Start a new conversation?")
                .setMessage((unsaved == 1 ? "This line isn’t" : "These " + unsaved + " lines aren’t") + " in History yet.")
                .setPositiveButton("Save and start", (dialog, which) -> {
                    app.conversation.keep();
                    startOver();
                })
                .setNegativeButton("Discard and start", (dialog, which) -> startOver())
                .setNeutralButton("Cancel", null)
                .show();
    }

    private void startOver() {
        sample.stop();
        app.speaker.stop();
        app.conversation.startOver();
        follow();
    }

    // Listening

    private void toggleListening() {
        app.interrupted = false;
        if (app.microphone.active()) {
            app.speaker.stop();
            app.microphone.stop();
        } else if (app.backend == null) {
            openSettings();
        } else {
            startListening();
        }
    }

    private void startListening() {
        if (app.microphone.active() || app.backend == null) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
            return;
        }
        if (app.prefs.keepListening() && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        sample.clear();
        setFollowing(true);
        app.microphone.start(app.prefs.keepListening());
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        // Results are empty when the question was interrupted, for example by a rotation.
        if (results.length == 0) return;
        if (results[0] == PackageManager.PERMISSION_GRANTED) {
            if (hasWindowFocus()) startListening(); else startWhenResumed = true;
        } else if (request == REQUEST_NOTIFICATIONS) {
            app.prefs.put("screenOff", false);
            app.toast("Without notifications, listening stops when the screen locks. Tap Listen to begin.");
        } else {
            app.toast("Listening needs the microphone. Allow it for this app in Android’s settings.");
        }
    }

    // What is happening now

    private void showControls() {
        Microphone microphone = app.microphone;
        int state = !microphone.active() ? ListenButton.READY
                : microphone.stopping() ? ListenButton.STOPPING
                : !microphone.recording() ? ListenButton.OPENING
                : app.speaker.playing() ? ListenButton.MUTED : ListenButton.LIVE;
        listen.setState(state);
        // On a first start, the page itself says what to do.
        boolean nothingYet = app.backend == null && lines.getCount() == 0;
        listen.setEnabled(state != ListenButton.STOPPING && !nothingYet);
        String label = microphone.active() ? "Stop" : app.backend == null && !nothingYet ? "Connect" : "Listen";
        listenLabel.setText(label);
        listen.setContentDescription(label);

        boolean canSave = app.conversation.spokenLines() > 0 && !app.conversation.saved;
        save.setText(app.conversation.saved ? "Saved" : "Save");
        save.setCompoundDrawablesWithIntrinsicBounds(0, app.conversation.saved ? R.drawable.ic_saved : R.drawable.ic_save, 0, 0);
        save.setEnabled(canSave);
        save.setAlpha(canSave || app.conversation.saved ? 1 : 0.4f);

        if (microphone.active() && !microphone.background()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void showStatus() {
        Microphone microphone = app.microphone;
        int waiting = app.conversation.unfinished();
        String text;
        if (app.conversation.offline()) {
            text = "No connection. " + phrases(waiting) + (waiting == 1 ? " is" : " are") + " waiting to be sent.";
        } else if (sample.playing()) {
            text = "Playing a sample. The microphone is off.";
        } else if (app.speaker.playing()) {
            text = microphone.active() ? "Reading aloud. The microphone waits." : "Reading aloud";
        } else if (microphone.recording()) {
            text = microphone.hearing() ? "Hearing speech" : app.conversation.unfinishedClips() > 0 ? "Writing it down" : "Listening";
        } else if (microphone.stopping()) {
            text = "Stopping";
        } else if (microphone.active()) {
            text = "Opening the microphone";
        } else if (waiting > 0) {
            text = "Microphone off. Finishing " + phrases(waiting) + ".";
        } else if (app.interrupted) {
            text = "Android closed the app while it was listening. Tap Listen to go on.";
        } else if (app.backend == null) {
            text = lines.getCount() == 0 ? "" : "Not connected";
        } else {
            text = "Microphone off";
        }
        if (!text.contentEquals(status.getText())) {
            // Hearing and listening alternate all the time. A screen reader shouldn't say so.
            status.setAccessibilityLiveRegion(microphone.recording() ? View.ACCESSIBILITY_LIVE_REGION_NONE
                    : View.ACCESSIBILITY_LIVE_REGION_POLITE);
            status.setText(text);
        }
        visible(cancel, !microphone.active() && waiting > 0);

        String engines = app.backend == null ? "" : engines();
        if (!engines.contentEquals(detail.getText())) detail.setText(engines);
        visible(detail, !engines.isEmpty() && cancel.getVisibility() != View.VISIBLE
                && getResources().getConfiguration().screenWidthDp >= 600);
    }

    private static String phrases(int count) {
        return count == 1 ? "1 phrase" : count + " phrases";
    }

    /** Who writes down and who translates. */
    private String engines() {
        String transcriber = app.prefs.whisper() ? "Whisper" : "GPT‑Transcribe";
        Conversation conversation = app.conversation;
        if (conversation.packLoading) return transcriber + ", downloading the language pack";
        switch (app.prefs.engine()) {
            case Prefs.GEMMA: return transcriber + (conversation.usesBackup() ? ", Google while Gemma is away" : " and Gemma 4");
            case Prefs.LUNA: return transcriber + " and Luna, paid";
            case Prefs.TRANSCRIPT_ONLY: return transcriber + ", no translation";
            default: return transcriber + (conversation.packReady ? " and Google on this device" : ", language pack missing");
        }
    }

    /** A short conversation to try the screen without a server. It is never stored. */
    private final class Sample {
        private final String[][] script = {
            {"zh", "我本来想约大家明天下午三点在地铁站见，但听说那边在修路，从出口到图书馆得绕一大圈。",
                "I was going to suggest we meet at the subway station at three tomorrow afternoon, but I hear there’s roadwork and it’s quite a detour from the exit to the library."},
            {"en", "Could we make it four instead? That way I can pick up the books on the way and meet you by the river.",
                "我们能不能改到四点？这样我就能顺路取书，然后去河边跟你们碰面。"},
            {"zh", "没问题。你还记得上次我们一起看日落的那座桥吗？我们就在桥下等你。",
                "Sure. Remember the bridge where we watched the sunset last time? We’ll wait for you under it."},
        };
        private int next = -1;
        private final Runnable step = this::step;

        boolean playing() {
            return next >= 0;
        }

        void play() {
            if (playing()) return;
            next = 0;
            follow();
            main.postDelayed(step, 300);
        }

        /** Each line arrives as it does in life: the words first, the translation a moment later. */
        private void step() {
            if (!playing()) return;
            String[] part = script[next / 2];
            if (next % 2 == 0) {
                Line line = new Line(part[1], part[0], part[0], java.util.List.of());
                line.example = true;
                line.state = Line.State.TRANSLATING;
                line.note = Conversation.TRANSLATING;
                app.conversation.lines.add(line);
            } else {
                Line line = app.conversation.lines.get(app.conversation.lines.size() - 1);
                line.translated = part[2];
                line.state = Line.State.DONE;
                line.note = "";
            }
            next++;
            if (next == script.length * 2) next = -1;
            else main.postDelayed(step, next % 2 == 0 ? 1_700 : 800);
            refresh();
        }

        void stop() {
            if (!playing()) return;
            main.removeCallbacks(step);
            next = -1;
            clear();
        }

        /** Shows the rest at once, when the screen turns or goes away. */
        void finish() {
            while (playing()) {
                main.removeCallbacks(step);
                step();
            }
            main.removeCallbacks(step);
        }

        /** Real speech never mixes with the sample. */
        void clear() {
            app.conversation.lines.removeIf(line -> line.example);
        }
    }
}
