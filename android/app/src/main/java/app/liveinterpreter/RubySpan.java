package app.liveinterpreter;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import java.util.List;
import org.dargeron.pinyin.Token;

/**
 * One Chinese word with its pinyin above it. The text underneath stays plain Chinese, so TextView
 * still wraps, copies and reads it as such, and a word always moves to the next line together with
 * its pinyin.
 */
final class RubySpan extends ReplacementSpan {
    /** Height of a Chinese character above the baseline, relative to the text size. */
    private static final float CHARACTER_TOP = 0.88f;
    private static final float PINYIN_SIZE = 0.52f;
    /** From the top of the characters to the baseline of the pinyin. */
    private static final float GAP = 0.2f;
    /** Height of pinyin with its tone marks, relative to its own size. */
    private static final float PINYIN_TOP = 1.06f;

    private final String pinyin;
    /** Shared by all words of a text. Its size follows the text's, which may change. */
    private final Paint paint;

    private RubySpan(String pinyin, Paint paint) {
        this.pinyin = pinyin;
        this.paint = paint;
    }

    static CharSequence annotate(String chinese, List<Token> tokens, Typeface face, int color) {
        if (tokens.isEmpty()) return chinese;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTypeface(face);
        paint.setColor(color);
        SpannableStringBuilder text = new SpannableStringBuilder(chinese);
        for (Token token : tokens) {
            text.setSpan(new RubySpan(token.pinyin, paint), token.start, token.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }

    private void size(Paint text) {
        paint.setTextSize(text.getTextSize() * PINYIN_SIZE);
    }

    @Override
    public int getSize(Paint text, CharSequence chars, int start, int end, Paint.FontMetricsInt metrics) {
        size(text);
        float size = text.getTextSize();
        if (metrics != null) {
            text.getFontMetricsInt(metrics);
            metrics.ascent = Math.round(-size * (CHARACTER_TOP + GAP + PINYIN_SIZE * PINYIN_TOP));
            metrics.top = Math.min(metrics.top, metrics.ascent);
            metrics.descent = Math.round(size * 0.3f);
            metrics.bottom = metrics.descent;
        }
        // A sliver of air keeps the pinyin of neighbours apart.
        float characters = text.measureText(chars, start, end);
        return (int) Math.ceil(Math.max(characters + size * 0.06f, paint.measureText(pinyin) + size * 0.2f));
    }

    @Override
    public void draw(Canvas canvas, CharSequence chars, int start, int end, float x, int top, int baseline, int bottom, Paint text) {
        size(text);
        float width = getSize(text, chars, start, end, null);
        canvas.drawText(chars, start, end, x + (width - text.measureText(chars, start, end)) / 2, baseline, text);
        float above = baseline - text.getTextSize() * (CHARACTER_TOP + GAP);
        canvas.drawText(pinyin, x + (width - paint.measureText(pinyin)) / 2, above, paint);
    }
}
