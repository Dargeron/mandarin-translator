package app.liveinterpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

/** Feeds synthetic voices and noises through the gate. One frame is 20 ms. */
public final class SpeechGateTest {
    private final Random random = new Random(5);
    private final List<String> events = new ArrayList<>();
    private final List<byte[]> clips = new ArrayList<>();
    private int frame;
    private double phase;

    private SpeechGate gate(int pace) {
        return new SpeechGate(pace, new SpeechGate.Listener() {
            @Override
            public void clip(byte[] wav, boolean more) {
                clips.add(wav);
                events.add(frame + (more ? " more" : " last"));
            }

            @Override
            public void lineEnded() {
                events.add(frame + " end");
            }
        });
    }

    /** Harmonics of a gliding pitch, loud and soft in the rhythm of syllables. */
    private void talk(SpeechGate gate, int frames, double loudness) {
        for (int i = 0; i < frames; i++, frame++) {
            short[] samples = new short[SpeechGate.FRAME_SAMPLES];
            double syllable = 0.35 + 0.65 * Math.abs(Math.sin(i * Math.PI / 11));
            for (int k = 0; k < samples.length; k++) {
                phase += 2 * Math.PI * (170 + 30 * Math.sin(i / 9.0)) / SpeechGate.SAMPLE_RATE;
                double wave = Math.sin(phase) + 0.6 * Math.sin(2 * phase) + 0.4 * Math.sin(3 * phase);
                samples[k] = (short) (wave * loudness * syllable + random.nextGaussian() * 15);
            }
            gate.accept(samples);
        }
    }

    private void noise(SpeechGate gate, int frames, double loudness) {
        for (int i = 0; i < frames; i++, frame++) {
            short[] samples = new short[SpeechGate.FRAME_SAMPLES];
            for (int k = 0; k < samples.length; k++) samples[k] = (short) (random.nextGaussian() * loudness);
            gate.accept(samples);
        }
    }

    private static double seconds(byte[] wav) {
        return (wav.length - 44) / 32_000.0;
    }

    @Test
    public void aPhraseIsSentBeforeItsLineIsOver() {
        SpeechGate gate = gate(SpeechGate.CONVERSATION);
        noise(gate, 50, 15);
        talk(gate, 150, 3_000);
        noise(gate, 80, 15);
        assertEquals(events.toString(), 2, events.size());
        // 0.6 s after the voice stopped, and the line ends at 1.1 s as it always did.
        assertTrue(events.toString(), events.get(0).matches("2(29|30|31) more"));
        assertTrue(events.toString(), events.get(1).matches("25[3-7] end"));
    }

    @Test
    public void aPauseWithinALineSplitsClipsButNotTheLine() {
        SpeechGate gate = gate(SpeechGate.CONVERSATION);
        noise(gate, 50, 15);
        talk(gate, 130, 3_000);
        noise(gate, 40, 15);
        talk(gate, 130, 3_000);
        noise(gate, 80, 15);
        assertEquals(events.toString(), 3, events.size());
        assertTrue(events.get(0).endsWith("more"));
        assertTrue(events.get(1).endsWith("more"));
        assertTrue("one line", events.get(2).endsWith("end"));
    }

    @Test
    public void shortRepliesWaitForTheWholePause() {
        SpeechGate gate = gate(SpeechGate.CONVERSATION);
        noise(gate, 50, 15);
        talk(gate, 30, 3_000);
        noise(gate, 80, 15);
        assertEquals(events.toString(), 1, events.size());
        assertTrue(events.get(0).endsWith("last"));
    }

    @Test
    public void quickPaceHasOnePause() {
        SpeechGate gate = gate(SpeechGate.QUICK);
        noise(gate, 50, 15);
        talk(gate, 150, 3_000);
        noise(gate, 40, 15);
        assertEquals(events.toString(), 1, events.size());
        assertTrue(events.get(0).matches("22[4-7] last"));
    }

    @Test
    public void longSpeechFitsTheWorkersLimit() {
        for (int pace : new int[] {SpeechGate.QUICK, SpeechGate.CONVERSATION, SpeechGate.LONG}) {
            clips.clear();
            SpeechGate gate = gate(pace);
            talk(gate, 2_000, 3_000);
            gate.finish();
            double total = 0;
            for (byte[] clip : clips) {
                assertTrue(clip.length <= BackendClient.MAX_WAV_BYTES);
                total += seconds(clip);
            }
            assertEquals(40, total, 0.5);
        }
    }

    @Test
    public void anAirConditionerIsNotAVoice() {
        SpeechGate gate = gate(SpeechGate.CONVERSATION);
        noise(gate, 50, 15);
        noise(gate, 3_000, 420);
        gate.finish();
        assertEquals("a minute of fan noise", List.of(), events);
        // And a voice in the same room is still heard.
        talk(gate, 150, 6_000);
        noise(gate, 80, 420);
        assertEquals(events.toString(), 2, events.size());
    }

    @Test
    public void stoppingEndsAnOpenLine() {
        SpeechGate gate = gate(SpeechGate.CONVERSATION);
        talk(gate, 150, 3_000);
        noise(gate, 35, 15);
        assertEquals(1, events.size());
        gate.finish();
        assertEquals(2, events.size());
        assertTrue(events.get(1).endsWith("end"));
        gate.finish();
        assertEquals(2, events.size());
    }

    @Test
    public void silenceStaysSilent() {
        SpeechGate gate = gate(SpeechGate.CONVERSATION);
        noise(gate, 1_000, 15);
        gate.finish();
        assertEquals(List.of(), events);
        assertTrue(gate.level() < 0.1);
    }
}
