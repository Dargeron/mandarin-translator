package app.liveinterpreter;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;

/**
 * Cuts a stream of 20 ms frames into clips to upload, and groups the clips into lines.
 *
 * <p>A clip opens on speech. At the slower paces it goes out at the first short pause, while the
 * longer pause that ends the line is still being waited for, so the words are usually back by the
 * time the line is over. Long clips are split at the best pause to fit the Worker's nine-second
 * limit.
 */
final class SpeechGate {
    static final int SAMPLE_RATE = 16_000;
    static final int FRAME_SAMPLES = 320;
    private static final int FRAME_BYTES = FRAME_SAMPLES * 2;

    interface Listener {
        /** A WAV clip. {@code more} means that the line goes on; {@link #lineEnded} may follow. */
        void clip(byte[] wav, boolean more);

        /** The pause after the last clip turned out to be the end of the line. */
        void lineEnded();
    }

    // Pace: how long a pause ends a line.
    static final int QUICK = 0;
    static final int CONVERSATION = 1;
    static final int LONG = 2;
    private static final int[] LINE_PAUSES = {26, 55, 80};
    /** The shorter pause that sends a clip on its way. Equal to the above when there is none. */
    private static final int[] CLIP_PAUSES = {26, 30, 36};
    /**
     * Clips under 2.5 seconds wait for the end of the line, because Whisper needs some context. In a
     * simulated half hour of talk this cost 9% more requests than waiting always, for 2% less audio,
     * and the words were on their way 0.3 seconds sooner on average.
     */
    private static final int MIN_EARLY_FRAMES = 125;

    // Microphone sensitivity.
    static final int AUTO = 0;
    static final int NEAR = 1;
    static final int FAR = 2;

    private static final int ATTACK_FRAMES = 3;
    private static final int WEAK_ATTACK_FRAMES = 4;
    private static final int LEADING_FRAMES = 12;
    private static final int KEPT_TRAILING_FRAMES = 8;
    private static final int MIN_VOICED_FRAMES = 5;
    /** A fan or an engine that stays this even for two seconds is not a voice. */
    private static final int STEADY_FRAMES = 100;
    private static final double STEADY_RATIO = 1.6;

    private final Listener listener;
    private final int linePause;
    private final int clipPause;
    private final boolean coalesce;
    private final int limit;
    private final ArrayDeque<byte[]> leading = new ArrayDeque<>();

    private int mode = AUTO;
    private double noiseFloor = 90;
    private double frameRms;
    private int idleFrames;
    private int attack;
    private int weakAttack;

    private ByteArrayOutputStream phrase;
    private boolean openedSoft;
    private int voiced;
    private int quiet;
    private double loudest;
    private double quietest;
    /** Frames that loudest and quietest are about. */
    private int judged;
    /** The last clip was sent early, so the line is still open. Counts the pause in frames. */
    private boolean lineOpen;
    private int linePauseSoFar;

    // Where to split a phrase that reaches the limit.
    private int pauseCut;
    private int bestPause;
    private int valley;
    private double quietestWindow = Double.MAX_VALUE;
    private double lastRms;
    private double priorRms;

    SpeechGate(int pace, Listener listener) {
        this.listener = listener;
        linePause = LINE_PAUSES[pace];
        clipPause = CLIP_PAUSES[pace];
        coalesce = pace != QUICK;
        limit = coalesce ? 445 : 400;
    }

    /** Speech is being recorded at this moment. */
    boolean open() {
        return phrase != null && quiet < 15;
    }

    /** The last frame's loudness on a scale of 0 to 1, from -58 dB to -16 dB. */
    float level() {
        double decibels = 20 * Math.log10(Math.max(1, frameRms) / 32_768);
        return (float) Math.min(1, Math.max(0, (decibels + 58) / 42));
    }

    void setMode(int mode) {
        if (this.mode == mode) return;
        this.mode = mode;
        if (mode == FAR) noiseFloor = Math.min(35, noiseFloor);
        weakAttack = 0;
        idleFrames = 0;
    }

