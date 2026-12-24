package app.liveinterpreter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.dargeron.pinyin.Pinyin;
import org.dargeron.pinyin.Token;

/** One spoken line and its translation. Belongs to the main thread. */
final class Line {
    /** Where the line is on its way to a translation. */
    enum State {
        /** Part of the phrase is still to come. */
        OPEN,
        /** Waiting for the language pack or for an engine. */
        TRANSLATING,
        /** Nothing more is expected. Without a translation, {@link #note} may say why. */
        DONE
    }

    /** The database row, or -1 until it is first stored. */
    long position = -1;
    /** What the database holds, to write only what changed. */
    TranscriptStore.Row stored;

    String text;
    String source;
    String translated = "";
    String note = "";
    final String hint;
    /** Up to four earlier lines, sent along as context. */
    final ArrayList<String> previous;
    State state = State.DONE;
    /** A message in the conversation, such as "The connection timed out". */
    final boolean notice;
    /** Part of the sample conversation. */
    boolean example;
    boolean google;
    boolean gemma;
    boolean luna;

    private String chineseRead;
    private List<Token> reading;

    Line(String text, String source, String hint, Collection<String> context) {
        this(text, source, hint, context, false);
    }

    private Line(String text, String source, String hint, Collection<String> context, boolean notice) {
        this.text = text;
        this.source = source;
        this.hint = hint;
        this.notice = notice;
        previous = new ArrayList<>(context);
    }

    static Line notice(String message) {
        Line line = new Line("", "", "", List.of(), true);
        line.note = message;
        return line;
    }

    boolean spokenInChinese() {
        return Language.CHINESE.equals(source);
    }

    boolean translated() {
        return !translated.isEmpty();
    }

    String chinese() {
        return spokenInChinese() ? text : translated;
    }

    String english() {
        return spokenInChinese() ? translated : text;
    }

    /** The pinyin of the Chinese side. Worked out once per text; it takes microseconds. */
    List<Token> reading(Pinyin pinyin) {
        String chinese = chinese();
        if (pinyin == null || chinese.isEmpty()) return List.of();
        if (!chinese.equals(chineseRead)) {
            reading = pinyin.annotate(chinese);
            chineseRead = chinese;
        }
        return reading;
    }

    TranscriptStore.Row row() {
        return new TranscriptStore.Row(text, translated, source, google ? TranscriptStore.GOOGLE
                : gemma ? TranscriptStore.GEMMA : luna ? TranscriptStore.LUNA : TranscriptStore.NO_ENGINE);
    }

    static Line restored(TranscriptStore.Row row, long position) {
        Line line = new Line(row.text, row.source, row.source, List.of());
        line.position = position;
        line.stored = row;
        line.translated = row.translated;
        line.google = row.engine == TranscriptStore.GOOGLE;
        line.gemma = row.engine == TranscriptStore.GEMMA;
        line.luna = row.engine == TranscriptStore.LUNA;
        return line;
    }
}
