package app.liveinterpreter;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/** Lists saved conversations, and shows one of them. */
public final class HistoryActivity extends ThemedActivity {
    private static final int EXPORT_TEXT = 51;
    private static final int EXPORT_MARKDOWN = 52;

    private LiveApp app;
    private LinearLayout root;
    /** The open conversation, or 0 for the list. */
    private long selected;
    private long exporting;
    private int generation;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        app = (LiveApp) getApplication();
        if (state != null) {
            selected = state.getLong("selected");
            exporting = state.getLong("exporting");
        }
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(10));
        root.setBackgroundColor(BACKGROUND);
        setContentView(root);
        load(selected);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putLong("selected", selected);
        state.putLong("exporting", exporting);
        super.onSaveInstanceState(state);
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setPadding(dp(6), dp(5), dp(6), dp(5));
        return view;
    }

    private TextView action(String text, Runnable onClick) {
        TextView view = label(text, 16, MINT);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(48));
        view.setMinWidth(dp(70));
        view.setFocusable(true);
        view.setOnClickListener(v -> onClick.run());
        return view;
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(8), dp(4), dp(8), dp(4));
        column.setBackgroundColor(SURFACE);
        return column;
    }

    private void load(long id) {
        selected = id;
        int request = ++generation;
        root.removeAllViews();
        root.addView(label("Opening history…", 18, MUTED));
        app.disk.execute(() -> {
            try {
                ArrayList<TranscriptStore.Item> items = app.store.history();
                TranscriptStore.Item open = find(items, id);
                ArrayList<TranscriptStore.Row> rows = open == null ? new ArrayList<>() : app.store.read(id);
                runOnUiThread(() -> {
                    if (request == generation && !isDestroyed()) render(items, open, rows);
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> {
                    app.toast("Couldn’t open history.");
                    finish();
                });
            }
        });
    }

    private static TranscriptStore.Item find(ArrayList<TranscriptStore.Item> items, long id) {
        for (TranscriptStore.Item item : items) {
            if (item.id == id) return item;
        }
        return null;
    }

    private void render(ArrayList<TranscriptStore.Item> items, TranscriptStore.Item open,
            ArrayList<TranscriptStore.Row> rows) {
        root.removeAllViews();
        selected = open == null ? 0 : open.id;

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(action(open == null ? "‹ Back" : "‹ History", this::goBack));
        header.addView(label(open == null ? "History" : "Transcript", 20, TEXT),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (open != null) header.addView(action("Export", () -> chooseFormat(open)));
        root.addView(header);

        if (open == null) {
            root.addView(label(items.isEmpty()
                    ? "No saved conversations yet. Tap Save on the listening screen."
                    : "Saved on this device · Tap a conversation to open it", 14, MUTED));
        } else {
            root.addView(label(open.title() + " · " + open.count + " lines", 15, MUTED));
            if (rows.stream().anyMatch(row -> row.google)) root.addView(MainActivity.attribution(this));
        }

        ListView list = new ListView(this);
        list.setDividerHeight(dp(1));
        list.setPadding(0, dp(9), 0, dp(8));
        list.setAdapter(new BaseAdapter() {
            @Override
            public int getCount() {
                return open == null ? items.size() : rows.size();
            }

            @Override
            public Object getItem(int position) {
                return open == null ? items.get(position) : rows.get(position);
            }

            @Override
            public long getItemId(int position) {
                return open == null ? items.get(position).id : position;
            }

            @Override
            public View getView(int position, View recycled, ViewGroup parent) {
                return open == null ? conversation(items.get(position)) : caption(rows.get(position));
            }
        });
        if (open == null) {
            list.setOnItemClickListener((parent, view, position, id) -> load(items.get(position).id));
        }
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        if (open != null) {
            TextView delete = action("Delete saved copy", () -> confirmDelete(open));
            delete.setTextColor(light ? 0xff922c22 : 0xffffbcae);
            root.addView(delete);
        }
    }

    private View conversation(TranscriptStore.Item item) {
        LinearLayout column = column();
        column.addView(label(item.title() + " · " + item.count + " lines", 15, MINT));
        TextView preview = label(item.preview, 15, TEXT);
        preview.setMaxLines(2);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(preview);
        return column;
    }

    private View caption(TranscriptStore.Row row) {
        int size = app.prefs.getInt("font", 15);
        int layout = app.prefs.getInt("layout", 0);
        boolean wide = getResources().getConfiguration().screenWidthDp >= 600;
        boolean side = !row.translated.isEmpty() && (layout == 1 || (layout == 0 && wide));
        LinearLayout column = column();
        if (side) column.setOrientation(LinearLayout.HORIZONTAL);
        TextView original = label(row.text, size, TEXT);
        original.setTextIsSelectable(true);
        column.addView(original, half(side));
        if (!row.translated.isEmpty()) {
            TextView translated = label(row.translated, size, MINT);
            translated.setTextIsSelectable(true);
            column.addView(translated, half(side));
        }
        return column;
    }

    private static LinearLayout.LayoutParams half(boolean side) {
        return side
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void confirmDelete(TranscriptStore.Item item) {
        new AlertDialog.Builder(this)
                .setTitle("Delete this conversation?")
                .setMessage("This removes your saved copy from this tablet.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> app.disk.execute(() -> {
                    try {
                        app.store.delete(item.id);
                        runOnUiThread(() -> {
                            if (!isDestroyed()) load(0);
                        });
                    } catch (RuntimeException e) {
                        runOnUiThread(() -> app.toast("Couldn’t delete this conversation."));
                    }
                }))
                .show();
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child instanceof ListView) ((ListView) child).invalidateViews();
        }
    }

    private void goBack() {
        if (selected == 0) finish(); else load(0);
    }

    @Override
    public void onBackPressed() {
        goBack();
    }

    private void chooseFormat(TranscriptStore.Item item) {
        new AlertDialog.Builder(this)
                .setTitle("Export conversation")
                .setItems(new String[] {"Plain text (.txt)", "Markdown (.md)"}, (dialog, which) -> {
                    boolean markdown = which == 1;
                    exporting = item.id;
                    try {
                        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                                .addCategory(Intent.CATEGORY_OPENABLE)
                                .setType(markdown ? "text/markdown" : "text/plain")
                                .putExtra(Intent.EXTRA_TITLE, item.filename(markdown)),
                                markdown ? EXPORT_MARKDOWN : EXPORT_TEXT);
                    } catch (RuntimeException e) {
                        app.toast("No document picker available.");
                    }
                })
                .show();
    }

    @Override
    public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT_TEXT && request != EXPORT_MARKDOWN) return;
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        long id = exporting;
        Uri destination = data.getData();
        app.disk.execute(() -> {
            String message = "Transcript exported";
            try {
                TranscriptStore.Item item = find(app.store.history(), id);
                if (item == null) throw new IOException();
                try (Writer out = new BufferedWriter(new OutputStreamWriter(
                        app.getContentResolver().openOutputStream(destination, "wt"), StandardCharsets.UTF_8))) {
                    TranscriptStore.export(out, item, app.store.read(id), request == EXPORT_MARKDOWN);
                }
            } catch (IOException | RuntimeException e) {
                message = "Export failed. Try another location.";
            }
            String text = message;
            runOnUiThread(() -> app.toast(text));
        });
    }
}
