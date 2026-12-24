package app.liveinterpreter;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.content.Context;
import android.graphics.Typeface;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * One line of the conversation in both languages. Side by side, Chinese is always on the left and
 * English on the right, so each reader has a column. Stacked, what was spoken comes first. What was
 * spoken is in ink, and the interpreter's words are in green.
 */
final class LineView extends LinearLayout {
    /** How lines look at the moment. Shared by all rows of a list. */
    static final class Style {
        float textSize = 24;
        boolean columns;
        boolean pinyin;
        /** Notes instead of translations are left out, as in History. */
        boolean history;
    }

    interface Actions {
        void speak(Line line);

        void show(Line line);

        void copy(Line line);

        void translate(Line line);

        void refine(Line line);

        /** Whether a line without a translation can still get one. */
        boolean canTranslate();

        /** Whether OpenAI can be asked for a better translation. */
        boolean canRefine();
    }

    private static final float NEWEST = 1.28f;
    private static final float ENGLISH = 0.84f;

    private final PairLayout pair;
    private final TextView chinese;
    private final TextView english;
    private final Typeface pinyinFace;
    private final int ink;
    private final int soft;
    private final int jade;
    private final int notice;
    private View tray;

    // What is shown, to skip work that wouldn't change anything.
    private Line shown;
    private String shownKey = "";

    LineView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        int margin = getResources().getDimensionPixelSize(R.dimen.page_margin);
        int gap = getResources().getDimensionPixelSize(R.dimen.line_gap);
        setPadding(margin, gap / 2, margin, gap / 2);
        ink = context.getColor(R.color.ink);
        soft = context.getColor(R.color.soft);
        jade = context.getColor(R.color.jade);
        notice = context.getColor(R.color.notice);
        pinyinFace = getResources().getFont(R.font.pinyin);

        pair = new PairLayout(context, getResources().getDimensionPixelSize(R.dimen.column_gap),
                Math.round(4 * getResources().getDisplayMetrics().density));
        chinese = text(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        english = text(getResources().getFont(R.font.literata));
        english.setLineSpacing(0, 1.12f);
        // The fallback font's own idea of line height would make lines with punctuation uneven.
        if (android.os.Build.VERSION.SDK_INT >= 28) chinese.setFallbackLineSpacing(false);
        addView(pair, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        setBackgroundResource(R.drawable.touch_row);
    }

    private TextView text(Typeface face) {
        TextView view = new TextView(getContext());
        view.setTypeface(face);
        view.setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE);
        view.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
        return view;
    }

    void bind(Line line, Style style, boolean newest, boolean open, org.dargeron.pinyin.Pinyin dictionary, Actions actions) {
        boolean withPinyin = style.pinyin && dictionary != null;
        String key = line.text + '\n' + line.translated + '\n' + line.note + '\n' + line.state + line.source + style.textSize
                + style.columns + withPinyin + newest + open;
        if (line == shown && key.equals(shownKey)) return;
        shown = line;
        shownKey = key;

        String chineseText = line.chinese();
        String englishText = line.english();
        boolean columns = style.columns && !line.notice;
        arrange(columns, line.spokenInChinese());
        float size = style.textSize * (newest ? NEWEST : 1);
        chinese.setTextSize(size);
        english.setTextSize(size * ENGLISH);
        chinese.setText(withPinyin ? RubySpan.annotate(chineseText, line.reading(dictionary), pinyinFace, soft) : chineseText);
        chinese.setLineSpacing(0, withPinyin ? 1 : 1.3f);
        english.setText(englishText);
        chinese.setTextColor(color(line.spokenInChinese(), newest || style.history));
        english.setTextColor(color(!line.spokenInChinese(), newest || style.history));

        // Until a translation arrives, its place says what is going on.
        if (!line.translated()) {
            TextView empty = line.spokenInChinese() ? english : chinese;
            empty.setText(style.history ? "" : line.note);
            empty.setTextSize(Math.min(17, size * ENGLISH));
            empty.setTextColor(line.notice ? notice : soft);
        }
        boolean placeUsed = line.translated() || !line.note.isEmpty() && !style.history;
        TextView translation = line.spokenInChinese() ? english : chinese;
        translation.setVisibility(placeUsed || columns ? VISIBLE : GONE);
        (line.spokenInChinese() ? chinese : english).setVisibility(line.notice ? GONE : VISIBLE);

        String spokenIn = line.spokenInChinese() ? "Said in Mandarin: " : "Said in English: ";
        pair.setContentDescription(line.notice ? line.note : spokenIn + line.text + ". "
                + (line.translated() ? "Translation: " + line.translated : style.history ? "" : line.note));
        pair.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        showTray(line, open, actions);
    }

    /** The newest line stands out. Earlier ones step back but stay easy to read. */
    private int color(boolean spoken, boolean newest) {
        int color = spoken ? ink : jade;
        return newest ? color : color & 0xffffff | 0xd4000000;
    }

    private void arrange(boolean columns, boolean chineseFirst) {
        boolean chineseOnTop = columns || chineseFirst;
        TextView first = chineseOnTop ? chinese : english;
        TextView second = chineseOnTop ? english : chinese;
        if (pair.getChildAt(0) != first) {
            pair.removeAllViews();
            pair.addView(first);
            pair.addView(second);
        }
        pair.setColumns(columns);
    }

    private void showTray(Line line, boolean open, Actions actions) {
        if (!open) {
            if (tray != null) tray.setVisibility(GONE);
            return;
        }
        if (tray == null) {
            tray = LayoutInflater.from(getContext()).inflate(R.layout.line_actions, this, false);
            addView(tray);
        }
        tray.setVisibility(VISIBLE);
        action(R.id.speak, !line.chinese().isEmpty(), () -> actions.speak(line));
        action(R.id.large, true, () -> actions.show(line));
        action(R.id.copy, true, () -> actions.copy(line));
        action(R.id.translate, actions.canTranslate() && !line.translated() && !line.source.isEmpty() && line.state == Line.State.DONE && !line.example,
                () -> actions.translate(line));
        action(R.id.refine, actions.canRefine() && !line.luna && line.state == Line.State.DONE && !line.example,
                () -> actions.refine(line));
        TextView engine = tray.findViewById(R.id.engine);
        engine.setText(line.example ? "Sample" : line.gemma ? "Gemma 4" : line.google ? "Google, on this device" : line.luna ? "Luna" : "");
        engine.setVisibility(engine.length() > 0 ? VISIBLE : GONE);
    }

    private void action(int id, boolean shown, Runnable run) {
        View view = tray.findViewById(id);
        view.setVisibility(shown ? VISIBLE : GONE);
        view.setOnClickListener(v -> run.run());
    }
}
