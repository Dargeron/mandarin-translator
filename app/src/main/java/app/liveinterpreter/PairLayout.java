package app.liveinterpreter;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/**
 * Two texts, side by side with their first lines on one baseline, or one under the other. Pinyin
 * makes the first Chinese line taller than the first English one, so tops can't be used.
 */
final class PairLayout extends ViewGroup {
    /** Chinese with pinyin takes a little more room than English. */
    private static final float FIRST_SHARE = 0.52f;

    private final int columnGap;
    private final int rowGap;
    private boolean columns;
    private int secondOffset;

    PairLayout(Context context, int columnGap, int rowGap) {
        super(context);
        this.columnGap = columnGap;
        this.rowGap = rowGap;
    }

    void setColumns(boolean columns) {
        if (this.columns == columns) return;
        this.columns = columns;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        View first = getChildAt(0);
        View second = getChildAt(1);
        int firstWidth = columns ? Math.round((width - columnGap) * FIRST_SHARE) : width;
        int secondWidth = columns ? width - columnGap - firstWidth : width;
        int any = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int firstHeight = measure(first, firstWidth, any);
        int secondHeight = measure(second, secondWidth, any);
        int height;
        secondOffset = 0;
        if (columns) {
            secondOffset = firstHeight == 0 || secondHeight == 0 ? 0 : first.getBaseline() - second.getBaseline();
            int top = Math.max(0, -secondOffset);
            height = top + Math.max(firstHeight, secondOffset + secondHeight);
        } else {
            height = firstHeight + secondHeight + (firstHeight > 0 && secondHeight > 0 ? rowGap : 0);
        }
        setMeasuredDimension(width, height);
    }

    private static int measure(View view, int width, int heightSpec) {
        if (view.getVisibility() == GONE) return 0;
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
        return view.getMeasuredHeight();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        View first = getChildAt(0);
        View second = getChildAt(1);
        int firstTop = columns ? Math.max(0, -secondOffset) : 0;
        if (first.getVisibility() != GONE) {
            first.layout(0, firstTop, first.getMeasuredWidth(), firstTop + first.getMeasuredHeight());
        }
        if (second.getVisibility() == GONE) return;
        int x = columns ? getWidth() - second.getMeasuredWidth() : 0;
        int y = columns ? firstTop + secondOffset : getHeight() - second.getMeasuredHeight();
        second.layout(x, y, x + second.getMeasuredWidth(), y + second.getMeasuredHeight());
    }

    @Override
    public boolean shouldDelayChildPressedState() {
        return false;
    }
}
