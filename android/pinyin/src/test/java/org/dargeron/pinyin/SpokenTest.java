package org.dargeron.pinyin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;

/** Measures syllable accuracy on sentences with hand-written readings. */
public final class SpokenTest {
    private static Pinyin pinyin;

    @BeforeClass
    public static void load() throws IOException {
        pinyin = Pinyin.load();
    }

    /** Characters that a dictionary lists with more than one reading. */
    private static final String POLYPHONES =
            "行长重觉着了还得地都为只种教好乐发差空干假数量倒转背中相系和答应喂炸涨会处曾暖喝看给更便没当分角调弹传藏朝降兴正间少难似说提血应与载";

    @Test
    public void everydaySpeech() throws IOException {
        Score score = score("/spoken.tsv");
        assertTrue("everyday speech: " + score.percent(), score.percent() >= 99.0);
    }

    @Test
    public void unseenSpeech() throws IOException {
        Score score = score("/unseen.tsv");
        assertTrue("unseen speech: " + score.percent(), score.percent() >= 97.0);
    }

    @Test
    public void freshSpeech() throws IOException {
        Score score = score("/fresh.tsv");
        assertTrue("fresh speech: " + score.percent(), score.percent() >= 97.0);
    }

    /** Never used for tuning. This is the number to quote. */
    @Test
    public void heldOutSpeech() throws IOException {
        Score score = score("/heldout.tsv");
        assertTrue("held-out speech: " + score.percent(), score.percent() >= 96.0);
    }

    private static final class Score {
        int right;
        int total;

        double percent() {
            return 100.0 * right / total;
        }
    }

    private static Score score(String resource) throws IOException {
        Score all = new Score();
        Score hard = new Score();
        int sentences = 0;
        int perfect = 0;
        List<String> failures = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                SpokenTest.class.getResourceAsStream(resource), StandardCharsets.UTF_8))) {
            for (String line : in.lines().collect(Collectors.toList())) {
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\t");
                String[] expected = parts[1].trim().split(" +");
                String[] actual = pinyin.syllables(parts[0]);
                StringBuilder wrong = new StringBuilder();
                int k = 0;
                for (int i = 0; i < actual.length; i++) {
                    if (actual[i] == null) continue;
                    assertTrue("Reference is too short: " + line, k < expected.length);
                    String accepted = "/" + expected[k++] + "/";
                    boolean ok = accepted.contains("/" + actual[i] + "/");
                    all.total++;
                    if (ok) all.right++;
                    if (POLYPHONES.indexOf(parts[0].charAt(i)) >= 0) {
                        hard.total++;
                        if (ok) hard.right++;
                    }
                    if (!ok) wrong.append("  ").append(parts[0].charAt(i)).append(' ').append(actual[i])
                            .append(", expected ").append(expected[k - 1]);
                }
                assertEquals("Reference is too long: " + line, expected.length, k);
                sentences++;
                if (wrong.length() == 0) perfect++; else failures.add(parts[0] + wrong);
            }
        }
        System.out.printf("%s: %d of %d syllables right (%.2f%%), %d of %d on polyphones (%.2f%%), %d of %d sentences perfect%n",
                resource, all.right, all.total, all.percent(), hard.right, hard.total, hard.percent(), perfect, sentences);
        failures.forEach(failure -> System.out.println("  " + failure));
        return all;
    }
}
