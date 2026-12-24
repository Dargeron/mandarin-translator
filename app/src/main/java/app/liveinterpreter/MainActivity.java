package app.liveinterpreter;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.text.InputType;
import android.text.Layout;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.net.ssl.SSLException;
import org.json.JSONException;

/** The listening screen, settings and speech playback. {@link LiveApp} owns the conversation. */
public final class MainActivity extends ThemedActivity {
    private static final int MAX_CAPTIONS = 100;
    /** Children of {@link #captions} before the first line: the empty state and "Earlier lines". */
    private static final int FIXED_CHILDREN = 2;
    private static final int REQUEST_MICROPHONE = 1;
    private static final int REQUEST_NOTIFY = 2;
    private static final int MIN_FONT = 11;
    private static final int MAX_FONT = 28;
    private static final int RIPPLE = 0x445c8c77;
    private static final String PLAYBACK_FAILED = "Couldn’t play Mandarin audio.";

    private static final String[] PACES = {"Quick", "Conversation", "Long"};
    private static final String[] MIC_NAMES = {"Auto", "Near", "Far"};
    /** Source language, original, translation. */
    private static final String[][] DEMO = {
        {"zh", "我本来想约大家明天下午三点在地铁站见，但听说那边在修路，从出口到图书馆得绕一大圈。",
            "I was going to suggest we meet at the subway station at three tomorrow afternoon, but I hear there’s roadwork and it’s quite a detour from the exit to the library."},
        {"en", "Could we make it four instead? That way I can pick up the books on the way and meet you by the river.",
            "我们能不能改到四点？这样我就能顺路取书，然后去河边跟你们碰面。"},
        {"zh", "没问题。你还记得上次我们一起看日落的那座桥吗？我们就在桥下等你。",
            "Sure. Remember the bridge where we watched the sunset last time? We’ll wait for you under it."},
    };

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService connections = Executors.newSingleThreadExecutor();
    private final ExecutorService speech = Executors.newSingleThreadExecutor();
    private final ArrayDeque<String> spokenQueue = new ArrayDeque<>();
    private final IdentityHashMap<LiveApp.Entry, Line> views = new IdentityHashMap<>();
    private final Runnable observer = this::render;

    private LiveApp app;
    private SharedPreferences preferences;
    private DeviceSpeech deviceSpeech;
    private MediaPlayer player;

    private LinearLayout brand;
    private TextView history;
    private TextView credits;
    private TextView settings;
    private LinearLayout bar;
    private TextView paceButton;
    private TextView mic;
    private Switch screenOff;
    private TextView layoutButton;
    private TextView smaller;
    private TextView bigger;
    private LinearLayout headings;
    private ScrollView scroll;
    private LinearLayout captions;
    private LinearLayout empty;
    private TextView older;
    private TextView latest;
    private ImageView badge;
    private View indicator;
    private TextView status;
    private TextView statusDetail;
    private TextView clear;
    private TextView save;
    private TextView listen;

    private int width;
    private int font;
    private int layout;
    private boolean side;
    /** Entries shown so far, counted from the start of the conversation. */
    private int rendered;
    private int windowSize = MAX_CAPTIONS;
    private boolean following = true;

    private boolean demoMode;
    private boolean demoRunning;
    private int demoRun;
    private boolean cloudflareWhisper;
    private boolean tabletVoice;
    private boolean readAloud;
    private boolean foreground;
    private boolean destroyed;
    private boolean switchingTheme;
    private boolean startAfterPermission;
    private boolean playing;
    private boolean prompted;
    private boolean refreshVoice;
    private boolean speechPending;
    private int speechRun;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        app = (LiveApp) getApplication();
        preferences = app.prefs;
        demoMode = preferences.getBoolean("demo", false);
        cloudflareWhisper = preferences.getBoolean("cloudflareWhisper", false);
        tabletVoice = preferences.getBoolean("tabletVoice", true);
        readAloud = preferences.getBoolean("readAloud", false);
        deviceSpeech = new DeviceSpeech(this, main);
        if (state != null) windowSize = state.getInt("windowSize", MAX_CAPTIONS);
        buildView();
        if (app.backend != null && !demoMode && app.mode == LiveApp.LOCAL) app.prepareModel();
        render();
        if (state != null && !state.getBoolean("atBottom", true)) {
            following = false;
            int position = state.getInt("scroll");
            scroll.post(() -> scroll.scrollTo(0, position));
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("atBottom", !scroll.canScrollVertically(1));
        state.putInt("scroll", scroll.getScrollY());
        state.putInt("windowSize", windowSize);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.observer = observer;
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        if (refreshVoice) {
            deviceSpeech.close();
            deviceSpeech = new DeviceSpeech(this, main);
            refreshVoice = false;
            prompted = false;
        }
        app.voice = text -> {
            if (foreground && readAloud && !prompted) queueSpeech(text);
        };
        if (startAfterPermission) {
            startAfterPermission = false;
            startMicrophone();
        }
    }

    @Override
    protected void onPause() {
        foreground = false;
        if (app.observer == observer) app.voice = null;
        stopSpeech();
        super.onPause();
    }

    @Override
    protected void onStop() {
        if (app.observer == observer) app.observer = null;
        if (!switchingTheme && !isChangingConfigurations() && !app.inService && app.active()) app.stop();
        if (demoRunning) stopListening();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        if (app.observer == observer) app.observer = null;
        stopSpeech();
        main.removeCallbacksAndMessages(null);
        connections.shutdownNow();
        speech.shutdownNow();
        deviceSpeech.close();
        super.onDestroy();
    }

    // Layout

