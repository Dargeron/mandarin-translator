package app.liveinterpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.StringWriter;
import java.util.List;
import org.dargeron.pinyin.Pinyin;
import org.junit.Test;

public final class TranscriptFileTest {
    private static final List<TranscriptStore.Row> ROWS = List.of(
            new TranscriptStore.Row("你好！#1 (很好)", "Hello! #1 (very good)", "zh", TranscriptStore.GOOGLE),
            new TranscriptStore.Row("It's 3.5 - or 4? * maybe *", "3.5 还是 4？", "en", TranscriptStore.GOOGLE),
            new TranscriptStore.Row("没有翻译。", "", "zh", TranscriptStore.NO_ENGINE),
            new TranscriptStore.Row("42", "", "", TranscriptStore.NO_ENGINE));
    private static final long TIME = 1_798_000_020_000L;

    /** The files of v1.5.1, written by its own exporter with these rows. */
    private static String old(boolean markdown) {
        String title = new TranscriptStore.Item(3, TIME, 4, "").date() + " · " + new TranscriptStore.Item(3, TIME, 4, "").clock();
        return markdown
                ? "# Live Interpreter · " + title + "\n\n**中文**  \n你好！\\#1 \\(很好\\)  \nHello\\! \\#1 \\(very good\\)\n\n"
                + "**English**  \nIt's 3\\.5 \\- or 4? \\* maybe \\*  \n3\\.5 还是 4？\n\n**中文**  \n没有翻译。\n\n**Original**  \n42\n\n"
                + "Device translations powered by Google Translate\n"
                : "Live Interpreter · " + title + "\n\n中文 · 你好！#1 (很好)\nHello! #1 (very good)\n\n"
                + "English · It's 3.5 - or 4? * maybe *\n3.5 还是 4？\n\n中文 · 没有翻译。\n\nOriginal · 42\n\n"
                + "Device translations powered by Google Translate\n";
    }

    @Test
    public void readsTheFilesOfTheOldApp() throws IOException {
        for (boolean markdown : new boolean[] {false, true}) {
            TranscriptFile.Imported imported = TranscriptFile.read(old(markdown));
            assertEquals(ROWS, imported.rows);
            assertEquals(TIME / 60_000, imported.started / 60_000);
            assertEquals(ROWS, TranscriptFile.read(old(markdown).replace("\n", "\r\n")).rows);
        }
    }

    @Test
    public void writesTheSameFormatAsBefore() throws IOException {
        for (boolean markdown : new boolean[] {false, true}) {
            StringWriter out = new StringWriter();
            TranscriptFile.write(out, new TranscriptStore.Item(3, TIME, 4, ""), ROWS, markdown, null);
            assertEquals(old(markdown), out.toString());
        }
    }

    @Test
    public void pinyinIsAddedAndLeftOutWhenReadingBack() throws IOException {
        for (boolean markdown : new boolean[] {false, true}) {
            StringWriter out = new StringWriter();
            TranscriptFile.write(out, new TranscriptStore.Item(3, TIME, 4, ""), ROWS, markdown, Pinyin.load());
            assertTrue(out.toString(), out.toString().contains("méiyǒu fānyì") || out.toString().contains("méi yǒu fānyì"));
            assertTrue(out.toString(), out.toString().contains("háishi"));
            assertEquals(ROWS, TranscriptFile.read(out.toString()).rows);
        }
    }

    @Test
    public void otherFilesAreRefused() {
        assertThrows(IOException.class, () -> TranscriptFile.read("Shopping list\n\nmilk"));
        assertThrows(IOException.class, () -> TranscriptFile.read(""));
        assertThrows(IOException.class, () -> TranscriptFile.read("Live Interpreter · yesterday\n\n中文 · 好"));
        assertThrows(IOException.class, () -> TranscriptFile.read("Live Interpreter · Dec 23, 2026 · 12:27\n\n"));
    }
}
