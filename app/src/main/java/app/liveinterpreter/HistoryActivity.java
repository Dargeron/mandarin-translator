package app.liveinterpreter;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.ListView;
import android.widget.TextView;
import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.dargeron.pinyin.Pinyin;

/** Saved conversations: a list and a transcript, next to each other where there is room. */
public final class HistoryActivity extends Screen {
    private static final int EXPORT_TEXT = 51;
    private static final int EXPORT_MARKDOWN = 52;
    private static final int IMPORT = 53;
    private static final int MAX_IMPORT_BYTES = 5_000_000;

    private final ArrayList<TranscriptStore.Item> items = new ArrayList<>();
    private final Runnable observer = this::restyle;
    private boolean twoPane;
    private ListView conversations;
    private Conversations adapter;
    private ListView list;
    private LinesAdapter lines;
    private TextView pinyin;
    /** The open conversation, or 0 for none. */
    private long selected;
    private long exporting;
    private int request;
    private int restorePosition = -1;
    private int restoreOffset;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_history);
        twoPane = getResources().getBoolean(R.bool.history_two_pane);
        conversations = findViewById(R.id.conversations);
        list = findViewById(R.id.lines);
        pinyin = findViewById(R.id.pinyin);
        adapter = new Conversations();
        conversations.setAdapter(adapter);
        conversations.setOnItemClickListener((parent, view, position, id) -> open(items.get(position).id));
        lines = new LinesAdapter(this, list, List.of(), true);
        list.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL) list.post(this::restyle);
        });
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.to_list).setOnClickListener(v -> open(0));
        findViewById(R.id.import_files).setOnClickListener(v -> chooseImport());
        findViewById(R.id.export).setOnClickListener(v -> chooseExport());
        findViewById(R.id.delete).setOnClickListener(v -> confirmDelete());
        pinyin.setOnClickListener(v -> {
            app.prefs.put("pinyin", !app.prefs.pinyin());
            restyle();
        });
        if (state != null) {
            selected = state.getLong("selected");
            exporting = state.getLong("exporting");
            restorePosition = state.getInt("position", -1);
            restoreOffset = state.getInt("offset");
        }
        restyle();
        load();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putLong("selected", selected);
        state.putLong("exporting", exporting);
        state.putInt("position", list.getFirstVisiblePosition());
        state.putInt("offset", list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop() - list.getPaddingTop());
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.observe(observer);
    }

    @Override
    protected void onResume() {
        super.onResume();
        app.speaker.onVoiceMissing = () -> VoiceHelp.show(this);
    }

    @Override
    protected void onStop() {
        app.ignore(observer);
        super.onStop();
    }

    private void restyle() {
        boolean on = app.prefs.pinyin();
        pinyin.setCompoundDrawablesWithIntrinsicBounds(null, new PinyinIcon(this, on), null, null);
        pinyin.setSelected(on);
        pinyin.setContentDescription(on ? "Pinyin, on" : "Pinyin, off");
        lines.restyle();
    }

    private void open(long id) {
        selected = id;
        restorePosition = -1;
        load();
    }

    private void load() {
        long wanted = selected;
        int current = ++request;
        app.disk.execute(() -> {
            ArrayList<TranscriptStore.Item> found;
            ArrayList<Line> transcript = new ArrayList<>();
            try {
                found = app.store.history();
                if (twoPane && wanted == 0 && !found.isEmpty()) {
                    for (TranscriptStore.Row row : app.store.read(found.get(0).id)) transcript.add(Line.restored(row, transcript.size()));
                } else if (wanted != 0) {
                    for (TranscriptStore.Row row : app.store.read(wanted)) transcript.add(Line.restored(row, transcript.size()));
                }
            } catch (RuntimeException e) {
                runOnUiThread(() -> app.toast("History couldn’t be opened. Check free space and try again."));
                return;
            }
            runOnUiThread(() -> {
                if (current == request && !isDestroyed()) show(found, transcript);
            });
        });
    }

    private void show(ArrayList<TranscriptStore.Item> found, ArrayList<Line> transcript) {
        items.clear();
        items.addAll(found);
        if (twoPane && selected == 0 && !items.isEmpty()) selected = items.get(0).id;
        TranscriptStore.Item item = selected();
        if (item == null) selected = 0;
        adapter.notifyDataSetChanged();
        visible(findViewById(R.id.list_empty), items.isEmpty());
        visible(findViewById(R.id.list_pane), twoPane || item == null);
        visible(findViewById(R.id.pane_rule), twoPane);
        visible(findViewById(R.id.transcript_pane), twoPane || item != null);
        visible(findViewById(R.id.to_list), !twoPane);
        if (twoPane) {
            findViewById(R.id.transcript_header).setPaddingRelative(
                    getResources().getDimensionPixelSize(R.dimen.page_margin), 0, dp(8), 0);
        }
        findViewById(R.id.transcript_header).setVisibility(item == null ? View.INVISIBLE : View.VISIBLE);
        visible(findViewById(R.id.choose), item == null && !items.isEmpty());
        lines.show(transcript);
        visible(findViewById(R.id.badge), transcript.stream().anyMatch(line -> line.google));
        if (item != null) {
            TextView title = findViewById(R.id.title);
            title.setText(item.date());
            TextView subtitle = findViewById(R.id.subtitle);
            subtitle.setText(item.clock() + ", " + item.lines());
        }
        list.setSelectionFromTop(Math.max(0, restorePosition), restorePosition < 0 ? 0 : restoreOffset);
        restorePosition = -1;
    }

    private TranscriptStore.Item selected() {
        for (TranscriptStore.Item item : items) if (item.id == selected) return item;
        return null;
    }

    @Override
    public void onBackPressed() {
        if (!twoPane && selected != 0) open(0); else super.onBackPressed();
    }

    private final class Conversations extends BaseAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return items.get(position).id;
        }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            View view = recycled != null ? recycled : getLayoutInflater().inflate(R.layout.history_item, parent, false);
            TranscriptStore.Item item = items.get(position);
            ((TextView) view.findViewById(R.id.time)).setText(item.date() + ", " + item.clock());
            ((TextView) view.findViewById(R.id.preview)).setText(item.preview);
            ((TextView) view.findViewById(R.id.count)).setText(item.lines());
            view.setActivated(twoPane && item.id == selected);
            return view;
        }
    }

    private void confirmDelete() {
        TranscriptStore.Item item = selected();
        if (item == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Delete this conversation?")
                .setMessage(item.date() + ", " + item.clock() + ", " + item.lines() + ". It can’t be brought back.")
                .setNegativeButton("Keep", null)
                .setPositiveButton("Delete", (dialog, which) -> {
                    app.conversation.deleted(item.id);
                    app.disk.execute(() -> {
                        try {
                            app.store.delete(item.id);
                        } catch (RuntimeException e) {
                            runOnUiThread(() -> app.toast("This conversation couldn’t be deleted. Try again."));
                        }
                        runOnUiThread(() -> {
                            if (!isDestroyed()) open(0);
                        });
                    });
                })
                .show();
    }

    // Files

    private void chooseExport() {
        TranscriptStore.Item item = selected();
        if (item == null) return;
        View content = getLayoutInflater().inflate(R.layout.dialog_export, null);
        CheckBox withPinyin = content.findViewById(R.id.with_pinyin);
        withPinyin.setChecked(app.prefs.exportPinyin());
        withPinyin.setOnCheckedChangeListener((view, on) -> app.prefs.put("exportPinyin", on));
        new AlertDialog.Builder(this)
                .setTitle("Export this conversation")
                .setView(content)
                .setPositiveButton("Plain text", (dialog, which) -> createFile(item, false))
                .setNeutralButton("Markdown", (dialog, which) -> createFile(item, true))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void createFile(TranscriptStore.Item item, boolean markdown) {
        exporting = item.id;
        pick(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType(markdown ? "text/markdown" : "text/plain")
                .putExtra(Intent.EXTRA_TITLE, item.filename(markdown)), markdown ? EXPORT_MARKDOWN : EXPORT_TEXT);
    }

    private void chooseImport() {
        // Many file managers don't know what Markdown is, so ask for everything.
        pick(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), IMPORT);
    }

    private void pick(Intent intent, int purpose) {
        try {
            startActivityForResult(intent, purpose);
        } catch (RuntimeException e) {
            app.toast("This device has no file picker.");
        }
    }

    @Override
    public void onActivityResult(int purpose, int result, Intent data) {
        super.onActivityResult(purpose, result, data);
        if (result != RESULT_OK || data == null) return;
        if (purpose == IMPORT) {
            ArrayList<Uri> files = new ArrayList<>();
            ClipData several = data.getClipData();
            for (int i = 0; several != null && i < several.getItemCount(); i++) files.add(several.getItemAt(i).getUri());
            if (several == null && data.getData() != null) files.add(data.getData());
            app.disk.execute(() -> importFiles(files));
        } else if ((purpose == EXPORT_TEXT || purpose == EXPORT_MARKDOWN) && data.getData() != null) {
            long id = exporting;
            app.disk.execute(() -> export(id, data.getData(), purpose == EXPORT_MARKDOWN));
        }
    }

    private void export(long id, Uri destination, boolean markdown) {
        String message = "Exported";
        try {
            TranscriptStore.Item item = null;
            for (TranscriptStore.Item candidate : app.store.history()) if (candidate.id == id) item = candidate;
            if (item == null) throw new IOException("Gone");
            Pinyin dictionary = app.prefs.exportPinyin() ? app.pinyin : null;
            try (Writer out = new BufferedWriter(new OutputStreamWriter(
                    getContentResolver().openOutputStream(destination, "wt"), StandardCharsets.UTF_8))) {
                TranscriptFile.write(out, item, app.store.read(id), markdown, dictionary);
            }
        } catch (IOException | RuntimeException e) {
            // An empty or half-written file would look like a finished one.
            try {
                android.provider.DocumentsContract.deleteDocument(getContentResolver(), destination);
            } catch (Exception ignored) {
                // Some places don't allow deleting.
            }
            message = "The export failed. Choose another place and try again.";
        }
        String text = message;
        runOnUiThread(() -> app.toast(text));
    }

    private void importFiles(List<Uri> files) {
        int added = 0;
        int known = 0;
        String problem = "";
        for (Uri file : files) {
            try {
                TranscriptFile.Imported transcript = TranscriptFile.read(readText(file));
                if (contains(transcript)) {
                    known++;
                } else {
                    app.store.add(transcript.started, transcript.rows);
                    added++;
                }
            } catch (IOException e) {
                problem = String.valueOf(e.getMessage());
            } catch (RuntimeException e) {
                problem = "One file couldn’t be opened.";
            }
        }
        String text = (added == 0 ? "" : added == 1 ? "1 conversation imported. " : added + " conversations imported. ")
                + (known == 0 ? "" : known == 1 ? "1 was already here. " : known + " were already here. ") + problem;
        runOnUiThread(() -> {
            app.toast(text.trim());
            if (!isDestroyed()) load();
        });
    }

    private boolean contains(TranscriptFile.Imported transcript) {
        for (TranscriptStore.Item item : app.store.history()) {
            if (item.time / 60_000 == transcript.started / 60_000 && item.count == transcript.rows.size()
                    && item.preview.equals(transcript.rows.get(0).text)) return true;
        }
        return false;
    }

    private String readText(Uri file) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(file)) {
            if (in == null) throw new IOException("One file couldn’t be opened.");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[16_384];
            for (int n; (n = in.read(chunk)) != -1; ) {
                out.write(chunk, 0, n);
                if (out.size() > MAX_IMPORT_BYTES) throw new IOException("One file is too large to be a transcript.");
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
