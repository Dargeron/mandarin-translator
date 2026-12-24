package app.liveinterpreter;

import android.content.Intent;
import android.os.Handler;

/**
 * A listening session, from the tap on Listen to the last recorded clip. State belongs to the main
 * thread. Only a tap in the app starts one: Android doesn't let a background app open the
 * microphone, and neither does this class.
 */
final class Microphone {
    private final LiveApp app;
    private final Handler main;
    private AudioCapture capture;
    /** The service that keeps the session alive in the background, once it runs. */
    private ListeningService service;
    private int session;
    private boolean starting;
    private boolean recording;
    private boolean stopping;
    private boolean muted;
    private boolean background;
    private long since;

    Microphone(LiveApp app, Handler main) {
        this.app = app;
        this.main = main;
    }

    boolean active() {
        return starting || capture != null;
    }

    boolean recording() {
        return recording;
    }

    boolean stopping() {
        return stopping;
    }

    /** This session goes on when the app is out of sight or the screen is off. */
    boolean background() {
        return background;
    }

    /** Counts sessions, to recognise results that belong to an earlier one. */
    int session() {
        return session;
    }

    /** When recording began. */
    long since() {
        return since;
    }

    float level() {
        AudioCapture current = capture;
        return current == null || muted ? 0 : current.level();
    }

    boolean hearing() {
        AudioCapture current = capture;
        return current != null && current.hearing();
    }

    void start(boolean inBackground) {
        if (active() || app.backend == null) return;
        session++;
        background = inBackground;
        starting = true;
        app.conversation.resume();
        app.prefs.put("listening", true);
        if (inBackground) {
            try {
                // A plain start, which is allowed because the user has just tapped in the app. After
                // startForegroundService, Android would crash the app if Stop came too quickly.
                app.startService(new Intent(app, ListeningService.class)
                        .setAction(ListeningService.START)
                        .putExtra("session", session));
            } catch (RuntimeException e) {
                serviceFailed();
            }
        } else {
            record();
        }
        app.changed();
    }

    boolean awaits(int wanted) {
        return starting && wanted == session;
    }

    void serviceReady(ListeningService ready) {
        service = ready;
        record();
        app.changed();
    }

    void serviceFailed() {
        starting = false;
        background = false;
        app.prefs.put("listening", false);
        app.conversation.notice("Listening with the screen off isn’t possible now. Allow notifications for this app, or turn off “Keep listening when locked” in Settings.");
        app.changed();
    }

    private void record() {
        starting = false;
        BackendClient client = app.backend;
        app.conversation.warmUp(client);
        capture = new AudioCapture(app.prefs.pace(), app.conversation.epoch(), new AudioCapture.Listener() {
            @Override
            public void clip(byte[] wav, boolean more, long epoch) {
                main.post(() -> {
                    if (epoch == app.conversation.epoch()) app.conversation.clip(client, wav, more);
                });
            }

            @Override
            public void lineEnded(long epoch) {
                main.post(() -> {
                    if (epoch == app.conversation.epoch()) app.conversation.lineEnded();
                });
            }
        }, () -> main.post(this::started), error -> main.post(() -> finished(error)));
        capture.setSensitivity(app.prefs.microphone());
        capture.setMuted(muted);
        capture.start();
    }

    private void started() {
        if (stopping) return;
        recording = true;
        since = System.currentTimeMillis();
        app.changed();
    }

    /** Ends the recording. Clips that are already recorded are still translated. */
    void stop() {
        // At once: swiping the app away may end the process before the recording has finished.
        app.prefs.put("listening", false);
        if (starting) {
            starting = false;
            background = false;
        }
        if (capture != null && !stopping) {
            stopping = true;
            recording = false;
            capture.stop();
        }
        app.changed();
    }

    private void finished(String error) {
        capture = null;
        recording = false;
        stopping = false;
        background = false;
        app.prefs.put("listening", false);
        if (app.conversation.unfinishedClips() == 0) app.conversation.closeLine();
        if (service != null) {
            service.finish();
            service = null;
        }
        if (error != null) app.conversation.notice(error);
        app.conversation.changed();
    }

    /** The service is gone without our doing, for example because Android stopped it. */
    void serviceLost() {
        service = null;
        stop();
    }

    void mute(boolean muted) {
        this.muted = muted;
        if (capture != null) capture.setMuted(muted);
    }

    void setSensitivity(int sensitivity) {
        app.prefs.put("micMode", sensitivity);
        if (capture != null) capture.setSensitivity(sensitivity);
    }

    /** Throws away the phrase being recorded. */
    void reset(long epoch) {
        if (capture != null) capture.reset(epoch);
    }
}