    private void buildView() {
        width = getResources().getConfiguration().screenWidthDp;
        font = preferences.getInt("font", 15);
        layout = preferences.getInt("layout", 0);
        LinearLayout root = column();
        root.setBackgroundColor(BACKGROUND);
        setContentView(root);

        root.addView(buildHeader(), MATCH_PARENT, dp(48));
        buildBar();
        HorizontalScrollView barScroll = new HorizontalScrollView(this);
        barScroll.setFillViewport(true);
        barScroll.setHorizontalScrollBarEnabled(false);
        barScroll.addView(bar);
        root.addView(barScroll, MATCH_PARENT, dp(44));
        root.addView(rule(), MATCH_PARENT, dp(1));

        headings = row();
        headings.setBackgroundColor(SURFACE);
        headings.setGravity(Gravity.CENTER_VERTICAL);
        headings.setPadding(dp(16), 0, dp(44), 0);
        root.addView(headings, MATCH_PARENT, dp(34));
        root.addView(rule(), MATCH_PARENT, dp(1));

        root.addView(buildCaptions(), new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        badge = attribution(this);
        badge.setVisibility(View.GONE);
        root.addView(badge);
        root.addView(rule(), MATCH_PARENT, dp(1));
        root.addView(buildFooter());
        applyLayout();
    }

    private View buildHeader() {
        LinearLayout header = row();
        header.setGravity(Gravity.CENTER);
        header.setPadding(dp(10), 0, dp(10), 0);
        brand = row();
        brand.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_interpreter);
        brand.addView(icon, dp(32), dp(32));
        TextView name = label("Live Interpreter", 17, TEXT, true);
        name.setPadding(dp(10), 0, 0, 0);
        brand.addView(name);
        header.addView(brand, weight());

        history = compact("History", TEXT);
        history.setOnClickListener(v -> startActivity(new Intent(this, HistoryActivity.class)));
        credits = compact("Credits", MUTED);
        credits.setOnClickListener(v -> showCredits());
        TextView theme = compact(light ? "Dark" : "Light", MUTED);
        theme.setContentDescription(light ? "Switch to dark mode" : "Switch to light mode");
        theme.setOnClickListener(v -> {
            preferences.edit().putBoolean("light", !light).apply();
            switchingTheme = true;
            recreate();
        });
        settings = compact("Settings", TEXT);
        settings.setOnClickListener(v -> showSettings());
        for (View view : new View[] {history, credits, theme, settings}) header.addView(view);
        return header;
    }

