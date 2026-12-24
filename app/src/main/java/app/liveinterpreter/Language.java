package app.liveinterpreter;

import java.lang.Character.UnicodeScript;

/** Script-based checks that decide which way a transcript should be translated. */
final class Language {
    static final String CHINESE = "zh";
    static final String ENGLISH = "en";

    private Language() {}

    /**
     * Whisper sometimes hears Mandarin as Russian, Korean or Japanese. True when most letters of a
     * transcript belong to a script that neither language uses.
     */
    static boolean wrongScript(String text) {
        int foreign = 0;
        int expected = 0;
        for (int i = 0; i < text.length(); ) {
            int c = text.codePointAt(i);
            i += Character.charCount(c);
            if (!Character.isLetter(c)) continue;
            UnicodeScript script = UnicodeScript.of(c);
            if (script == UnicodeScript.HAN || script == UnicodeScript.LATIN) expected++;
            else if (script != UnicodeScript.COMMON && script != UnicodeScript.INHERITED) foreign++;
        }
        // Japanese mixes kana with Han characters, so a third of kana is enough.
        return foreign > 0 && (expected == 0 || foreign > expected * (kana(text) ? 0.5 : 2));
    }

    /**
     * The language to ask for again when Whisper took the speaker for someone else, or "". The
     * Worker reports the detected language since its December 2026 version.
     */
    static String retry(String transcript, String detected) {
        if (transcript.trim().isEmpty()) return "";
        if (wrongScript(transcript)) return CHINESE;
        // Written in Latin letters: a neighbour of Mandarin, or an accent in English.
        if (listed(detected, "vi th ms id tl my km lo jw su bo ja ko mn")) {
            return source(transcript, "").equals(CHINESE) ? "" : CHINESE;
        }
        return listed(detected, "cy nn no da sv nl af de fr es pt it la mi haw ga gd br is fy lb")
                && source(transcript, "").equals(ENGLISH) ? ENGLISH : "";
    }

    private static boolean listed(String code, String codes) {
        return !code.isEmpty() && (" " + codes + " ").contains(" " + code + " ");
    }

    private static boolean kana(String text) {
        return text.codePoints().anyMatch(c -> UnicodeScript.of(c) == UnicodeScript.HIRAGANA
                || UnicodeScript.of(c) == UnicodeScript.KATAKANA);
    }

    /**
     * Credits and sign-offs from the videos that Whisper was trained on. It writes them when a clip
     * has noise but no speech.
     */
    static boolean phantom(String text) {
        String line = text.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s\\p{Punct}。，！？、：]+", "");
        return line.contains("amaraorg") || line.contains("明镜与点点") || line.contains("明鏡與點點")
                || line.contains("字幕志愿者") || line.contains("字幕志願者") || line.startsWith("字幕by")
                || line.startsWith("请不吝点赞") || line.startsWith("請不吝點贊")
                || line.equals("谢谢观看") || line.equals("感谢观看") || line.equals("謝謝觀看") || line.equals("感謝觀看")
                || line.equals("thanksforwatching") || line.equals("thankyouforwatching")
                || line.equals("thankyouforwatchingthisvideo") || line.equals("pleasesubscribe");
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
