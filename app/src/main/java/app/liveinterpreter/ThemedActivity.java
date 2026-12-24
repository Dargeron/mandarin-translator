package app.liveinterpreter;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;

/** Holds the light and dark palettes. The theme is the user's choice, not the system's. */
abstract class ThemedActivity extends Activity {
    boolean light;
    int BACKGROUND = 0xff111918;
    int SURFACE = 0xff1a2623;
    int BORDER = 0xff32423d;
    int TEXT = 0xfff2f6f0;
    int MUTED = 0xffa9bdb3;
    int MINT = 0xffb3edcf;
    int SAND = 0xfff7d9a1;
    int INK = 0xff0e3224;

    @Override
    public void onCreate(Bundle state) {
        light = getSharedPreferences("connection", 0).getBoolean("light", false);
        if (light) {
            setTheme(R.style.InterpreterLight);
            BACKGROUND = 0xfff0f5f2;
            SURFACE = 0xffffffff;
            BORDER = 0xffcbdad2;
            TEXT = 0xff152d25;
            MUTED = 0xff496158;
            MINT = 0xff00684f;
            SAND = 0xff874300;
            INK = 0xffffffff;
        }
        super.onCreate(state);
        getWindow().setStatusBarColor(BACKGROUND);
        getWindow().setNavigationBarColor(BACKGROUND);
        if (light) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
    }
}
