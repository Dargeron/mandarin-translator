package app.liveinterpreter;

import java.io.IOException;
import java.io.Writer;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import org.dargeron.pinyin.Pinyin;

/** Writes conversations as .txt or .md, and reads both back, including the files of v1.3 to v1.5. */
final class TranscriptFile {
    private static final String TITLE = "Live Interpreter · ";
    private static final String TIME = "MMM d, yyyy · HH:mm";
    private static final String PINYIN = "Pinyin · ";
    private static final String GOOGLE = "Device translations powered by Google Translate";

    static final class Imported {
        final long started;
        final List<TranscriptStore.Row> rows;

        Imported(long started, List<TranscriptStore.Row> rows) {
            this.started = started;
            this.rows = rows;
        }
    }

    private TranscriptFile() {}

    /** Adds a line of pinyin under every Chinese one unless pinyin is null. */
    static void write(Writer out, TranscriptStore.Item item, List<TranscriptStore.Row> rows, boolean markdown,
            Pinyin pinyin) throws IOException {
        out.write((markdown ? "# " : "") + TITLE + new SimpleDateFormat(TIME, Locale.ENGLISH).format(new Date(item.time)) + "\n\n");
        boolean google = false;
        for (TranscriptStore.Row row : rows) {
            boolean chinese = Language.CHINESE.equals(row.source);
            String label = chinese ? "中文" : Language.ENGLISH.equals(row.source) ? "English" : "Original";
            out.write((markdown ? "**" + label + "**  \n" : label + " · ") + escape(row.text, markdown));
            if (chinese) writePinyin(out, row.text, markdown, pinyin);
            if (!row.translated.isEmpty()) {
                out.write((markdown ? "  \n" : "\n") + escape(row.translated, markdown));
                if (!chinese) writePinyin(out, row.translated, markdown, pinyin);
                google |= row.engine == TranscriptStore.GOOGLE;
            }
            out.write("\n\n");
        }
        if (google) out.write(GOOGLE + "\n");
    }

    private static void writePinyin(Writer out, String chinese, boolean markdown, Pinyin pinyin) throws IOException {
        if (pinyin == null || !pinyin.hasChinese(chinese)) return;
        String line = pinyin.line(chinese);
        out.write(markdown ? "  \n*" + escape(line, true) + "*" : "\n" + PINYIN + line);
    }

    static String escape(String text, boolean markdown) {
        if (!markdown) return text;
        StringBuilder escaped = new StringBuilder();
        for (char c : text.toCharArray()) {
            if ("\\`*_{}[]<>()#+-.!|~&".indexOf(c) >= 0) escaped.append('\\');
            escaped.append(c);
        }
        return escaped.toString();
    }

    private static String unescape(String text) {
        StringBuilder plain = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\\' && i + 1 < text.length()) i++;
            plain.append(text.charAt(i));
        }
        return plain.toString();
    }

    /** Throws an IOException with a message for the user when the text isn't one of our exports. */
    static Imported read(String file) throws IOException {
        String text = file.replace("\r\n", "\n").replace("\uFEFF", "");
        boolean markdown = text.startsWith("# ");
        if (markdown) text = text.substring(2);
        int firstLine = text.indexOf('\n');
        if (!text.startsWith(TITLE) || firstLine < 0) throw new IOException("Not a Live Interpreter transcript.");
        long started;
        try {
            started = new SimpleDateFormat(TIME, Locale.ENGLISH).parse(text.substring(TITLE.length(), firstLine)).getTime();
        } catch (ParseException e) {
            throw new IOException("The date in this transcript can’t be read.");
        }
        int engine = text.trim().endsWith(GOOGLE) ? TranscriptStore.GOOGLE : TranscriptStore.NO_ENGINE;
        ArrayList<TranscriptStore.Row> rows = new ArrayList<>();
        for (String block : text.substring(firstLine).split("\n\n+")) {
            TranscriptStore.Row row = block.trim().isEmpty() || block.trim().equals(GOOGLE) ? null
                    : markdown ? markdownRow(block.trim(), engine) : textRow(block.trim(), engine);
            if (row != null) rows.add(row);
        }
        if (rows.isEmpty()) throw new IOException("This transcript has no lines.");
        return new Imported(started, rows);
    }

    private static TranscriptStore.Row textRow(String block, int engine) {
        String[] lines = block.split("\n");
        for (String label : new String[] {"中文", "English", "Original"}) {
            if (!lines[0].startsWith(label + " · ")) continue;
            StringBuilder translated = new StringBuilder();
            for (int i = 1; i < lines.length; i++) {
                if (!lines[i].startsWith(PINYIN)) append(translated, lines[i]);
            }
            return row(label, lines[0].substring(label.length() + 3), translated.toString(), engine);
        }
        return null;
    }

    private static TranscriptStore.Row markdownRow(String block, int engine) {
        String[] lines = block.split(" *\n");
        if (lines.length < 2 || !lines[0].startsWith("**") || !lines[0].endsWith("**")) return null;
        StringBuilder translated = new StringBuilder();
        for (int i = 2; i < lines.length; i++) {
            // Escaping leaves no other line that begins with a bare asterisk.
            if (!lines[i].startsWith("*")) append(translated, unescape(lines[i]));
        }
        return row(lines[0].substring(2, lines[0].length() - 2), unescape(lines[1]), translated.toString(), engine);
    }

    private static void append(StringBuilder text, String line) {
        if (text.length() > 0) text.append(' ');
        text.append(line);
    }

    private static TranscriptStore.Row row(String label, String original, String translated, int engine) {
        String source = label.equals("中文") ? Language.CHINESE : label.equals("English") ? Language.ENGLISH : "";
        return new TranscriptStore.Row(original.trim(), translated.trim(), source,
                translated.trim().isEmpty() ? TranscriptStore.NO_ENGINE : engine);
    }
}
