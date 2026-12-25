package app.liveinterpreter;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Reads Mandarin aloud, with an installed voice or the paid cloud voice, one line after another.
 * The microphone is muted meanwhile, so that the app doesn't hear itself. Main thread only.
 */
final class Speaker {
    private static final int MAX_QUEUE = 12;
    private static final String FAILED = "The Mandarin audio couldn’t be played.";

    private final LiveApp app;
    private final Handler main;
    private final ExecutorService downloads = Executors.newSingleThreadExecutor();
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private DeviceSpeech device;
    private MediaPlayer player;
    /** Raised to ignore callbacks of anything that was started before. */
    private int run;
    private boolean busy;
    private boolean playing;
    private boolean allowed;
    /** After a missing voice, automatic reading pauses until the user has dealt with it. */
    private boolean voiceMissing;
    /** Asks the user to install a voice. Set by the activity in front. */
    Runnable onVoiceMissing;

    Speaker(LiveApp app, Handler main) {
        this.app = app;
        this.main = main;
        device = new DeviceSpeech(app, main);
    }

    boolean playing() {
        return playing;
    }

    /** Speech is only played while the app is in front. */
    void allow(boolean inFront) {
        if (allowed == inFront) return;
        allowed = inFront;
        if (!inFront) stop();
    }

    /** Reads a line because the user asked, instead of whatever is playing. */
    void play(String text) {
        stop();
        voiceMissing = false;
        queue(text);
    }

    void queue(String text) {
        if (!allowed || voiceMissing || queue.size() >= MAX_QUEUE) return;
        queue.addLast(text);
        playNext();
    }

    private void playNext() {
        if (busy || queue.isEmpty()) return;
        String text = queue.removeFirst();
        int current = ++run;
        busy = true;
        BackendClient client = app.backend;
        if (app.prefs.deviceVoice() || client == null || !client.supportsOpenAI) {
            device.speak(text, current, this::audible, error -> finished(current, error));
            return;
        }
        downloads.execute(() -> {
            try {
                byte[] mp3 = client.speak(text);
                File file = File.createTempFile("speech-", ".mp3", app.getCacheDir());
                try (FileOutputStream out = new FileOutputStream(file)) {
                    out.write(mp3);
                }
                main.post(() -> playFile(file, current));
            } catch (Exception e) {
                main.post(() -> finished(current, Errors.text(e)));
            }
        });
    }

    private void playFile(File file, int current) {
        try {
            if (current != run) return;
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
                if (current != run || prepared != player) return;
                audible();
                try {
                    prepared.start();
                } catch (IllegalStateException e) {
                    finished(current, FAILED);
                }
            });
            media.setOnCompletionListener(done -> finished(current, null));
            media.setOnErrorListener((failed, what, extra) -> {
                finished(current, FAILED);
                return true;
            });
            media.prepareAsync();
        } catch (Exception e) {
            finished(current, FAILED);
        } finally {
            // The player keeps its own descriptor.
            file.delete();
        }
    }

    private void audible() {
        playing = true;
        app.microphone.mute(true);
        app.changed();
    }

    private void finished(int current, String error) {
        if (current != run) return;
        run++;
        releasePlayer();
        if (DeviceSpeech.MISSING_VOICE.equals(error)) {
            voiceMissing = true;
            queue.clear();
            if (onVoiceMissing != null) onVoiceMissing.run();
        } else if (error != null) {
            queue.clear();
            app.toast(error);
        }
        int after = run;
        // Let the room go quiet before the microphone opens again.
        main.postDelayed(() -> {
            if (after != run) return;
            busy = false;
            silent();
            playNext();
        }, playing ? 240 : 0);
    }

    private void silent() {
        if (!playing) return;
        playing = false;
        app.microphone.mute(false);
        app.changed();
    }

    private void releasePlayer() {
        if (player != null) player.release();
        player = null;
    }

    void stop() {
        run++;
        busy = false;
        queue.clear();
        releasePlayer();
        device.stop();
        silent();
    }

    String enginePackage() {
        return device.enginePackage();
    }

    /** Looks for voices again, after the user has been to the voice settings. */
    void refreshVoices() {
        stop();
        device.close();
        device = new DeviceSpeech(app, main);
        voiceMissing = false;
    }
}
