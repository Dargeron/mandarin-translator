package app.liveinterpreter;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import java.util.List;
import org.dargeron.pinyin.Pinyin;

/** Shows lines in a list, on the listening screen and in History. A tap opens a line's actions. */
final class LinesAdapter extends BaseAdapter implements LineView.Actions {
    final LineView.Style style = new LineView.Style();
    private final Screen screen;
    private final ListView list;
    private List<Line> lines;
    /** The line whose actions are open. */
    private Line open;

    LinesAdapter(Screen screen, ListView list, List<Line> lines, boolean history) {
        this.screen = screen;
        this.list = list;
        this.lines = lines;
        style.history = history;
        list.setAdapter(this);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Line line = this.lines.get(position);
            if (line.notice) return;
            open = open == line ? null : line;
            notifyDataSetChanged();
        });
    }

    void show(List<Line> lines) {
        this.lines = lines;
        open = null;
        notifyDataSetChanged();
    }

    /** Reads the settings again. */
    void restyle() {
        style.textSize = screen.app.prefs.textSize(screen.getResources().getConfiguration());
        style.pinyin = screen.app.prefs.pinyin();
        int layout = screen.app.prefs.layout();
        boolean wide = list.getWidth() >= screen.getResources().getDimensionPixelSize(R.dimen.reading_width);
        style.columns = layout == Prefs.SIDE_BY_SIDE || layout != Prefs.STACKED && wide;
        notifyDataSetChanged();
    }

    int openPosition() {
        return open == null ? -1 : lines.indexOf(open);
    }

    void open(int position) {
        open = position >= 0 && position < lines.size() ? lines.get(position) : null;
    }

    @Override
    public int getCount() {
        return lines.size();
    }

    @Override
    public Line getItem(int position) {
        return lines.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View recycled, ViewGroup parent) {
        LineView view = recycled == null ? new LineView(screen) : (LineView) recycled;
        Line line = lines.get(position);
        boolean newest = !style.history && position == lines.size() - 1;
        view.bind(line, style, newest, line == open, screen.app.pinyin, this);
        return view;
    }

    @Override
    public void speak(Line line) {
        screen.app.speaker.play(line.chinese());
    }

    @Override
    public void show(Line line) {
        screen.startActivity(new Intent(screen, ShowActivity.class)
                .putExtra("chinese", line.chinese())
                .putExtra("english", line.english())
                .putExtra("google", line.google));
    }

    @Override
    public void copy(Line line) {
        Pinyin pinyin = screen.app.pinyin;
        StringBuilder text = new StringBuilder(line.text);
        if (style.pinyin && pinyin != null && line.spokenInChinese()) text.append('\n').append(pinyin.line(line.text));
        if (line.translated()) text.append('\n').append(line.translated);
        if (style.pinyin && pinyin != null && !line.spokenInChinese() && line.translated()) {
            text.append('\n').append(pinyin.line(line.translated));
        }
        screen.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Conversation", text));
        if (android.os.Build.VERSION.SDK_INT < 33) screen.app.toast("Copied");
    }

    @Override
    public void translate(Line line) {
        screen.app.conversation.translateAgain(line);
    }

    @Override
    public void refine(Line line) {
        open = null;
        screen.app.conversation.refine(line);
        notifyDataSetChanged();
    }

    @Override
    public boolean canTranslate() {
        return !style.history && screen.app.backend != null;
    }

    @Override
    public boolean canRefine() {
        return !style.history && screen.app.backend != null && screen.app.backend.supportsOpenAI;
    }
}
