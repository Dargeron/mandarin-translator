package app.liveinterpreter;

import static app.liveinterpreter.Shots.await;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Rotation, recreation and the microphone's life around the screens. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp.class, sdk = 35)
public final class ScreensTest {
    private LiveApp app;

    @Before
    public void start() {
        RuntimeEnvironment.setQualifiers(Shots.LAND);
        app = (LiveApp) RuntimeEnvironment.getApplication();
        await(() -> app.pinyin != null && app.conversation.restored());
        BackendClient client = new BackendClient("http://127.0.0.1:9", FakeWorker.CODE, true);
        client.supportsGemma = true;
        app.connect(client, "http://127.0.0.1:9", FakeWorker.CODE, Prefs.GEMMA);
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS);
        for (int i = 0; i < 60; i++) {
            Line line = new Line("我们第" + i + "次见面了", "zh", "", List.of());
            line.translated = "We met for time " + i;
            app.conversation.lines.add(line);
        }
    }

    private static void idle() {
        for (int i = 0; i < 5; i++) shadowOf(Looper.getMainLooper()).idle();
    }

    /** Robolectric doesn't size a window that it recreated. */
    private static void layOut(android.app.Activity activity, int width, int height) {
        idle();
        View window = activity.getWindow().getDecorView();
        for (int i = 0; i < 4; i++) {
            window.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            window.layout(0, 0, width, height);
            idle();
        }
    }

    @Test
    public void rotationKeepsThePlaceAndTheSession() {
        ActivityController<MainActivity> main = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        ListView list = main.get().findViewById(R.id.lines);
        assertEquals("starts at the end", 59, list.getLastVisiblePosition());
        main.get().findViewById(R.id.listen).performClick();
        await(() -> app.microphone.recording());
        assertFalse(app.microphone.background());

        // As a finger would: scroll back, then let go.
        shadowOf(list).getOnScrollListener().onScrollStateChanged(list, 1);
        list.setTranscriptMode(ListView.TRANSCRIPT_MODE_DISABLED);
        list.setSelection(20);
        idle();
        shadowOf(list).getOnScrollListener().onScrollStateChanged(list, 0);
        idle();
        assertEquals(View.VISIBLE, main.get().findViewById(R.id.latest).getVisibility());
        int place = list.getFirstVisiblePosition();

        RuntimeEnvironment.setQualifiers(Shots.PORT);
        main.configurationChange(app.getResources().getConfiguration());
        layOut(main.get(), 1200, 1920);
        ListView turned = main.get().findViewById(R.id.lines);
        assertTrue(turned != list);
        assertEquals(place, turned.getFirstVisiblePosition());
        assertTrue("still listening", app.microphone.recording());

        main.get().findViewById(R.id.latest).performClick();
        layOut(main.get(), 1200, 1920);
        assertEquals(59, turned.getLastVisiblePosition());
        assertEquals(View.GONE, main.get().findViewById(R.id.latest).getVisibility());

        main.pause().stop();
        await(() -> !app.microphone.active());
        assertFalse(app.prefs.store.getBoolean("listening", true));
    }

    @Test
    public void thePinyinSwitchReachesEveryLineAndIsRemembered() {
        ActivityController<MainActivity> main = Robolectric.buildActivity(MainActivity.class).setup();
        idle();
        ListView list = main.get().findViewById(R.id.lines);
        assertEquals(list.getChildCount(), annotated(list));
        long start = System.nanoTime();
        main.get().findViewById(R.id.pinyin).performClick();
        idle();
        System.out.printf("pinyin switched on %d visible lines in %.0f ms%n", list.getChildCount(), (System.nanoTime() - start) / 1e6);
        assertEquals(0, annotated(list));
        main.recreate();
        layOut(main.get(), 1920, 1200);
        assertTrue(((ListView) main.get().findViewById(R.id.lines)).getChildCount() > 0);
        assertEquals(0, annotated(main.get().findViewById(R.id.lines)));
        main.get().findViewById(R.id.pinyin).performClick();
        layOut(main.get(), 1920, 1200);
        list = main.get().findViewById(R.id.lines);
        assertEquals(list.getChildCount(), annotated(list));
    }

    private static int annotated(ListView list) {
        int count = 0;
        for (int i = 0; i < list.getChildCount(); i++) {
            PairLayout pair = (PairLayout) ((LineView) list.getChildAt(i)).getChildAt(0);
            CharSequence text = ((TextView) pair.getChildAt(0)).getText();
            if (text instanceof android.text.Spanned && ((android.text.Spanned) text).getSpans(0, text.length(), RubySpan.class).length > 0) count++;
        }
        return count;
    }

    @Test
    public void backgroundListeningUsesAServiceThatOnlyATapStarts() {
        app.prefs.put("screenOff", true);
        ActivityController<MainActivity> main = Robolectric.buildActivity(MainActivity.class).setup();
        main.get().findViewById(R.id.listen).performClick();
        Intent started = shadowOf(app).getNextStartedService();
        assertEquals(ListeningService.START, started.getAction());
        ServiceController<ListeningService> service = Robolectric.buildService(ListeningService.class, started).create().startCommand(0, 1);
        await(() -> app.microphone.recording());
        assertTrue(app.microphone.background());
        assertEquals(ListeningService.NOTICE, shadowOf(service.get()).getLastForegroundNotificationId());
        main.pause().stop();
        idle();
        assertTrue("goes on out of sight", app.microphone.recording());
        service.get().onStartCommand(new Intent(ListeningService.STOP), 0, 2);
        await(() -> !app.microphone.active());
        assertTrue(shadowOf(service.get()).isStoppedBySelf());

        // After process death, Android may deliver an old start again. It must not open the microphone.
        ServiceController<ListeningService> stale = Robolectric.buildService(ListeningService.class, started).create().startCommand(0, 1);
        idle();
        assertFalse(app.microphone.active());
        assertTrue(shadowOf(stale.get()).isStoppedBySelf());
    }

    @Test
    public void stoppingBeforeTheServiceIsUpIsHarmless() {
        app.prefs.put("screenOff", true);
        ActivityController<MainActivity> main = Robolectric.buildActivity(MainActivity.class).setup();
        View listen = main.get().findViewById(R.id.listen);
        listen.performClick();
        listen.performClick();
        assertFalse(app.microphone.active());
        Intent started = shadowOf(app).getNextStartedService();
        ServiceController<ListeningService> service = Robolectric.buildService(ListeningService.class, started).create().startCommand(0, 1);
        idle();
        assertFalse(app.microphone.active());
        assertNull(shadowOf(service.get()).getLastForegroundNotification());
    }

    @Test
    public void halfTypedSettingsSurviveRotation() {
        ActivityController<SettingsActivity> settings = Robolectric.buildActivity(SettingsActivity.class).setup();
        ((EditText) settings.get().findViewById(R.id.address)).setText("https://half-typed");
        RuntimeEnvironment.setQualifiers(Shots.PORT);
        settings.configurationChange(app.getResources().getConfiguration());
        idle();
        assertEquals("https://half-typed", ((EditText) settings.get().findViewById(R.id.address)).getText().toString());
    }
}