    private void buildBar() {
        bar = row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), 0, dp(6), 0);
        bar.setBackgroundColor(SURFACE);
        paceButton = compact("", MINT);
        paceButton.setContentDescription("Pause length and sentence grouping");
        paceButton.setOnClickListener(v -> choosePace());
        mic = compact("", TEXT);
        mic.setOnClickListener(v -> chooseMic());
        bar.addView(paceButton);
        bar.addView(mic);
        screenOff = new Switch(this);
        screenOff.setText("Screen off  ");
        screenOff.setContentDescription("Keep listening in background and with screen off");
        screenOff.setTextSize(13);
        screenOff.setTextColor(MUTED);
        screenOff.setMinHeight(dp(44));
        screenOff.setPadding(dp(8), 0, dp(8), 0);
        screenOff.setChecked(preferences.getBoolean("screenOff", false));
        screenOff.setOnCheckedChangeListener(
                (button, checked) -> preferences.edit().putBoolean("screenOff", checked).apply());
        bar.addView(screenOff);
        bar.addView(new View(this), weight());

        layoutButton = compact("Layout", TEXT);
        layoutButton.setOnClickListener(v -> chooseLayout());
        smaller = compact("A−", TEXT);
        bigger = compact("A+", TEXT);
        smaller.setContentDescription("Smaller captions");
        bigger.setContentDescription("Larger captions");
        smaller.setTextSize(15);
        bigger.setTextSize(17);
        smaller.setOnClickListener(v -> changeFont(-1));
        bigger.setOnClickListener(v -> changeFont(1));
        bar.addView(layoutButton);
        bar.addView(smaller);
        bar.addView(bigger);
    }

    private View buildCaptions() {
        FrameLayout frame = new FrameLayout(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        captions = column();
        captions.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b - t != oldB - oldT && following) toBottom();
        });
        scroll.addView(captions, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        frame.addView(scroll, MATCH_PARENT, MATCH_PARENT);

        empty = column();
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(14), 0, dp(14), 0);
        TextView title = label("中文   ⇄   English", 21, MINT, true);
        title.setGravity(Gravity.CENTER);
        empty.addView(title);
        TextView hint = label("Start listening to see the transcript and translation.", 14, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(10), 0, 0);
        empty.addView(hint);
        captions.addView(empty, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));

        older = compact("↑  Earlier lines", MINT);
        older.setOnClickListener(v -> showEarlier());
        captions.addView(older, MATCH_PARENT, dp(44));

        latest = button("↓  Latest", MINT, INK);
        latest.setTextSize(13);
        latest.setVisibility(View.GONE);
        latest.setOnClickListener(v -> {
            following = true;
            windowSize = MAX_CAPTIONS;
            resetRows();
            render();
            toBottom();
        });
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(
                dp(105), dp(40), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = dp(12);
        frame.addView(latest, bottom);
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            following = !scroll.canScrollVertically(1);
            latest.setVisibility(following ? View.GONE : View.VISIBLE);
        });
        return frame;
    }

    private View buildFooter() {
        LinearLayout footer = row();
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(12), dp(6), dp(12), dp(6));
        indicator = new View(this);
        footer.addView(indicator, dp(8), dp(8));
        LinearLayout text = column();
        text.setPadding(dp(10), 0, dp(5), 0);
        status = label("", 14, TEXT, true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusDetail = label("", 12, MUTED, false);
        text.addView(status);
        text.addView(statusDetail);
        footer.addView(text, weight());
        clear = compact("Clear", MUTED);
        clear.setOnClickListener(v -> clearCaptions());
        footer.addView(clear);
        save = compact("Save", MINT);
        save.setOnClickListener(v -> {
            if (!app.active()) {
                app.save();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Stop and save?")
                    .setMessage("Finish this phrase and save all spoken lines and available translations on this tablet.")
                    .setNegativeButton("Keep listening", null)
                    .setPositiveButton("Stop & save", (dialog, which) -> app.save())
                    .show();
        });
        footer.addView(save);
        listen = button("Listen", MINT, INK);
        listen.setPadding(dp(16), 0, dp(16), 0);
        listen.setMinWidth(dp(92));
        listen.setOnClickListener(v -> toggleListening());
        footer.addView(listen, WRAP_CONTENT, dp(44));
        return footer;
    }

    private void applyLayout() {
        side = layout == 1 || (layout == 0 && width >= 600);
        boolean translates = app.mode != LiveApp.ORIGINAL || demoMode;
        boolean columns = side && translates;
        boolean narrow = width < 570;
        brand.setVisibility(width >= 520 ? View.VISIBLE : View.GONE);
        screenOff.setText(narrow ? "Background  " : "Keep listening when locked  ");
        headings.setPadding(dp(16), 0, narrow ? dp(4) : dp(44), 0);
        headings.getLayoutParams().height = dp(narrow ? 44 : 34);

        TextView[] reading = {layoutButton, smaller, bigger};
        for (TextView view : reading) bar.removeView(view);
        smaller.setEnabled(font > MIN_FONT);
        bigger.setEnabled(font < MAX_FONT);
        smaller.setAlpha(font > MIN_FONT ? 1 : 0.35f);
        bigger.setAlpha(font < MAX_FONT ? 1 : 0.35f);
        headings.removeAllViews();
        String heading = columns ? "Original" : translates ? "Original  /  Translation" : "Transcript";
        headings.addView(label(heading, 13, TEXT, true), weight());
        if (columns) {
            TextView translation = label("Translation", 13, MINT, true);
            translation.setPadding(dp(8), 0, 0, 0);
            headings.addView(translation, weight());
        }
        LinearLayout home = narrow ? headings : bar;
        for (TextView view : reading) home.addView(view);

        for (Line line : views.values()) line.format();
        if (following) toBottom();
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        width = configuration.screenWidthDp;
        if (headings == null) return;
        applyLayout();
        updateStatus();
    }

    private void choosePace() {
        String[] choices = {
            "Quick · 0.52 s pause\nShort replies and faster translations",
            "Conversation · 1.1 s pause\nJoin up to two audio clips",
            "Long · 1.6 s pause\nJoin up to three clips for longer explanations",
        };
        new AlertDialog.Builder(this)
                .setTitle("Sentence length")
                .setSingleChoiceItems(choices, app.pace(), (dialog, which) -> {
                    preferences.edit().putInt("pace", which).apply();
                    dialog.dismiss();
                    updateStatus();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void chooseMic() {
        String[] choices = {
            "Auto · increase sensitivity after a quiet pause",
            "Near · original sensitivity for noisy rooms",
            "Far · listen for quiet voices immediately",
        };
        new AlertDialog.Builder(this)
                .setTitle("Microphone sensitivity")
                .setSingleChoiceItems(choices, preferences.getInt("micMode", SpeechGate.AUTO), (dialog, which) -> {
                    app.sensitivity(which);
                    updateStatus();
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void chooseLayout() {
        String[] choices = {"Automatic · columns on tablets", "Side by side", "Stacked"};
        new AlertDialog.Builder(this)
                .setTitle("Reading layout")
                .setSingleChoiceItems(choices, layout, (dialog, which) -> {
                    layout = which;
                    preferences.edit().putInt("layout", which).apply();
                    dialog.dismiss();
                    applyLayout();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void changeFont(int step) {
        font = Math.min(MAX_FONT, Math.max(MIN_FONT, font + step));
        preferences.edit().putInt("font", font).apply();
        applyLayout();
    }

    // Captions

    private void toBottom() {
        scroll.post(() -> {
            if (destroyed || !following) return;
            scroll.scrollTo(0, Math.max(0, captions.getHeight() - scroll.getHeight()));
        });
    }

    private void showEarlier() {
        int oldHeight = captions.getHeight();
        int oldScroll = scroll.getScrollY();
        captions.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int oldL, int oldT, int oldR, int oldB) {
                v.removeOnLayoutChangeListener(this);
                scroll.scrollTo(0, Math.max(0, oldScroll + v.getHeight() - oldHeight));
            }
        });
        windowSize += MAX_CAPTIONS;
        following = false;
        resetRows();
        render();
    }

    private void resetRows() {
        captions.removeViews(FIXED_CHILDREN, captions.getChildCount() - FIXED_CHILDREN);
        views.clear();
        rendered = 0;
    }

    private void render() {
        if (destroyed) return;
        boolean follow = following;
        int size = app.entries.size();
        // While reading back, keep the lines on screen instead of trimming the oldest.
        if (!follow && rendered > 0) windowSize += Math.max(0, size - rendered);
        int first = Math.max(0, size - windowSize);
        if (rendered > size || rendered < first
                || (rendered > 0 && !views.containsKey(app.entries.get(rendered - 1)))) {
            resetRows();
            rendered = first;
        }
        boolean moved = false;
        while (rendered < size) {
            LiveApp.Entry entry = app.entries.get(rendered++);
            views.put(entry, new Line(entry));
            if (captions.getChildCount() > windowSize + FIXED_CHILDREN) {
                views.remove(captions.getChildAt(FIXED_CHILDREN).getTag());
                captions.removeViewAt(FIXED_CHILDREN);
            }
            moved = true;
        }
        boolean google = false;
        for (Line line : views.values()) {
            moved |= line.bind();
            google |= line.item.google;
        }
        badge.setVisibility(google ? View.VISIBLE : View.GONE);
        empty.setVisibility(size == 0 ? View.VISIBLE : View.GONE);
        older.setVisibility(first > 0 ? View.VISIBLE : View.GONE);
        if (moved && follow) toBottom();
        updateStatus();
    }

    /** One caption row, bound to an entry. */
    private final class Line {
        final LiveApp.Entry item;
        final TextView original = label("", 15, TEXT, false);
        final TextView output = label("", 15, MINT, false);
        final TextView provider = label("", 12, MUTED, false);
        final TextView refine = compact("Luna · paid", MUTED);
        final TextView speak = compact("Speak", SAND);
        final TextView large = compact("Show", MUTED);
        final TextView menu = compact("•••", MUTED);
        final LinearLayout pair = row();
        final LinearLayout actions = row();
        final View divider = rule();
        final HorizontalScrollView tray = new HorizontalScrollView(MainActivity.this);
        String lastOriginal;
        String lastTranslated;
        String lastNote;
        boolean wasBusy;

        Line(LiveApp.Entry item) {
            this.item = item;
            LinearLayout root = column();
            root.setTag(item);
            LinearLayout content = row();
            content.setGravity(Gravity.CENTER_VERTICAL);
            content.setMinimumHeight(dp(44));
            content.setPadding(dp(16), 0, 0, 0);
            for (TextView text : new TextView[] {original, output}) {
                text.setTextIsSelectable(true);
                text.setLineSpacing(dp(2), 1);
                text.setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY);
                text.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
            }
            pair.addView(original);
            pair.addView(divider);
            pair.addView(output);
            content.addView(pair, weight());
            content.addView(menu, dp(44), dp(44));
            menu.setContentDescription("Sentence actions");
            menu.setOnClickListener(v -> toggleTray());
            root.addView(content);

            tray.setHorizontalScrollBarEnabled(false);
            tray.setVisibility(View.GONE);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            actions.setPadding(dp(6), 0, 0, 0);
            actions.addView(speak);
            actions.addView(large);
            actions.addView(refine);
            actions.addView(provider);
            speak.setOnClickListener(v -> playChinese(item.translated));
            large.setOnClickListener(v -> showChinese(item.translated, item.google));
            refine.setOnClickListener(v -> refine());
            tray.addView(actions);
            root.addView(tray);
            root.addView(rule(), MATCH_PARENT, dp(1));
            captions.addView(root, MATCH_PARENT, WRAP_CONTENT);
        }

        private void toggleTray() {
            boolean open = tray.getVisibility() != View.VISIBLE;
            for (Line line : views.values()) line.tray.setVisibility(View.GONE);
            tray.setVisibility(open ? View.VISIBLE : View.GONE);
            if (following) toBottom();
        }

        private void refine() {
            if (demoMode || app.backend == null || views.get(item) != this) {
                toast("Connect to your backend to use Luna.");
                return;
            }
            tray.setVisibility(View.GONE);
            app.translate(item, true, false);
        }

        void format() {
            boolean columns = side && (app.mode != LiveApp.ORIGINAL || demoMode) && !item.text.isEmpty();
            pair.setOrientation(columns ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            pair.setPadding(0, dp(9), 0, dp(9));
            original.setLayoutParams(columns ? weight() : new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            output.setLayoutParams(columns ? weight() : new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            original.setPadding(0, 0, columns ? dp(12) : 0, 0);
            output.setPadding(columns ? dp(12) : 0, columns || item.text.isEmpty() ? 0 : dp(3), 0, 0);
            divider.setLayoutParams(new LinearLayout.LayoutParams(dp(1), MATCH_PARENT));
            divider.setVisibility(columns ? View.VISIBLE : View.GONE);
            original.setTextSize(font);
            output.setTextSize(item.translated.isEmpty() ? Math.min(14, font) : font);
            boolean blank = item.translated.isEmpty() && item.note.isEmpty();
            output.setVisibility(!columns && blank ? View.GONE : View.VISIBLE);
        }

        /** Returns whether anything visible changed. */
        boolean bind() {
            if (item.text == lastOriginal && item.translated == lastTranslated
                    && item.note == lastNote && item.busy == wasBusy) {
                return false;
            }
            lastOriginal = item.text;
            lastTranslated = item.translated;
            lastNote = item.note;
            wasBusy = item.busy;

            boolean openAI = app.backend != null && app.backend.supportsOpenAI;
            boolean translated = !item.translated.isEmpty();
            boolean speakable = translated && Language.ENGLISH.equals(item.source);
            if (!item.text.contentEquals(original.getText())) original.setText(item.text);
            original.setVisibility(item.text.isEmpty() ? View.GONE : View.VISIBLE);
            String second = translated ? item.translated : item.note;
            if (!second.contentEquals(output.getText())) output.setText(second);
            output.setTextColor(translated ? MINT : item.text.isEmpty() ? SAND : MUTED);
            if (item.luna) tray.setVisibility(View.GONE);

            provider.setText(item.gemma ? "Gemma 4"
                    : item.google && app.mode == LiveApp.GEMMA ? "Device backup" : "");
            boolean hasProvider = provider.getText().length() > 0;
            provider.setVisibility(hasProvider ? View.VISIBLE : View.GONE);
            refine.setVisibility(openAI || item.example ? View.VISIBLE : View.GONE);
            refine.setText(item.example ? "Sample" : item.luna ? "Luna" : item.busy ? item.note : "Luna · paid");
            refine.setEnabled(!item.example && !item.luna && !item.busy && !item.draft);
            speak.setText(demoMode || tabletVoice ? "Speak · device" : "Speak · paid");
            speak.setVisibility(speakable ? View.VISIBLE : View.GONE);
            large.setVisibility(speakable ? View.VISIBLE : View.GONE);
            boolean hasActions = openAI || item.example || speakable || hasProvider;
            menu.setVisibility(item.draft || item.text.isEmpty() || !hasActions ? View.INVISIBLE : View.VISIBLE);
            format();
            return true;
        }
    }

    /** Required next to on-device translations by the ML Kit terms. */
    static ImageView attribution(Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        ImageView view = new ImageView(context);
        view.setImageResource(R.drawable.google_translate);
        view.setBackgroundColor(Color.WHITE);
        int padding = Math.round(4 * density);
        view.setPadding(padding, padding, padding, padding);
        view.setContentDescription("Powered by Google Translate");
        view.setLayoutParams(new LinearLayout.LayoutParams(Math.round(184 * density), Math.round(24 * density)));
        return view;
    }

    private void showChinese(String text, boolean google) {
        TextView large = label(text, 37, TEXT, false);
        large.setPadding(dp(24), dp(22), dp(24), dp(20));
        large.setTextIsSelectable(true);
        LinearLayout content = column();
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.addView(large);
        if (google) content.addView(attribution(this));
        ScrollView view = new ScrollView(this);
        view.addView(content);
        new AlertDialog.Builder(this)
                .setView(view)
                .setPositiveButton(demoMode || tabletVoice ? "Speak · device" : "Speak · paid",
                        (dialog, which) -> playChinese(text))
                .setNegativeButton("Close", null)
                .show();
    }

    private void clearCaptions() {
        if (app.saveAfterStop) {
            toast("Saving the current conversation…");
            return;
        }
        if (demoRunning) {
            demoRunning = false;
            demoRun++;
        }
        stopSpeech();
        resetRows();
        following = true;
        windowSize = MAX_CAPTIONS;
        latest.setVisibility(View.GONE);
        app.clear();
        scroll.scrollTo(0, 0);
        render();
    }

    // Listening

    private void toggleListening() {
        if (app.finishing && !app.active()) {
            stopSpeech();
            app.cancelPending();
        } else if (app.active() || demoRunning) {
            stopListening();
        } else if (demoMode) {
            playDemo();
        } else if (app.backend == null) {
            showSettings();
        } else {
            startMicrophone();
        }
    }

    private void startMicrophone() {
        if (!foreground || app.active() || app.backend == null || demoMode) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
            return;
        }
        if (screenOff.isChecked() && Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFY);
            return;
        }
        prompted = false;
        app.start(screenOff.isChecked());
        updateStatus();
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != REQUEST_MICROPHONE && request != REQUEST_NOTIFY) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            if (foreground) startMicrophone(); else startAfterPermission = true;
        } else if (request == REQUEST_NOTIFY) {
            screenOff.setChecked(false);
            toast("Enable notifications for background listening. Tap Listen for screen-on mode.");
        } else {
            toast("Allow microphone access in Android Settings to listen.");
        }
    }

    private void stopListening() {
        if (demoRunning) {
            demoRun++;
            demoRunning = false;
        }
        startAfterPermission = false;
        app.stop();
        stopSpeech();
        updateStatus();
    }

    private void playDemo() {
        demoRunning = true;
        int run = ++demoRun;
        updateStatus();
        for (int i = 0; i < DEMO.length; i++) {
            String[] sample = DEMO[i];
            boolean last = i == DEMO.length - 1;
            main.postDelayed(() -> {
                if (!demoRunning || run != demoRun) return;
                LiveApp.Entry entry = new LiveApp.Entry(sample[1], sample[0], new ArrayDeque<>());
                entry.source = sample[0];
                entry.translated = sample[2];
                entry.example = true;
                app.entries.add(entry);
                render();
                if (last) {
                    demoRunning = false;
                    updateStatus();
                }
            }, i * 1_300L + 550);
        }
    }

    // Speech playback

    private void playChinese(String text) {
        stopSpeech();
        queueSpeech(text);
    }

    private void queueSpeech(String text) {
        if (spokenQueue.size() >= 12) return;
        spokenQueue.addLast(text);
        playNextSpeech();
    }

    private void playNextSpeech() {
        if (speechPending || spokenQueue.isEmpty() || !foreground) return;
        String text = spokenQueue.removeFirst();
        int run = ++speechRun;
        speechPending = true;
        if (demoMode || tabletVoice || app.backend == null) {
            deviceSpeech.speak(text, run, this::muteForPlayback, error -> completeSpeech(run, error));
            return;
        }
        BackendClient client = app.backend;
        speech.execute(() -> {
            try {
                byte[] mp3 = client.speak(text);
                main.post(() -> {
                    if (run == speechRun && foreground && !destroyed) preparePlayback(mp3, run);
                });
            } catch (Exception e) {
                main.post(() -> completeSpeech(run, errorText(e)));
            }
        });
    }

    private void preparePlayback(byte[] mp3, int run) {
        File file = null;
        try {
            file = File.createTempFile("speech-", ".mp3", getCacheDir());
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(mp3);
            }
            MediaPlayer media = new MediaPlayer();
            player = media;
            media.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build());
            try (FileInputStream in = new FileInputStream(file)) {
                media.setDataSource(in.getFD());
            }
            media.setOnPreparedListener(prepared -> {
                if (run != speechRun || prepared != player || !foreground) return;
                muteForPlayback();
                try {
                    prepared.start();
                } catch (IllegalStateException e) {
                    finishMedia(prepared, run, PLAYBACK_FAILED);
                }
            });
            media.setOnCompletionListener(done -> finishMedia(done, run, null));
            media.setOnErrorListener((failed, what, extra) -> {
                finishMedia(failed, run, PLAYBACK_FAILED);
                return true;
            });
            media.prepareAsync();
        } catch (Exception e) {
            if (player != null) finishMedia(player, run, PLAYBACK_FAILED);
            else completeSpeech(run, PLAYBACK_FAILED);
        } finally {
            // The player keeps its own descriptor.
            if (file != null) file.delete();
        }
    }

    /** Stops the microphone from hearing our own voice. */
    private void muteForPlayback() {
        playing = true;
        app.mute(true);
        updateStatus();
    }

    private void finishMedia(MediaPlayer media, int run, String error) {
        if (player != media) return;
        player.release();
        player = null;
        completeSpeech(run, error);
    }

    private void completeSpeech(int run, String error) {
        if (run != speechRun || destroyed || !foreground) return;
        if (error != null) {
            if (DeviceSpeech.MISSING_VOICE.equals(error)) voicePrompt(); else toast(error);
            spokenQueue.clear();
        }
        main.postDelayed(() -> {
            if (run != speechRun || destroyed) return;
            speechPending = false;
            resumeAfterPlayback();
            playNextSpeech();
        }, playing ? 240 : 0);
    }

    private void resumeAfterPlayback() {
        playing = false;
        app.mute(false);
        if (!destroyed && status != null) updateStatus();
    }

    private void stopSpeech() {
        speechRun++;
        speechPending = false;
        spokenQueue.clear();
        if (player != null) {
            player.release();
            player = null;
        }
        deviceSpeech.stop();
        resumeAfterPlayback();
    }

    private void voicePrompt() {
        if (!foreground || destroyed) return;
        prompted = true;
        new AlertDialog.Builder(this)
                .setTitle("Add a Mandarin voice")
                .setMessage("Choose Chinese (Mainland China) and tap Download. If the installer doesn’t show it, open Voice settings, tap the gear beside your preferred engine, then Install voice data. Try Google’s engine if Samsung has no Mandarin option.\n\nReturn here and tap Speak again.")
                .setPositiveButton("Install voice", (dialog, which) -> openVoiceSettings(true))
                .setNeutralButton("Voice settings", (dialog, which) -> openVoiceSettings(false))
                .setNegativeButton("Later", null)
                .show();
    }

    private void openVoiceSettings(boolean install) {
        refreshVoice = true;
        if (install) {
            Intent installer = new Intent("android.speech.tts.engine.INSTALL_TTS_DATA");
            String engine = deviceSpeech.enginePackage();
            if (engine != null) installer.setPackage(engine);
            try {
                startActivity(installer);
                return;
            } catch (RuntimeException e) {
                // This engine has no installer.
            }
        }
        String[] screens = {"com.android.settings.TTS_SETTINGS",
            "android.settings.ACCESSIBILITY_SETTINGS", "android.settings.SETTINGS"};
        for (String screen : screens) {
            try {
                startActivity(new Intent(screen));
                return;
            } catch (RuntimeException e) {
                // Try the next one.
            }
        }
        toast("Open Android Settings and search for Text-to-speech.");
    }

    // Dialogs

    private void showCredits() {
        double cloudflare = app.budget.used();
        double luna = preferences.getLong("lunaTenthsMicro", 0) / 10_000_000.0;
        new AlertDialog.Builder(this)
                .setTitle("Credits & usage")
                .setMessage("Cloudflare today · about " + String.format(Locale.US, "%.0f", cloudflare)
                        + " Neurons on this device since v1.4. Resets at 00:00 UTC. Gemma switches to device translation at 8,000 estimated Neurons to leave room for Whisper. Other devices and earlier usage are excluded.\n\nOpenAI · This tablet since v1.3\n"
                        + preferences.getLong("lunaCalls", 0) + " Luna translations · about "
                        + String.format(Locale.US, "$%.5f", luna)
                        + "\n\nThis is an estimate based on text length and Luna pricing. It excludes transcription, speech, other apps and earlier versions.\n\nLuna shares your organization’s API credit. Open Billing to see the current balance.")
                .setPositiveButton("Open billing", (dialog, which) -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://platform.openai.com/account/billing/overview")));
                    } catch (RuntimeException e) {
                        toast("Open the API billing overview in a browser.");
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void showSettings() {
        LinearLayout content = column();
        content.setPadding(dp(22), dp(8), dp(22), dp(12));
        EditText address = new EditText(this);
        address.setSingleLine(true);
        address.setHint("Backend HTTPS address");
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setText(preferences.getString("endpoint", getString(R.string.default_backend_url)));
        address.setContentDescription("Backend HTTPS address");
        content.addView(address);
        EditText code = new EditText(this);
        code.setSingleLine(true);
        code.setHint("App access code");
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setText(preferences.getString("access", ""));
        code.setContentDescription("App access code");
        content.addView(code);

        RadioGroup transcriber = addSettingsChoice(content, "Transcription",
                "OpenAI GPT‑Transcribe · recommended", "Cloudflare Whisper · optional", cloudflareWhisper);
        RadioGroup translator = addSettingsChoice(content, "Text translation",
                "Translate with Google · on device", "Transcript only", false);
        addRadio(translator, "Luna · paid for every phrase");
        RadioButton gemma = addRadio(translator, "Gemma 4 · Cloudflare allowance");
        translator.check(translator.getChildAt(app.mode).getId());
        content.addView(label("Gemma uses up to four previous lines. Device translation is the backup and may download a language pack. No automatic switch to Luna.", 14, MUTED, false));
        RadioGroup voices = addSettingsChoice(content, "Mandarin voice",
                "OpenAI cloud voice · paid", "Offline Android voice", tabletVoice);
        TextView voiceSetup = link("Set up offline Mandarin voice", MINT);
        voiceSetup.setOnClickListener(v -> voicePrompt());
        content.addView(voiceSetup);

        TextView cloudflareOnly = link("Use Cloudflare only", MINT);
        cloudflareOnly.setOnClickListener(v -> {
            transcriber.check(transcriber.getChildAt(1).getId());
            translator.check(gemma.getId());
            voices.check(voices.getChildAt(1).getId());
            toast("Whisper, Gemma and offline voice selected. Tap Connect to save.");
        });
        content.addView(cloudflareOnly, 0);
        TextView setup = link("Set up my Cloudflare", MINT);
        setup.setOnClickListener(v -> showCloudflareSetup(address, code, cloudflareOnly));
        content.addView(setup, 0);
        if (app.backend == null) {
            TextView existing = label("Already have a Worker? Enter your existing address and app code below. Choose Use Cloudflare only for Whisper and Gemma.", 13, MUTED, false);
            existing.setPadding(0, 0, 0, dp(8));
            content.addView(existing, 2);
        }
        Switch aloud = new Switch(this);
        aloud.setText("Read Mandarin translations aloud");
        aloud.setChecked(readAloud);
        aloud.setPadding(0, dp(8), 0, dp(8));
        content.addView(aloud);
        TextView message = label("", 14, SAND, false);
        message.setPadding(0, dp(8), 0, 0);
        content.addView(message);

        ScrollView view = new ScrollView(this);
        view.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Settings")
                .setView(view)
                .setPositiveButton("Connect", null)
                .setNeutralButton("Try demo", (d, which) -> {
                    stopSpeech();
                    app.cancelWaiting();
                    demoMode = true;
                    preferences.edit().putBoolean("demo", true).apply();
                    applyLayout();
                    updateStatus();
                })
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        // Set after show() so that a failed check keeps the dialog open.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(connect -> {
            String endpoint = address.getText().toString().trim();
            String access = code.getText().toString().trim();
            boolean whisper = transcriber.getCheckedRadioButtonId() == transcriber.getChildAt(1).getId();
            boolean offlineVoice = voices.getCheckedRadioButtonId() == voices.getChildAt(1).getId();
            int newMode = translator.indexOfChild(translator.findViewById(translator.getCheckedRadioButtonId()));
            boolean aloudChecked = aloud.isChecked();
            BackendClient client;
            try {
                client = new BackendClient(endpoint, access, whisper);
            } catch (IllegalArgumentException e) {
                message.setText(e.getMessage());
                return;
            }
            connect.setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(false);
            message.setText("Checking connection…");
            connections.execute(() -> {
                try {
                    client.check();
                    if (newMode == LiveApp.GEMMA && !client.supportsGemma) {
                        throw new IOException("This Worker needs the v1.4 Gemma update. Your previous settings are still active.");
                    }
                    if (!client.supportsOpenAI && (!whisper || newMode == LiveApp.CLOUD || !offlineVoice)) {
                        throw new IOException("No OpenAI key on this Worker. Tap Use Cloudflare only, then Connect.");
                    }
                    main.post(() -> {
                        if (destroyed || !dialog.isShowing()) return;
                        connected(client, endpoint, access, newMode, whisper, offlineVoice, aloudChecked);
                        dialog.dismiss();
                    });
                } catch (Exception e) {
                    main.post(() -> {
                        if (destroyed || !dialog.isShowing()) return;
                        message.setText(errorText(e));
                        connect.setEnabled(true);
                        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(true);
                    });
                }
            });
        });
    }

    private void connected(BackendClient client, String endpoint, String access, int mode,
            boolean whisper, boolean offlineVoice, boolean aloud) {
        stopSpeech();
        app.cancelWaiting();
        if (!endpoint.equals(preferences.getString("endpoint", ""))
                || !access.equals(preferences.getString("access", ""))) {
            clearCaptions();
        }
        app.mode = mode;
        app.gemmaRetry = 0;
        preferences.edit()
                .remove("setupDraft")
                .putString("endpoint", BackendClient.normalizedEndpoint(endpoint))
                .putString("access", access)
                .putBoolean("demo", false)
                .putBoolean("cloudflareWhisper", whisper)
                .putBoolean("hasOpenAI", client.supportsOpenAI)
                .putBoolean("hasGemma", client.supportsGemma)
                .putInt("translationMode", mode)
                .putBoolean("tabletVoice", offlineVoice)
                .putBoolean("readAloud", aloud)
                .apply();
        app.backend = client;
        cloudflareWhisper = whisper;
        tabletVoice = offlineVoice;
        readAloud = aloud;
        demoMode = false;
        resetRows();
        applyLayout();
        if (mode == LiveApp.LOCAL) app.prepareModel();
        render();
    }

    private void showCloudflareSetup(EditText address, EditText code, TextView cloudflareOnly) {
        boolean resumable = preferences.contains("setupDraft");
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("Your own Cloudflare Worker")
                .setMessage("For a new server only. If you already have one, keep your address and code.\n\n1. Copy your private app code and open Cloudflare. Sign in and follow the prompts to deploy a copy.\n\n2. Paste the code into APP_ACCESS_TOKEN. Keep it private.\n\n3. Copy the deployed Worker’s HTTPS address, return here, paste it and tap Connect. The app fills the code for you.\n\nWhisper and Gemma share your daily allowance. OpenAI is optional.")
                .setPositiveButton("Copy code & deploy", (d, which) -> {
                    ClipData clip = ClipData.newPlainText("Private app code", prepareSetup(address, code, cloudflareOnly));
                    PersistableBundle extras = new PersistableBundle();
                    extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                    clip.getDescription().setExtras(extras);
                    getSystemService(ClipboardManager.class).setPrimaryClip(clip);
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                                "https://deploy.workers.cloudflare.com/?url=https://github.com/Dargeron/mandarin-translator")));
                    } catch (ActivityNotFoundException e) {
                        toast("Open the Deploy to Cloudflare button on the app’s GitHub page.");
                    }
                })
                .setNegativeButton("Cancel", null);
        if (resumable) {
            dialog.setNeutralButton("Resume", (d, which) -> prepareSetup(address, code, cloudflareOnly));
        }
        dialog.show();
    }

    /** Creates the private code once, so it survives leaving the app in the middle of the setup. */
    private String prepareSetup(EditText address, EditText code, TextView cloudflareOnly) {
        String draft = preferences.getString("setupDraft", null);
        if (draft == null) {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            draft = "li_" + Base64.encodeToString(random, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            preferences.edit().putString("setupDraft", draft).apply();
        }
        address.setText("");
        code.setText(draft);
        cloudflareOnly.performClick();
        address.requestFocus();
        return draft;
    }

    private RadioGroup addSettingsChoice(LinearLayout parent, String title, String first, String second,
            boolean secondChecked) {
        TextView heading = label(title, 14, TEXT, true);
        heading.setPadding(0, dp(12), 0, 0);
        parent.addView(heading);
        RadioGroup group = new RadioGroup(this);
        group.setOrientation(RadioGroup.VERTICAL);
        addRadio(group, first);
        addRadio(group, second);
        group.check(group.getChildAt(secondChecked ? 1 : 0).getId());
        parent.addView(group);
        return group;
    }

    private RadioButton addRadio(RadioGroup group, String text) {
        RadioButton button = new RadioButton(this);
        button.setId(View.generateViewId());
        button.setText(text);
        group.addView(button);
        return button;
    }

    // Status

    private void updateStatus() {
        long pending = app.pending();
        boolean active = app.active();
        boolean stopping = app.stopping;
        boolean listening = app.recording && !stopping;
        boolean busy = active || demoRunning;

        paceButton.setText(PACES[app.pace()] + " ▾");
        paceButton.setEnabled(!active && pending == 0);
        paceButton.setAlpha(active || pending > 0 ? 0.65f : 1);
        mic.setText("Mic · " + MIC_NAMES[preferences.getInt("micMode", SpeechGate.AUTO)]);
        mic.setVisibility(demoMode ? View.GONE : View.VISIBLE);

        String translator;
        if (app.mode == LiveApp.GEMMA) {
            translator = app.useLocalBackup() ? "Google backup" : "Gemma 4";
        } else if (app.mode == LiveApp.CLOUD) {
            translator = "Luna · paid";
        } else if (app.mode == LiveApp.ORIGINAL) {
            translator = "Transcript only";
        } else if (app.prepared) {
            translator = "Device translation";
        } else {
            translator = app.preparing ? "Preparing language pack…" : "Transcript only · retry pack in Settings";
        }
        String transcriber = cloudflareWhisper ? "Cloudflare Whisper" : "GPT‑Transcribe";

        String title;
        String detail;
        if (demoMode) {
            title = "Demo mode";
            detail = "Sample conversation · microphone off";
        } else if (playing) {
            title = tabletVoice ? "Playing Mandarin on device" : "Playing AI-generated Mandarin";
            detail = listening ? "Listening resumes when playback ends" : "Chinese translation";
        } else if (listening) {
            title = "Listening";
            detail = transcriber + " · " + translator + (pending > 0 ? " · " + pending + " pending" : "");
        } else if (stopping) {
            title = "Stopping microphone…";
            detail = "Finishing the last audio clip";
        } else if (app.finishing) {
            title = "Mic off · " + app.outstanding() + " pending";
            detail = "Finishing recorded speech. Cancel keeps visible text.";
        } else if (pending > 0) {
            title = "Finishing captions";
            detail = "Microphone off";
        } else if (active) {
            title = "Opening microphone";
            detail = "Mandarin and English";
        } else if (app.backend == null) {
            title = "Ready to connect";
            detail = "Connect your backend or try the demo";
        } else {
            title = "Ready";
            detail = transcriber + " · " + translator;
        }
        if (app.saveAfterStop) title = "Finishing transcript…";
        if (app.inService && listening) title = "Listening · background enabled";

        if (active && !app.inService) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        status.setText(title);
        status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);
        statusDetail.setText(detail);
        statusDetail.setMaxLines(2);
        statusDetail.setEllipsize(TextUtils.TruncateAt.END);
        statusDetail.setVisibility(width >= 500 || app.entries.isEmpty() ? View.VISIBLE : View.GONE);
        indicator.setBackground(box(listening || demoRunning ? MINT : BORDER, 0, 100));

        settings.setEnabled(!busy && !app.finishing && pending == 0);
        clear.setEnabled(!app.saveAfterStop);
        clear.setAlpha(app.saveAfterStop ? 0.4f : 1);
        boolean blank = app.entries.isEmpty();
        clear.setVisibility(!blank || pending > 0 || stopping ? View.VISIBLE : View.GONE);
        save.setVisibility((blank || app.started == 0) && !active ? View.GONE : View.VISIBLE);
        boolean saving = app.saving || app.saveAfterStop;
        save.setEnabled(!saving && !demoRunning);
        save.setText(saving ? "Saving…" : "Save");
        credits.setEnabled(!active || app.inService);
        history.setEnabled(!saving && (!active || app.inService));
        screenOff.setEnabled(!busy);
        screenOff.setVisibility(demoMode ? View.GONE : View.VISIBLE);
        listen.setText(busy ? (stopping ? "Stopping…" : "Stop")
                : app.finishing ? "Cancel"
                : demoMode ? "Play sample"
                : app.backend == null ? "Set up" : "Listen");
        listen.setEnabled(!stopping && !app.saveAfterStop
                && (busy || app.finishing || pending < LiveApp.MAX_PENDING));
    }

    static String errorText(Exception e) {
        if (e instanceof SocketTimeoutException) return "The connection timed out.";
        if (e instanceof UnknownHostException || e instanceof ConnectException) {
            return "Couldn’t reach the backend. Check the address and connection.";
        }
        if (e instanceof SSLException) return "The backend’s HTTPS connection failed.";
        if (e instanceof JSONException) return "The server didn’t return a Live Interpreter response.";
        String message = e.getMessage();
        return message == null || message.isEmpty() ? "The connection failed." : message;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    // View helpers

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private LinearLayout row() {
        return new LinearLayout(this);
    }

    private static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
    }

    private View rule() {
        View rule = new View(this);
        rule.setBackgroundColor(BORDER);
        return rule;
    }

    private TextView label(String text, int size, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
    }

    private TextView button(String text, int fill, int ink) {
        TextView view = label(text, 15, ink, true);
        view.setGravity(Gravity.CENTER);
        view.setFocusable(true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE), box(fill, BORDER, 15), null));
        view.setTextColor(new ColorStateList(
                new int[][] {{-android.R.attr.state_enabled}, {}}, new int[] {0xff73857b, ink}));
        return view;
    }

    private TextView link(String text, int color) {
        TextView view = label(text, 14, color, true);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setMinHeight(dp(48));
        view.setPadding(dp(8), 0, dp(12), 0);
        view.setFocusable(true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(RIPPLE), null, box(Color.WHITE, 0, 10)));
        return view;
    }

    private TextView compact(String text, int color) {
        TextView view = link(text, color);
        view.setMinHeight(dp(44));
        view.setMinWidth(dp(44));
        view.setGravity(Gravity.CENTER);
        view.setTextSize(13);
        view.setSingleLine(true);
        view.setPadding(dp(10), 0, dp(10), 0);
        return view;
    }

    private GradientDrawable box(int fill, int stroke, int radius) {
        GradientDrawable box = new GradientDrawable();
        box.setColor(fill);
        box.setCornerRadius(dp(radius));
        if (stroke != 0) box.setStroke(dp(1), stroke);
        return box;
    }
}
