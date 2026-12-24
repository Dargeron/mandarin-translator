package app.liveinterpreter;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.IOException;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Saved conversations, on this device only. */
final class TranscriptStore extends SQLiteOpenHelper {

    static final class Row {
        final String text;
        final String translated;
        final boolean google;
        final String source;

        Row(String text, String translated, boolean google, String source) {
            this.text = text;
            this.translated = translated;
            this.google = google;
            this.source = source;
        }
    }

    static final class Item {
        final long id;
        final long time;
        final int count;
        final String preview;

        Item(long id, long time, int count, String preview) {
            this.id = id;
            this.time = time;
            this.count = count;
            this.preview = preview;
        }

        String title() {
            return new SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.ENGLISH).format(new Date(time));
        }

        String filename(boolean markdown) {
            return "Interpreter-" + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date(time))
                    + "-" + id + (markdown ? ".md" : ".txt");
        }
    }

    TranscriptStore(Context context) {
        super(context, "transcripts.db", null, 1);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE conversations(id INTEGER PRIMARY KEY AUTOINCREMENT, started INTEGER, lines INTEGER, preview TEXT)");
        db.execSQL("CREATE TABLE captions(parent INTEGER REFERENCES conversations(id) ON DELETE CASCADE, pos INTEGER, original TEXT, translated TEXT, google INTEGER, source TEXT, PRIMARY KEY(parent,pos))");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int from, int to) {
        throw new IllegalStateException();
    }

    long save(long started, List<Row> rows) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("started", started);
            values.put("lines", rows.size());
            values.put("preview", rows.get(0).text);
            long id = db.insertOrThrow("conversations", null, values);
            int position = 0;
            for (Row row : rows) {
                values.clear();
                values.put("parent", id);
                values.put("pos", position++);
                values.put("original", row.text);
                values.put("translated", row.translated);
                values.put("google", row.google);
                values.put("source", row.source);
                db.insertOrThrow("captions", null, values);
            }
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    ArrayList<Item> history() {
        ArrayList<Item> items = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,started,lines,preview FROM conversations ORDER BY id DESC", null)) {
            while (c.moveToNext()) {
                items.add(new Item(c.getLong(0), c.getLong(1), c.getInt(2), c.getString(3)));
            }
        }
        return items;
    }

    ArrayList<Row> read(long id) {
        ArrayList<Row> rows = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT original,translated,google,source FROM captions WHERE parent=? ORDER BY pos",
                new String[] {Long.toString(id)})) {
            while (c.moveToNext()) {
                rows.add(new Row(c.getString(0), c.getString(1), c.getInt(2) != 0, c.getString(3)));
            }
        }
        return rows;
    }

    void delete(long id) {
        getWritableDatabase().delete("conversations", "id=?", new String[] {Long.toString(id)});
    }

    static String safe(String text, boolean markdown) {
        if (!markdown) return text;
        StringBuilder escaped = new StringBuilder();
        for (char c : text.toCharArray()) {
            if ("\\`*_{}[]<>()#+-.!|~&".indexOf(c) >= 0) escaped.append('\\');
            escaped.append(c);
        }
        return escaped.toString();
    }

    static void export(Writer out, Item item, List<Row> rows, boolean markdown) throws IOException {
        out.write((markdown ? "# " : "") + "Live Interpreter · " + item.title() + "\n\n");
        boolean google = false;
        for (Row row : rows) {
            String label = Language.CHINESE.equals(row.source) ? "中文"
                    : Language.ENGLISH.equals(row.source) ? "English" : "Original";
            out.write((markdown ? "**" + label + "**  \n" : label + " · ") + safe(row.text, markdown));
            if (!row.translated.isEmpty()) {
                out.write((markdown ? "  \n" : "\n") + safe(row.translated, markdown));
                google |= row.google;
            }
            out.write("\n\n");
        }
        if (google) out.write("Device translations powered by Google Translate\n");
    }
}
