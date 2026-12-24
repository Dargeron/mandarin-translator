package app.liveinterpreter;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.dargeron.pinyin.Pinyin;

/** Owns everything that outlives a screen. Activities only show it. */
public class LiveApp extends Application implements Application.ActivityLifecycleCallbacks {
    private final Handler main = new Handler(Looper.getMainLooper());
    /** All database work and transcript files, in order. */
    final ExecutorService disk = Executors.newSingleThreadExecutor();
    private final ArrayList<Runnable> observers = new ArrayList<>();
    private int visibleActivities;

    Prefs prefs;
    TranscriptStore store;
    CloudBudget budget;
    /** Null until a Worker is connected. */
    BackendClient backend;
    Conversation conversation;
    Microphone microphone;
    Speaker speaker;
    /** Null for a moment after the app starts. */
    volatile Pinyin pinyin;
    /** Android closed the app while it was listening. */
    boolean interrupted;

    @Override
    public void onCreate() {
        super.onCreate();
        // Before anything else, so that the first line doesn't wait for it.
        Thread dictionary = new Thread(() -> {
            try {
                pinyin = Pinyin.load();
                main.post(this::changed);
            } catch (IOException | RuntimeException e) {
                main.post(() -> toast("The pinyin dictionary couldn’t be read. Install the app again."));
            }
        }, "pinyin");
        dictionary.start();

        prefs = new Prefs(this);
        store = new TranscriptStore(this);
        budget = new CloudBudget(prefs.store);
        conversation = new Conversation(this, main);
        microphone = new Microphone(this, main);
        speaker = new Speaker(this, main);
        registerActivityLifecycleCallbacks(this);
        interrupted = prefs.store.getBoolean("listening", false);
        if (interrupted) prefs.put("listening", false);
        try {
            backend = new BackendClient(prefs.endpoint(), prefs.accessCode(), prefs.whisper());
            backend.supportsOpenAI = prefs.store.getBoolean("hasOpenAI", true);
            backend.supportsGemma = prefs.store.getBoolean("hasGemma", false);
        } catch (IllegalArgumentException e) {
            // Not set up yet.
        }
        disk.execute(() -> {
            TranscriptStore.Current current = null;
            try {
                current = store.current();
            } catch (RuntimeException e) {
                main.post(() -> toast("Your last conversation couldn’t be opened."));
            }
            TranscriptStore.Current found = current;
            main.post(() -> conversation.restore(found));
        });
    }

    /** Replaced in tests, where ML Kit isn't available. */
    LocalTranslation localTranslation() {
        return new LocalTranslation();
    }

    /** Takes over a Worker that has just answered. */
    void connect(BackendClient client, String endpoint, String access, int engine) {
        prefs.store.edit()
                .remove("setupDraft")
                .remove("demo")
                .putString("endpoint", BackendClient.normalizedEndpoint(endpoint))
                .putString("access", access)
                .putBoolean("cloudflareWhisper", client.cloudflareWhisper)
                .putBoolean("hasOpenAI", client.supportsOpenAI)
                .putBoolean("hasGemma", client.supportsGemma)
                .putInt("translationMode", engine)
                .apply();
        if (!client.supportsOpenAI) prefs.put("tabletVoice", true);
        backend = client;
        conversation.retryGemma();
        if (engine == Prefs.DEVICE) conversation.preparePack();
        changed();
    }

    void observe(Runnable observer) {
        observers.add(observer);
    }

    void ignore(Runnable observer) {
        observers.remove(observer);
    }

    /** Tells every visible screen that something changed. */
    void changed() {
        for (Runnable observer : new ArrayList<>(observers)) observer.run();
    }

    void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    // Without "Keep listening when locked", listening ends when the app leaves the screen. Rotation
    // and moving between the app's own screens don't count.

    @Override
    public void onActivityStarted(Activity activity) {
        visibleActivities++;
    }

    @Override
    public void onActivityStopped(Activity activity) {
        visibleActivities--;
        conversation.storeChanges();
        if (visibleActivities > 0 || activity.isChangingConfigurations()) return;
        speaker.allow(false);
        if (microphone.active() && !microphone.background()) microphone.stop();
    }

    @Override
    public void onActivityResumed(Activity activity) {
        speaker.allow(true);
    }

    @Override
    public void onActivityPaused(Activity activity) {}

    @Override
    public void onActivityCreated(Activity activity, Bundle state) {}

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle state) {}

    @Override
    public void onActivityDestroyed(Activity activity) {}
}
