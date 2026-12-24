package app.liveinterpreter;

import static org.junit.Assume.assumeTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.widget.PopupWindow;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Draws the real screens to PNG files. Runs only when SHOTS names a directory. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp.class, sdk = 35)
public class Shots {
    static final String LAND = "w1280dp-h800dp-land-notnight-hdpi";
    static final String PORT = "w800dp-h1280dp-port-notnight-hdpi";
    static final String PHONE = "w411dp-h891dp-port-notnight-xhdpi";
    static final String PHONE_LAND = "w891dp-h411dp-land-notnight-xhdpi";

    private LiveApp app;
    private ActivityController<? extends Activity> controller;

    private void start(String qualifiers, boolean dark) {
        assumeTrue(System.getenv("SHOTS") != null);
        RuntimeEnvironment.setQualifiers(dark ? qualifiers.replace("notnight", "night") : qualifiers);
        app = (LiveApp) RuntimeEnvironment.getApplication();
        await(() -> app.pinyin != null && app.conversation.restored());
    }

    static void await(java.util.function.BooleanSupplier done) {
        for (int i = 0; i < 500 && !done.getAsBoolean(); i++) {
            shadowOf(Looper.getMainLooper()).idle();
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }
        if (!done.getAsBoolean()) throw new IllegalStateException("Timed out");
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void close() {
        if (controller != null) controller.close();
    }

    private void connect() {
        BackendClient client = new BackendClient("https://live-interpreter.example.workers.dev", "test-code-test-code-test-code", true);
        client.supportsGemma = true;
        client.supportsOpenAI = false;
        app.connect(client, "https://live-interpreter.example.workers.dev", "test-code-test-code-test-code", Prefs.GEMMA);
    }

    private Line line(String source, String text, String translated) {
        Line line = new Line(text, source, source, List.of());
        line.translated = translated;
        line.gemma = !translated.isEmpty();
        app.conversation.lines.add(line);
        return line;
    }

    private void talk() {
        line("en", "Hi! Sorry I’m late, the bus took forever.", "嗨！不好意思我来晚了，公交车等了好久。");
        line("zh", "没事儿，我也刚到。你吃饭了吗？", "No problem, I just got here too. Have you eaten?");
        line("zh", "我本来想约大家明天下午三点在地铁站见，但听说那边在修路，从出口到图书馆得绕一大圈。",
                "I was going to suggest we meet at the subway station at three tomorrow afternoon, but I hear there’s roadwork and it’s quite a detour from the exit to the library.");
        line("en", "Could we make it four instead? That way I can pick up the books on the way and meet you by the river.",
                "我们能不能改到四点？这样我就能顺路取书，然后去河边跟你们碰面。");
        line("zh", "没问题。你还记得上次我们一起看日落的那座桥吗？我们就在桥下等你。",
                "Sure. Remember the bridge where we watched the sunset last time? We’ll wait for you under it.");
    }

    private <T extends Activity> T open(Class<T> type) {
        return open(new Intent(app, type), type);
    }

    private <T extends Activity> T open(Intent intent, Class<T> type) {
        ActivityController<T> made = Robolectric.buildActivity(type, intent);
        controller = made;
        made.setup();
        shadowOf(Looper.getMainLooper()).idle();
        return made.get();
    }

    private void save(String name, PopupWindow popup) throws Exception {
        for (int i = 0; i < 4; i++) shadowOf(Looper.getMainLooper()).idle();
        View root = controller.get().getWindow().getDecorView();
        Bitmap bitmap = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        root.draw(canvas);
        if (popup != null) {
            View panel = popup.getContentView().getRootView();
            android.view.WindowManager.LayoutParams at = (android.view.WindowManager.LayoutParams) panel.getLayoutParams();
            canvas.translate(at.x, at.y);
            panel.draw(canvas);
        }
        File file = new File(System.getenv("SHOTS"), name + ".png");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }

    private PopupWindow popup(MainActivity activity, int tool) throws Exception {
        activity.findViewById(tool).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        java.lang.reflect.Field field = MainActivity.class.getDeclaredField("popup");
        field.setAccessible(true);
        return (PopupWindow) field.get(activity);
    }

    private void live(MainActivity activity, String status) {
        ListenButton listen = activity.findViewById(R.id.listen);
        listen.setMeter(() -> 0);
        listen.setState(ListenButton.LIVE);
        listen.show(0.25f, 0.7f, 0.95f, 0.5f, 0.8f);
        ((android.widget.TextView) activity.findViewById(R.id.listen_label)).setText("Stop");
        ((android.widget.TextView) activity.findViewById(R.id.status)).setText(status);
    }

    private void listening(String qualifiers, boolean dark, String name) throws Exception {
        start(qualifiers, dark);
        connect();
        talk();
        MainActivity activity = open(MainActivity.class);
        live(activity, "Hearing speech");
        save(name, null);
    }

    @Test
    public void listeningLandscape() throws Exception {
        listening(LAND, false, "listening-landscape-light");
    }

    @Test
    public void listeningLandscapeDark() throws Exception {
        listening(LAND, true, "listening-landscape-dark");
    }

    @Test
    public void listeningPortrait() throws Exception {
        listening(PORT, false, "listening-portrait-light");
    }

    @Test
    public void listeningPortraitDark() throws Exception {
        listening(PORT, true, "listening-portrait-dark");
    }

    @Test
    public void listeningPhone() throws Exception {
        listening(PHONE, false, "listening-phone-light");
    }

    @Test
    public void listeningPhoneDark() throws Exception {
        listening(PHONE, true, "listening-phone-dark");
    }

    @Test
    public void listeningPhoneLandscape() throws Exception {
        listening(PHONE_LAND, false, "listening-phone-landscape");
    }

    @Test
    public void largeFont() throws Exception {
        start(PHONE, false);
        RuntimeEnvironment.setFontScale(1.3f);
        connect();
        talk();
        open(MainActivity.class);
        save("listening-phone-font-1.3", null);
    }

    @Test
    public void emptyFirstRun() throws Exception {
        start(LAND, false);
        open(MainActivity.class);
        save("empty-first-run-landscape", null);
    }

    @Test
    public void emptyFirstRunPhone() throws Exception {
        start(PHONE, true);
        open(MainActivity.class);
        save("empty-first-run-phone-dark", null);
    }

    @Test
    public void emptyConnected() throws Exception {
        start(PORT, true);
        connect();
        open(MainActivity.class);
        save("empty-ready-portrait-dark", null);
    }

    @Test
    public void withoutPinyin() throws Exception {
        start(LAND, false);
        connect();
        app.prefs.put("pinyin", false);
        talk();
        open(MainActivity.class);
        save("without-pinyin-landscape", null);
    }

    @Test
    public void actionsAndStates() throws Exception {
        start(LAND, true);
        connect();
        talk();
        line("zh", "那我们几点出发？", "");
        Line last = app.conversation.lines.get(5);
        last.state = Line.State.TRANSLATING;
        last.note = Conversation.TRANSLATING;
        MainActivity activity = open(MainActivity.class);
        android.widget.ListView list = activity.findViewById(R.id.lines);
        list.performItemClick(null, 3, 3);
        save("line-actions-landscape-dark", null);
    }

    @Test
    public void errors() throws Exception {
        start(PORT, false);
        connect();
        line("zh", "你听得见吗？", "Can you hear me?");
        Line lost = line("en", "Let me find somewhere quieter.", "");
        lost.note = Conversation.NOT_TRANSLATED;
        app.conversation.lines.add(Line.notice("No connection to your Worker. Check the internet connection."));
        MainActivity activity = open(MainActivity.class);
        android.widget.ListView list = activity.findViewById(R.id.lines);
        list.performItemClick(null, 1, 1);
        ((android.widget.TextView) activity.findViewById(R.id.status)).setText("No connection. 3 phrases are waiting to be sent.");
        save("offline-portrait-light", null);
    }

    @Test
    public void acrossTheTable() throws Exception {
        start(PORT, false);
        connect();
        app.prefs.put("layout", Prefs.ACROSS_TABLE);
        talk();
        live(open(MainActivity.class), "Listening");
        save("across-the-table-portrait", null);
    }

    @Test
    public void readingPanel() throws Exception {
        start(LAND, false);
        connect();
        talk();
        MainActivity activity = open(MainActivity.class);
        save("text-panel-landscape", popup(activity, R.id.reading));
    }

    @Test
    public void readingPanelPhone() throws Exception {
        start(PHONE, true);
        connect();
        talk();
        MainActivity activity = open(MainActivity.class);
        save("text-panel-phone-dark", popup(activity, R.id.reading));
    }

    @Test
    public void morePanel() throws Exception {
        start(PORT, false);
        connect();
        talk();
        MainActivity activity = open(MainActivity.class);
        save("more-panel-portrait", popup(activity, R.id.more));
    }

    @Test
    public void showLarge() throws Exception {
        start(LAND, true);
        connect();
        open(new Intent(app, ShowActivity.class).putExtra("chinese", "我们能不能改到四点？")
                .putExtra("english", "Could we make it four instead?").putExtra("google", true), ShowActivity.class);
        save("show-large-landscape-dark", null);
    }

    private void fillHistory() {
        long time = 1_798_000_000_000L;
        String[][] first = {
            {"zh", "你好，请问这个多少钱？", "Hello, how much is this?"},
            {"zh", "我们周末去爬山吧，天气预报说是晴天。", "Let’s go hiking this weekend. The forecast says it’ll be sunny."},
            {"en", "Do you know a good place for noodles nearby?", "你知道附近哪里有好吃的面馆吗？"}};
        for (String[] start : first) {
            java.util.ArrayList<TranscriptStore.Row> rows = new java.util.ArrayList<>();
            rows.add(new TranscriptStore.Row(start[1], start[2], start[0], TranscriptStore.GOOGLE));
            rows.add(new TranscriptStore.Row("Is there a bus, or should we drive?", "有公交车吗，还是我们开车去？", "en", TranscriptStore.GOOGLE));
            rows.add(new TranscriptStore.Row("坐地铁去比较方便，下了车走十分钟就到了。", "The subway is easier. It’s a ten-minute walk from the station.", "zh", TranscriptStore.GOOGLE));
            app.store.add(time, rows);
            time -= 90_000_000L;
        }
    }

    @Test
    public void history() throws Exception {
        start(LAND, false);
        fillHistory();
        HistoryActivity activity = open(HistoryActivity.class);
        await(() -> ((android.widget.ListView) activity.findViewById(R.id.lines)).getCount() > 0);
        save("history-landscape-light", null);
    }

    @Test
    public void historyPhone() throws Exception {
        start(PHONE, true);
        fillHistory();
        HistoryActivity activity = open(HistoryActivity.class);
        await(() -> ((android.widget.ListView) activity.findViewById(R.id.conversations)).getCount() > 0);
        save("history-phone-dark", null);
        ((android.widget.ListView) activity.findViewById(R.id.conversations)).performItemClick(null, 1, 1);
        await(() -> ((android.widget.ListView) activity.findViewById(R.id.lines)).getCount() > 0);
        save("history-transcript-phone-dark", null);
    }

    @Test
    public void settingsConnected() throws Exception {
        start(LAND, false);
        connect();
        open(SettingsActivity.class);
        save("settings-landscape-light", null);
    }

    @Test
    public void settingsEnd() throws Exception {
        start(LAND, true);
        connect();
        SettingsActivity activity = open(SettingsActivity.class);
        ((android.widget.ScrollView) activity.findViewById(R.id.scroll_preferences)).scrollTo(0, 100_000);
        ((android.widget.ScrollView) activity.findViewById(R.id.scroll)).scrollTo(0, 100_000);
        save("settings-end-landscape-dark", null);
    }

    @Test
    public void settingsNew() throws Exception {
        start(PORT, true);
        SettingsActivity activity = open(SettingsActivity.class);
        ((android.widget.RadioGroup) activity.findViewById(R.id.route)).check(R.id.route_new);
        save("setup-portrait-dark", null);
    }

    @Test
    public void settingsPhone() throws Exception {
        start(PHONE, false);
        open(SettingsActivity.class);
        save("setup-phone-light", null);
    }

}
