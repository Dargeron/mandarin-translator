package org.dargeron.pinyin;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;

/**
 * The dictionary: words with a cost, a part of speech and a reading. Immutable once loaded, about
 * 4 MB of heap. {@code tools/pinyin/build_pinyin.py} describes and writes the file.
 */
final class Lexicon {
    // Parts of speech.
    static final int OTHER = 0;
    static final int NOUN = 1;
    static final int VERB = 2;
    static final int ADJECTIVE = 3;
    static final int ADVERB = 4;
    static final int PRONOUN = 5;
    static final int NUMBER = 6;
    static final int MEASURE = 7;
    static final int PREPOSITION = 8;
    static final int PARTICLE = 9;
    static final int CONJUNCTION = 10;
    static final int TIME = 11;
    static final int IDIOM = 12;

    static final short NONE = -1;
    private static final int TABLE_BITS = 18;

    final String[] syllables;
    final byte[] tones;
    private final HashMap<String, Short> syllableIds = new HashMap<>();
    /** By character; NONE when it isn't a Chinese character we know. */
    private final short[] defaults = new short[0x10000];
    private final char[] simplified = new char[0x10000];
    private final short[] settled = new short[0x10000];

    private final char[] letters;
    private final int[] starts;
    private final byte[] costs;
    private final byte[] kinds;
    private final int[] table = new int[1 << TABLE_BITS];
    /** Longest word that begins with a character. */
    private final byte[] longest = new byte[0x10000];
    private final int[] irregular;
    private final int[] irregularStarts;
    private final short[] irregularReadings;

    Lexicon(InputStream in) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(readAll(in));
        if (data.getInt() != 0x50593032) throw new IOException("Not a pinyin dictionary.");

        int count = data.getShort();
        syllables = new String[count];
        tones = new byte[count];
        for (int i = 0; i < count; i++) {
            tones[i] = data.get();
            byte[] text = new byte[data.get()];
            data.get(text);
            syllables[i] = new String(text, StandardCharsets.UTF_8);
            syllableIds.put(syllables[i], (short) i);
        }

        Arrays.fill(defaults, NONE);
        Arrays.fill(settled, NONE);
        for (int c = 0; c < simplified.length; c++) simplified[c] = (char) c;
        char[] characters = chars(data, data.getChar());
        short[] readings = shorts(data, characters.length);
        for (int i = 0; i < characters.length; i++) defaults[characters[i]] = readings[i];
        char[] traditional = chars(data, data.getChar());
        char[] forms = chars(data, traditional.length);
        short[] certain = shorts(data, traditional.length);
        for (int i = 0; i < traditional.length; i++) {
            simplified[traditional[i]] = forms[i];
            settled[traditional[i]] = certain[i];
        }

        int words = data.getInt();
        byte[] shared = bytes(data, words);
        byte[] added = bytes(data, words);
        int suffixLetters = data.getInt();
        byte[] high = bytes(data, suffixLetters);
        byte[] low = bytes(data, suffixLetters);
        costs = bytes(data, words);
        kinds = bytes(data, words);
        starts = new int[words + 1];
        for (int i = 0; i < words; i++) starts[i + 1] = starts[i] + shared[i] + added[i];
        letters = new char[starts[words]];
        for (int i = 0, next = 0; i < words; i++) {
            int at = starts[i];
            for (int k = 0; k < shared[i]; k++) letters[at + k] = letters[starts[i - 1] + k];
            at += shared[i];
            for (int k = 0; k < added[i]; k++, next++) {
                letters[at + k] = (char) ((high[next] & 0xff) << 8 | low[next] & 0xff);
            }
            add(i);
        }

        int exceptions = data.getInt();
        irregular = new int[exceptions];
        irregularStarts = new int[exceptions];
        for (int i = 0, word = 0, at = 0; i < exceptions; i++) {
            word += data.getChar();
            irregular[i] = word;
            irregularStarts[i] = at;
            at += length(word);
        }
        irregularReadings = shorts(data, data.remaining() / 2);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 21);
        byte[] chunk = new byte[1 << 16];
        for (int n; (n = in.read(chunk)) != -1; ) out.write(chunk, 0, n);
        return out.toByteArray();
    }

    private static byte[] bytes(ByteBuffer data, int count) {
        byte[] values = new byte[count];
        data.get(values);
        return values;
    }

    private static short[] shorts(ByteBuffer data, int count) {
        short[] values = new short[count];
        data.asShortBuffer().get(values);
        data.position(data.position() + count * 2);
        return values;
    }

    private static char[] chars(ByteBuffer data, int count) {
        char[] values = new char[count];
        data.asCharBuffer().get(values);
        data.position(data.position() + count * 2);
        return values;
    }

    private static int slot(int hash) {
        return (hash * 0x9e3779b9) >>> (32 - TABLE_BITS);
    }

    private void add(int word) {
        int hash = 0;
        for (int i = starts[word]; i < starts[word + 1]; i++) hash = hash * 31 + letters[i];
        int slot = slot(hash);
        while (table[slot] != 0) slot = (slot + 1) & (table.length - 1);
        table[slot] = word + 1;
        char first = letters[starts[word]];
        longest[first] = (byte) Math.max(longest[first], length(word));
    }

    /** The word's index, or -1. The hash is the polynomial over the characters with base 31. */
    int find(char[] text, int from, int length, int hash) {
        for (int slot = slot(hash); table[slot] != 0; slot = (slot + 1) & (table.length - 1)) {
            int word = table[slot] - 1;
            if (length(word) != length) continue;
            int at = starts[word];
            int i = 0;
            while (i < length && letters[at + i] == text[from + i]) i++;
            if (i == length) return word;
        }
        return -1;
    }

    private int length(int word) {
        return starts[word + 1] - starts[word];
    }

    int longest(char first) {
        return longest[first];
    }

    int cost(int word) {
        return costs[word] & 0xff;
    }

    int kind(int word) {
        return kinds[word] & 0x7f;
    }

    boolean capitalised(int word) {
        return kinds[word] < 0;
    }

    boolean known(char c) {
        return defaults[c] != NONE;
    }

    char simplify(char c) {
        return simplified[c];
    }

    /** The reading of a character on its own. A traditional form can settle it: 隻 is always zhī. */
    short reading(char original, char simple) {
        return settled[original] != NONE ? settled[original] : defaults[simple];
    }

    boolean settled(char original) {
        return settled[original] != NONE;
    }

    /** Writes one syllable id per character. */
    void readings(int word, char[] text, int from, short[] out) {
        int length = length(word);
        int exception = Arrays.binarySearch(irregular, word);
        if (exception >= 0) {
            System.arraycopy(irregularReadings, irregularStarts[exception], out, from, length);
        } else {
            for (int i = 0; i < length; i++) out[from + i] = defaults[text[from + i]];
        }
    }

    short syllable(String marked) {
        Short id = syllableIds.get(marked);
        if (id == null) throw new IllegalArgumentException(marked);
        return id;
    }
}
