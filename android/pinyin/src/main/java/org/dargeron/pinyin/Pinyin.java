package org.dargeron.pinyin;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/**
 * Turns Chinese text into pinyin on the device.
 *
 * <p>Text is cut into the most probable sequence of dictionary words, which settles most characters
 * with several readings (银行 yínháng, 行走 xíngzǒu). {@link Reader} then settles the ones that stand
 * alone, from the words around them. Loading takes a moment, so call {@link #load} off the main
 * thread; annotating a line takes microseconds. Instances are immutable and thread-safe.
 *
 * <p>Conventions, as in most learners' materials:
 * <ul>
 *   <li>不 and 一 are written as spoken: bú shì, yí ge, yìqǐ. Numbers, dates and ordinals keep yī.
 *   <li>Third-tone sandhi is not written: nǐ hǎo.
 *   <li>Neutral tones carry no mark: péngyou, hǎo bu hǎo, qùguo.
 *   <li>Place names, languages and surnames before a title are capitalised. Other personal names
 *       are not recognised and stay in lower case.
 * </ul>
 */
public final class Pinyin {
    private final Lexicon lexicon;

    private Pinyin(Lexicon lexicon) {
        this.lexicon = lexicon;
    }

    /** Loads the bundled dictionary. */
    public static Pinyin load() throws IOException {
        try (InputStream in = Pinyin.class.getResourceAsStream("pinyin.bin")) {
            if (in == null) throw new IOException("pinyin.bin is missing.");
            return new Pinyin(new Lexicon(in));
        }
    }

    /** The Chinese words of the text, in order. Everything else is left out. */
    public List<Token> annotate(CharSequence text) {
        return new Reader(lexicon, text).tokens();
    }

    String[] syllables(CharSequence text) {
        return new Reader(lexicon, text).syllables();
    }

    /** True when the text has a character that {@link #annotate} can read. */
    public boolean hasChinese(CharSequence text) {
        for (int i = 0; i < text.length(); i++) {
            if (lexicon.known(text.charAt(i))) return true;
        }
        return false;
    }

    /** The whole text as running pinyin, with punctuation, Latin words and digits kept. */
    public String line(CharSequence text) {
        List<Token> tokens = annotate(text);
        StringBuilder out = new StringBuilder(text.length() * 5);
        int at = 0;
        for (Token token : tokens) {
            appendOther(out, text, at, token.start);
            if (out.length() > 0 && !token.attached && needsSpace(out.charAt(out.length() - 1))) out.append(' ');
            out.append(token.pinyin);
            at = token.end;
        }
        appendOther(out, text, at, text.length());
        return out.toString().trim();
    }

    private static boolean needsSpace(char before) {
        return " (“‘[《\n".indexOf(before) < 0;
    }

    private static void appendOther(StringBuilder out, CharSequence text, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            int mark = "，。？！：；、（）【】～　".indexOf(c);
            if (mark >= 0) c = ",.?!:;,()[]~ ".charAt(mark);
            boolean opens = "(“‘[《".indexOf(c) >= 0;
            boolean word = Character.isLetterOrDigit(c);
            boolean startsWord = word && (i == from || !Character.isLetterOrDigit(text.charAt(i - 1)));
            char before = out.length() == 0 ? ' ' : out.charAt(out.length() - 1);
            boolean joined = i > from && ".:/-'’@".indexOf(before) >= 0;
            if ((opens || startsWord && !joined) && needsSpace(before)) out.append(' ');
            if (c == ' ' && before == ' ') continue;
            out.append(c);
        }
    }
}
