package app.liveinterpreter;

import java.lang.Character.UnicodeScript;

/** Script-based checks that decide which way a transcript should be translated. */
final class Language {
    static final String CHINESE = "zh";
    static final String ENGLISH = "en";

    private Language() {}

    /** Whisper sometimes hears Mandarin as Russian. True when a transcript is mostly Cyrillic. */
    static boolean wrongScript(String text) {
        int cyrillic = 0;
        int expected = 0;
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (!Character.isLetter(c)) continue;
            UnicodeScript script = UnicodeScript.of(c);
            if (script == UnicodeScript.CYRILLIC) cyrillic++;
            if (script == UnicodeScript.HAN || script == UnicodeScript.LATIN) expected++;
        }
        return cyrillic > 0 && (expected == 0 || cyrillic > expected * 2);
    }

    /**
     * Compares Han characters with Latin words. Mixed sentences that are too close to call use the
     * transcriber's hint. Returns "" when the text has neither script.
     */
    static String source(String text, String hint) {
        int han = 0;
        int latinWords = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            UnicodeScript script = UnicodeScript.of(c);
            if (script == UnicodeScript.HAN) han++;
            boolean latin = script == UnicodeScript.LATIN;
            if (latin && !inWord) latinWords++;
            inWord = latin || (inWord && (c == '\'' || c == '’'));
        }
        if (han == 0 && latinWords == 0) return "";
        if (han == 0) return ENGLISH;
        if (latinWords == 0 || han >= latinWords * 3) return CHINESE;
        if (latinWords >= han * 2) return ENGLISH;
        if (CHINESE.equals(hint) || ENGLISH.equals(hint)) return hint;
        return han < latinWords ? ENGLISH : CHINESE;
    }
}
