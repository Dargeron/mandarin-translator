package app.liveinterpreter;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.PopupWindow;

/** What every screen shares: the chosen theme, edge-to-edge drawing and popups. */
abstract class Screen extends Activity {
    LiveApp app;
    private int theme;

    @Override
    protected void attachBaseContext(Context base) {
        theme = new Prefs(base).theme();
        if (theme != Prefs.SYSTEM) {
            Configuration night = new Configuration();
            night.uiMode = theme == Prefs.DARK ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
            applyOverrideConfiguration(night);
        }
        super.attachBaseContext(base);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        app = (LiveApp) getApplication();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (theme != app.prefs.theme()) recreate();
    }

    @Override
    public void setContentView(int layout) {
        super.setContentView(layout);
        Window window = getWindow();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (getResources().getBoolean(R.bool.light_bars)) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        window.getDecorView().setSystemUiVisibility(flags);
        if (Build.VERSION.SDK_INT >= 28) {
            window.getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        findViewById(R.id.root).setOnApplyWindowInsetsListener((view, insets) -> {
            pad(view, insets);
            return insets;
        });
    }

    @SuppressWarnings("deprecation") // The replacements need API 30.
    private static void pad(View view, WindowInsets insets) {
        int left = insets.getSystemWindowInsetLeft();
        int top = insets.getSystemWindowInsetTop();
        int right = insets.getSystemWindowInsetRight();
        int bottom = insets.getSystemWindowInsetBottom();
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets all = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            left = all.left;
            top = all.top;
            right = all.right;
            bottom = all.bottom;
        } else if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
            left = Math.max(left, insets.getDisplayCutout().getSafeInsetLeft());
            top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
            right = Math.max(right, insets.getDisplayCutout().getSafeInsetRight());
            bottom = Math.max(bottom, insets.getDisplayCutout().getSafeInsetBottom());
        }
        view.setPadding(left, top, right, bottom);
    }

    int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    void visible(View view, boolean visible) {
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    /** Opens a small panel next to a tool: above it in the dock, beside it in the rail. */
    PopupWindow popup(int layout, View anchor, int widthDp) {
        View content = getLayoutInflater().inflate(layout, (ViewGroup) findViewById(R.id.root), false);
        int width = Math.min(dp(widthDp), getWindow().getDecorView().getWidth() - dp(24));
        PopupWindow popup = new PopupWindow(content, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(getDrawable(R.drawable.popup));
        popup.setElevation(dp(8));
        android.widget.ScrollView frame = new android.widget.ScrollView(this);
        frame.addView(content, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        popup.setContentView(frame);
        int[] at = new int[2];
        anchor.getLocationInWindow(at);
        View root = getWindow().getDecorView();
        boolean rail = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
        int height = Math.min(frame.getMeasuredHeight(), root.getHeight() - dp(24));
        popup.setHeight(height);
        int x;
        int y;
        if (rail) {
            x = at[0] - width - dp(10);
            y = Math.min(at[1], root.getHeight() - height - dp(12));
        } else {
            x = Math.min(Math.max(dp(12), at[0] + anchor.getWidth() / 2 - width / 2), root.getWidth() - width - dp(12));
            y = at[1] - height - dp(10);
        }
        popup.showAtLocation(root, Gravity.NO_GRAVITY, x, Math.max(dp(12), y));
        return popup;
    }
}
