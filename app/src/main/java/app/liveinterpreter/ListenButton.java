package app.liveinterpreter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;
import android.widget.Button;

/**
 * Starts and stops listening. Red means that the microphone is on, and nothing else in the app is
 * red. The five bars are the last moments of what the microphone hears, so silence looks silent.
 */
public final class ListenButton extends View {
    static final int READY = 0;
    static final int OPENING = 1;
    static final int LIVE = 2;
    static final int MUTED = 3;
    static final int STOPPING = 4;

    private static final int BARS = 5;
    private static final long FRAME = 60;

    interface Meter {
        float level();
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] levels = new float[BARS];
    private final Drawable microphone;
    private final int jade;
    private final int onJade;
    private final int seal;
    private final int onSeal;
    private final int line;
    private final int soft;
    private int state = READY;
    private Meter meter = () -> 0;
    private final Runnable frame = this::nextFrame;
    private int tick;

    public ListenButton(Context context, AttributeSet attributes) {
        super(context, attributes);
        microphone = context.getDrawable(R.drawable.ic_mic).mutate();
        jade = context.getColor(R.color.jade);
        onJade = context.getColor(R.color.on_jade);
        seal = context.getColor(R.color.seal);
        onSeal = context.getColor(R.color.on_seal);
        line = context.getColor(R.color.line);
        soft = context.getColor(R.color.soft);
        setFocusable(true);
        setClickable(true);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void setMeter(Meter meter) {
        this.meter = meter;
    }

    void setState(int state) {
        if (this.state == state) return;
        this.state = state;
        removeCallbacks(frame);
        if (state == LIVE && isAttachedToWindow()) post(frame);
        else java.util.Arrays.fill(levels, 0);
        invalidate();
    }

    private void nextFrame() {
        if (state != LIVE || !isAttachedToWindow()) return;
        // The newest bar follows the sound. The others hold what came before it.
        float level = meter.level();
        if (tick++ % 2 == 0) {
            System.arraycopy(levels, 1, levels, 0, BARS - 1);
            levels[BARS - 1] = level;
        } else {
            levels[BARS - 1] = Math.max(levels[BARS - 1], level);
        }
        invalidate();
        postDelayed(frame, FRAME);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (state == LIVE) post(frame);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(frame);
        super.onDetachedFromWindow();
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        setAlpha(isEnabled() ? 1 : 0.45f);
        float scale = isPressed() ? 0.95f : 1;
        animate().scaleX(scale).scaleY(scale).setDuration(90);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float centerX = getWidth() / 2f;
        float centerY = getHeight() / 2f;
        float density = getResources().getDisplayMetrics().density;
        float radius = Math.min(centerX, centerY) - 5 * density;
        boolean solid = state == READY || state == LIVE;
        int color = state == LIVE || state == MUTED ? seal : state == READY ? jade : soft;

        if (isFocused()) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2 * density);
            paint.setColor(jade);
            canvas.drawCircle(centerX, centerY, radius + 4 * density, paint);
        }
        paint.setColor(color);
        if (solid) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(centerX, centerY, radius, paint);
        } else {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2.5f * density);
            canvas.drawCircle(centerX, centerY, radius - 1.25f * density, paint);
        }

        if (state == READY) {
            int half = Math.round(radius * 0.46f);
            microphone.setTint(onJade);
            microphone.setBounds(Math.round(centerX) - half, Math.round(centerY) - half,
                    Math.round(centerX) + half, Math.round(centerY) + half);
            microphone.draw(canvas);
            return;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(radius * 0.13f);
        paint.setColor(state == LIVE ? onSeal : color);
        float step = radius * 0.27f;
        for (int i = 0; i < BARS; i++) {
            // The middle has more room than the edges of the circle.
            float room = radius * (i == 0 || i == BARS - 1 ? 0.34f : i == 2 ? 0.58f : 0.5f);
            float half = Math.max(0.01f, levels[i] * room);
            float x = centerX + (i - (BARS - 1) / 2f) * step;
            canvas.drawLine(x, centerY - half, x, centerY + half, paint);
        }
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return Button.class.getName();
    }

    /** For pictures of the running state. */
    void show(float... shown) {
        System.arraycopy(shown, 0, levels, 0, BARS);
        removeCallbacks(frame);
        invalidate();
    }
}
