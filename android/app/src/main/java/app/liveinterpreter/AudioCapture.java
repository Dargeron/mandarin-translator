package app.liveinterpreter;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Process;
import java.util.function.Consumer;

/** Reads the microphone on its own thread and feeds a {@link SpeechGate}. */
final class AudioCapture {
    interface Listener {
        void clip(byte[] wav, boolean more, long epoch);

        void lineEnded(long epoch);
    }

    private final int pace;
    private final Listener onPhrase;
    private final Runnable onStarted;
    private final Consumer<String> onFinished;
    private volatile long epoch;
    private volatile boolean running = true;
    private volatile boolean muted;
    private volatile int sensitivity = SpeechGate.AUTO;
    private volatile float level;
    private volatile boolean hearing;

    /** Callbacks run on the microphone thread. onFinished receives an error message or null. */
    AudioCapture(int pace, long epoch, Listener onPhrase, Runnable onStarted, Consumer<String> onFinished) {
        this.pace = pace;
        this.epoch = epoch;
        this.onPhrase = onPhrase;
        this.onStarted = onStarted;
        this.onFinished = onFinished;
    }

    void start() {
        new Thread(this::record, "microphone").start();
    }

    void stop() {
        running = false;
    }

    void setMuted(boolean muted) {
        this.muted = muted;
    }

    void setSensitivity(int sensitivity) {
        this.sensitivity = sensitivity;
    }

    /** Loudness of the last moment, from 0 (silent room) to 1 (close voice). */
    float level() {
        return level;
    }

    /** The current sound is being recorded as speech. */
    boolean hearing() {
        return hearing;
    }

    /** Drops the phrase being recorded. Later clips carry the new epoch. */
    void reset(long epoch) {
        this.epoch = epoch;
    }

    private SpeechGate makeGate(long gateEpoch) {
        return new SpeechGate(pace, new SpeechGate.Listener() {
            @Override
            public void clip(byte[] wav, boolean more) {
                onPhrase.clip(wav, more, gateEpoch);
            }

            @Override
            public void lineEnded() {
                onPhrase.lineEnded(gateEpoch);
            }
        });
    }

    @SuppressLint("MissingPermission") // The activity asks first, and a SecurityException is caught below.
    private void record() {
        long gateEpoch = epoch;
        SpeechGate gate = makeGate(gateEpoch);
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        } catch (SecurityException ignored) {
            // Recording still works at normal priority.
        }
        AudioRecord recorder = null;
        String error = null;
        try {
            int minimum = AudioRecord.getMinBufferSize(SpeechGate.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) throw new IllegalStateException("Microphone sample rate unavailable");
            recorder = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, SpeechGate.SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum * 2, 7_680));
            if (recorder.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("Microphone unavailable");
            }
            if (!running) return;
            recorder.startRecording();
            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("Microphone didn’t start");
            }
            onStarted.run();

            short[] frame = new short[SpeechGate.FRAME_SAMPLES];
            int filled = 0;
            boolean wasMuted = false;
            while (running) {
                int count = recorder.read(frame, filled, frame.length - filled, AudioRecord.READ_BLOCKING);
                if (!running) break;
                if (gateEpoch != epoch) {
                    gateEpoch = epoch;
                    gate = makeGate(gateEpoch);
                    filled = 0;
                    continue;
                }
                if (count < 0) {
                    if (running) error = "Microphone disconnected. Tap Listen to try again.";
                    break;
                }
                filled += count;
                if (filled < frame.length) continue;
                filled = 0;
                boolean mute = muted;
                if (mute && !wasMuted) gate.finish();
                if (!mute) {
                    gate.setMode(sensitivity);
                    gate.accept(frame);
                    level = Math.max(gate.level(), level * 0.8f);
                }
                hearing = !mute && gate.open();
                wasMuted = mute;
            }
        } catch (RuntimeException e) {
            if (running) error = "Couldn’t open the microphone. Check permission and microphone access.";
        } finally {
            close(recorder);
            level = 0;
            hearing = false;
            if (gateEpoch == epoch) gate.finish();
            onFinished.accept(error);
        }
    }

    private static void close(AudioRecord recorder) {
        if (recorder == null) return;
        try {
            if (recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) recorder.stop();
        } catch (IllegalStateException ignored) {
            // Release it anyway.
        } finally {
            recorder.release();
        }
    }
}
