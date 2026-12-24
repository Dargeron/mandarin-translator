package app.liveinterpreter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

/** Shows what the switch does: 拼 with its pinyin, or 拼 alone and faint pinyin above it. */
final class PinyinIcon extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface latin;
    private final int size;
    private final int ink;
    private final int accent;
    private final int faint;
    private final boolean on;

    PinyinIcon(Context context, boolean on) {
        this.on = on;
        latin = context.getResources().getFont(R.font.pinyin);
        size = Math.round(26 * context.getResources().getDisplayMetrics().density);
        ink = context.getColor(R.color.ink);
        accent = context.getColor(R.color.jade);
        faint = context.getColor(R.color.line);
    }

    @Override
    public void draw(Canvas canvas) {
        float x = getBounds().exactCenterX();
        float y = getBounds().top;
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(latin);
        paint.setTextSize(size * 0.44f);
        paint.setColor(on ? accent : faint);
        canvas.drawText("pīn", x, y + size * 0.3f, paint);
        paint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        paint.setTextSize(size * 0.62f);
        paint.setColor(ink);
        canvas.drawText("拼", x, y + size * 0.96f, paint);
    }

    @Override
    public int getIntrinsicWidth() {
        return size;
    }

    @Override
    public int getIntrinsicHeight() {
        return size;
    }

    @Override
    public void setAlpha(int alpha) {}

    @Override
    public void setColorFilter(ColorFilter filter) {}

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
