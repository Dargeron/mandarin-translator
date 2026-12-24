package app.liveinterpreter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

/** "Aa" in the face that English is set in. */
final class LetterIcon extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int size;

    LetterIcon(Context context) {
        size = Math.round(26 * context.getResources().getDisplayMetrics().density);
        paint.setTypeface(context.getResources().getFont(R.font.literata));
        paint.setTextSize(size * 0.78f);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(context.getColor(R.color.ink));
    }

    @Override
    public void draw(Canvas canvas) {
        canvas.drawText("Aa", getBounds().exactCenterX(), getBounds().top + size * 0.82f, paint);
    }

    @Override
    public int getIntrinsicWidth() {
        return Math.round(size * 1.3f);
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
