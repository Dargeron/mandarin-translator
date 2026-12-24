package app.liveinterpreter;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Conversations, on this device only. The one on the listening screen is written here line by line.
 * It stays a draft, hidden from History, until the user saves it. All methods block.
 */
final class TranscriptStore extends SQLiteOpenHelper {
    static final int NO_ENGINE = 0;
    static final int GOOGLE = 1;
    static final int GEMMA = 2;
    static final int LUNA = 3;

    static final class Row {
        final String text;
        final String translated;
        final String source;
        /** Who translated it. */
        final int engine;

        Row(String text, String translated, String source, int engine) {
            this.text = text;
            this.translated = translated;
            this.source = source;
            this.engine = engine;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Row)) return false;
            Row row = (Row) other;
            return engine == row.engine && text.equals(row.text) && translated.equals(row.translated)
                    && source.equals(row.source);
        }

        @Override
        public int hashCode() {
            return Objects.hash(text, translated, source, engine);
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

        String date() {
            return new SimpleDateFormat("MMM d, yyyy", Locale.ENGLISH).format(new Date(time));
        }

        String clock() {
            return new SimpleDateFormat("HH:mm", Locale.ENGLISH).format(new Date(time));
        }

        String lines() {
            return count == 1 ? "1 line" : count + " lines";
        }

        String filename(boolean markdown) {
            return "Interpreter-" + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(new Date(time))
                    + "-" + id + (markdown ? ".md" : ".txt");
        }
    }

    /** The conversation that was on screen when the app last ran. */
    static final class Current {
        final long id;
        final long started;
        final long updated;
        final boolean saved;
        final List<Row> rows;
        final List<Long> positions;

        Current(long id, long started, long updated, boolean saved, List<Row> rows, List<Long> positions) {
            this.id = id;
            this.started = started;
            this.updated = updated;
            this.saved = saved;
            this.rows = rows;
            this.positions = positions;
        }
    }

    TranscriptStore(Context context) {
        super(context, "transcripts.db", null, 2);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE conversations(id INTEGER PRIMARY KEY AUTOINCREMENT, started INTEGER, lines INTEGER, preview TEXT)");
        // "google" holds an engine number. v1.5 wrote 1 for Google and 0 for anything else.
        db.execSQL("CREATE TABLE captions(parent INTEGER REFERENCES conversations(id) ON DELETE CASCADE, pos INTEGER, original TEXT, translated TEXT, google INTEGER, source TEXT, PRIMARY KEY(parent,pos))");
        onUpgrade(db, 1, 2);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int from, int to) {
        db.execSQL("ALTER TABLE conversations ADD COLUMN saved INTEGER NOT NULL DEFAULT 1");
        db.execSQL("ALTER TABLE conversations ADD COLUMN current INTEGER NOT NULL DEFAULT 0");
        db.execSQL("ALTER TABLE conversations ADD COLUMN updated INTEGER NOT NULL DEFAULT 0");
    }

    /** Creates the conversation that is about to be spoken. */
    long begin(long started) {
        ContentValues values = new ContentValues();
        values.put("started", started);
        values.put("lines", 0);
        values.put("preview", "");
        values.put("saved", 0);
        values.put("current", 1);
        values.put("updated", started);
        return getWritableDatabase().insertOrThrow("conversations", null, values);
    }

    /** Writes new or changed lines, all or none. */
    void write(long id, long time, List<Long> positions, List<Row> rows) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (int i = 0; i < rows.size(); i++) insert(db, id, positions.get(i), rows.get(i));
            db.execSQL("UPDATE conversations SET updated=?, lines=(SELECT COUNT(*) FROM captions WHERE parent=id), "
                    + "preview=COALESCE((SELECT original FROM captions WHERE parent=id ORDER BY pos LIMIT 1),'') WHERE id=?",
                    new Object[] {time, id});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private static void insert(SQLiteDatabase db, long id, long position, Row row) {
        ContentValues values = new ContentValues();
        values.put("parent", id);
        values.put("pos", position);
        values.put("original", row.text);
        values.put("translated", row.translated);
        values.put("google", row.engine);
        values.put("source", row.source);
        if (db.insertWithOnConflict("captions", null, values, SQLiteDatabase.CONFLICT_REPLACE) < 0) {
            throw new IllegalStateException("Line not written");
        }
    }

    /** Shows the conversation in History. */
    void keep(long id) {
        ContentValues values = new ContentValues();
        values.put("saved", 1);
        if (getWritableDatabase().update("conversations", values, "id=?", id(id)) != 1) {
            throw new IllegalStateException("No such conversation");
        }
    }

    /** Takes the conversation off the listening screen. A draft that wasn't kept is deleted. */
    void close(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("conversations", "id=? AND saved=0", id(id));
        ContentValues values = new ContentValues();
        values.put("current", 0);
        db.update("conversations", values, "id=?", id(id));
    }

    Current current() {
        long id;
        long started;
        long updated;
        boolean saved;
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,started,updated,saved FROM conversations WHERE current=1 ORDER BY id DESC LIMIT 1", null)) {
            if (!c.moveToNext()) return null;
            id = c.getLong(0);
            started = c.getLong(1);
            updated = c.getLong(2);
            saved = c.getInt(3) != 0;
        }
        ArrayList<Long> positions = new ArrayList<>();
        return new Current(id, started, updated, saved, read(id, positions), positions);
    }

    /** Adds a finished conversation, for example an imported one. */
    long add(long started, List<Row> rows) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            values.put("started", started);
            values.put("lines", rows.size());
            values.put("preview", rows.get(0).text);
            values.put("updated", started);
            long id = db.insertOrThrow("conversations", null, values);
            for (int i = 0; i < rows.size(); i++) insert(db, id, i, rows.get(i));
            db.setTransactionSuccessful();
            return id;
        } finally {
            db.endTransaction();
        }
    }

    ArrayList<Item> history() {
        ArrayList<Item> items = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id,started,lines,preview FROM conversations WHERE saved=1 AND lines>0 ORDER BY started DESC, id DESC", null)) {
            while (c.moveToNext()) {
                items.add(new Item(c.getLong(0), c.getLong(1), c.getInt(2), c.getString(3)));
            }
        }
        return items;
    }

    ArrayList<Row> read(long id) {
        return read(id, null);
    }

    private ArrayList<Row> read(long id, List<Long> positions) {
        ArrayList<Row> rows = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT original,translated,source,google,pos FROM captions WHERE parent=? ORDER BY pos", id(id))) {
            while (c.moveToNext()) {
                rows.add(new Row(c.getString(0), c.getString(1), c.getString(2), c.getInt(3)));
                if (positions != null) positions.add(c.getLong(4));
            }
        }
        return rows;
    }

    void delete(long id) {
        getWritableDatabase().delete("conversations", "id=?", id(id));
    }

    private static String[] id(long id) {
        return new String[] {Long.toString(id)};
    }
}