    /** Looks for a pitch between about 82 and 444 Hz, which separates quiet voices from noise. */
    private static boolean periodic(short[] frame, double mean) {
        int crossings = 0;
        for (int i = 1; i < frame.length; i++) {
            if ((frame[i - 1] > mean) != (frame[i] > mean)) crossings++;
        }
        if (crossings < 3 || crossings > 128) return false;
        for (int lag = 36; lag <= 196; lag += 3) {
            double product = 0;
            double energy = 0;
            double shifted = 0;
            for (int i = lag; i < frame.length; i += 2) {
                double a = frame[i] - mean;
                double b = frame[i - lag] - mean;
                energy += a * a;
                shifted += b * b;
                product += a * b;
            }
            if (product > 0 && product * product > energy * 0.25 * shifted) return true;
        }
        return false;
    }

    void accept(short[] frame) {
        double squares = 0;
        int sum = 0;
        for (short sample : frame) {
            squares += (double) sample * sample;
            sum += sample;
        }
        double mean = (double) sum / frame.length;
        double rms = Math.sqrt(Math.max(0, squares / frame.length - mean * mean));
        frameRms = rms;

        boolean waiting = phrase == null;
        // Within a line, a voice may come back softly.
        boolean idle = waiting && !lineOpen;
        if (idle && idleFrames < 125) idleFrames++;
        double boost = mode == NEAR ? 0 : mode == FAR ? 1
                : Math.min(1, Math.max(0, (idleFrames - 20) / 65.0));
        boolean strong = rms >= Math.max(260, noiseFloor * (idle ? 2.7 : 1.8));
        boolean weak = false;
        if (boost > 0 && !strong) {
            double threshold = Math.max(260 - 205 * boost, noiseFloor * (2.7 - 0.95 * boost));
            if (!idle) threshold *= 0.78;
            weak = rms >= threshold && periodic(frame, mean);
        }
        boolean speech = strong || weak;

        byte[] pcm = new byte[FRAME_BYTES];
        for (int i = 0; i < frame.length; i++) {
            pcm[i * 2] = (byte) frame[i];
            pcm[i * 2 + 1] = (byte) (frame[i] >> 8);
        }
        if (waiting) {
            waitForSpeech(pcm, rms, strong, weak);
        } else {
            extendPhrase(pcm, rms, strong, speech);
        }
    }

    private void waitForSpeech(byte[] pcm, double rms, boolean strong, boolean weak) {
        if (leading.size() == LEADING_FRAMES) leading.removeFirst();
        leading.addLast(pcm);
        attack = strong ? attack + 1 : 0;
        weakAttack = strong || weak
                ? Math.min(WEAK_ATTACK_FRAMES, weakAttack + 1)
                : Math.max(0, weakAttack - 2);
        if (!strong && !weak) noiseFloor += (Math.max(20, rms) - noiseFloor) * 0.055;
        if (attack < ATTACK_FRAMES && !(weak && weakAttack >= WEAK_ATTACK_FRAMES)) {
            if (lineOpen && ++linePauseSoFar >= linePause) endLine();
            return;
        }

        openedSoft = attack < ATTACK_FRAMES;
        loudest = rms;
        quietest = rms;
        phrase = new ByteArrayOutputStream(64_000);
        for (byte[] frame : leading) phrase.write(frame, 0, frame.length);
        leading.clear();
        voiced = openedSoft ? weakAttack : attack;
        quiet = 0;
        judged = 0;
        linePauseSoFar = 0;
    }

    private void extendPhrase(byte[] pcm, double rms, boolean strong, boolean speech) {
        phrase.write(pcm, 0, FRAME_BYTES);
        if (speech) {
            if (strong) openedSoft = false;
            quietest = Math.min(quietest, rms);
            loudest = Math.max(loudest, rms);
            voiced++;
            judged++;
            quiet = 0;
        } else {
            quiet++;
        }

        int frames = phrase.size() / FRAME_BYTES;
        if (!coalesce) {
            if (frames >= 300 && frames <= 360 && quiet >= 5) pauseCut = frames - quiet / 2;
        } else if (frames >= 270 && frames <= limit - 40) {
            if (quiet >= 5 && quiet >= bestPause) {
                bestPause = quiet;
                pauseCut = frames - quiet / 2;
            }
            double window = lastRms + rms + priorRms;
            if (frames >= limit - 110 && window <= quietestWindow) {
                quietestWindow = window;
                valley = frames - 1;
            }
        }
        priorRms = lastRms;
        lastRms = rms;

        if (openedSoft && frames >= 40 && loudest < 1.12 * quietest) {
            // A steady hum, not a voice.
            noiseFloor = Math.max(noiseFloor, quietest);
            resetPhrase();
            return;
        }
        if (!openedSoft && judged >= STEADY_FRAMES && quiet == 0 && loudest < STEADY_RATIO * quietest) {
            // Without this, an air conditioner would be recorded and uploaded without end.
            noiseFloor = Math.max(noiseFloor, quietest);
            resetPhrase();
            return;
        }
        if (quiet >= linePause) {
            finish();
            return;
        }
        if (quiet == clipPause && clipPause < linePause && frames - quiet >= MIN_EARLY_FRAMES
                && voiced >= MIN_VOICED_FRAMES * 4 && !openedSoft) {
            sendEarly();
            return;
        }
        if (frames < limit) return;
        // Already in a pause: wait for it to end the phrase, as long as the trimmed clip still fits.
        if (coalesce && quiet >= KEPT_TRAILING_FRAMES && frames - quiet + KEPT_TRAILING_FRAMES <= limit) return;
        split();
    }

    private void split() {
        byte[] pcm = phrase.toByteArray();
        int cut = (pauseCut > 0 ? pauseCut : coalesce ? valley : 350) * FRAME_BYTES;
        listener.clip(asWav(pcm, cut, openedSoft), coalesce);
        lineOpen = coalesce;
        phrase.reset();
        phrase.write(pcm, cut, pcm.length - cut);
        forgetCuts();
        // Judge the rest by itself, so that trailing silence or noise isn't sent as speech.
        voiced = Math.max(0, (pcm.length - cut) / FRAME_BYTES - quiet);
        loudest = lastRms;
        quietest = lastRms;
        judged = 0;
    }

    private void sendEarly() {
        int paused = quiet;
        listener.clip(trimmed(), true);
        resetPhrase();
        lineOpen = true;
        linePauseSoFar = paused;
    }

    private byte[] trimmed() {
        byte[] pcm = phrase.toByteArray();
        return asWav(pcm, pcm.length - Math.max(0, quiet - KEPT_TRAILING_FRAMES) * FRAME_BYTES, openedSoft);
    }

    private void endLine() {
        lineOpen = false;
        linePauseSoFar = 0;
        idleFrames = 0;
        listener.lineEnded();
    }

    /** Ends the line. Emits the current clip if there is enough speech in it. */
    void finish() {
        if (phrase != null && voiced >= MIN_VOICED_FRAMES && (!openedSoft || loudest >= quietest * 1.12)) {
            listener.clip(trimmed(), false);
            lineOpen = false;
        }
        if (phrase != null && !openedSoft) idleFrames = 0;
        resetPhrase();
        if (lineOpen) endLine();
    }

    void resetPhrase() {
        forgetCuts();
        phrase = null;
        leading.clear();
        weakAttack = 0;
        attack = 0;
        voiced = 0;
        quiet = 0;
    }

    private void forgetCuts() {
        valley = 0;
        bestPause = 0;
        pauseCut = 0;
        quietestWindow = Double.MAX_VALUE;
    }

    private static int sample(byte[] pcm, int offset) {
        return (pcm[offset] & 0xff) | (pcm[offset + 1] << 8);
    }

    /** Wraps PCM in a WAV header. Quiet voices are amplified up to eight times. */
    private static byte[] asWav(byte[] pcm, int length, boolean amplify) {
        ByteBuffer wav = ByteBuffer.allocate(length + 44).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(length + 36);
        wav.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        wav.putShort((short) 1).putShort((short) 1);
        wav.putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2);
        wav.putShort((short) 2).putShort((short) 16);
        wav.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(length);
        int peak = 0;
        if (amplify) {
            for (int i = 0; i < length; i += 2) peak = Math.max(peak, Math.abs(sample(pcm, i)));
        }
        int gain = peak > 0 ? Math.min(8, 16_000 / peak) : 1;
        if (gain <= 1) {
            wav.put(pcm, 0, length);
        } else {
            for (int i = 0; i < length; i += 2) wav.putShort((short) (sample(pcm, i) * gain));
        }
        return wav.array();
    }
}
