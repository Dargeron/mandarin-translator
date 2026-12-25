package app.liveinterpreter;

import android.os.Bundle;
import android.widget.TextView;

/** One line as large as the screen allows, to hold up to someone. The text can be selected. */
public final class ShowActivity extends Screen {
    private TextView chinese;
    private TextView pinyin;
    private String text;
    private final Runnable observer = this::showChinese;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_show);
        text = getIntent().getStringExtra("chinese");
        chinese = findViewById(R.id.chinese);
        pinyin = findViewById(R.id.pinyin);
        TextView english = findViewById(R.id.english);
        english.setText(getIntent().getStringExtra("english"));
        visible(chinese, !text.isEmpty());
        visible(findViewById(R.id.badge), getIntent().getBooleanExtra("google", false));
        visible(findViewById(R.id.speak), !text.isEmpty());
        visible(pinyin, !text.isEmpty());
        findViewById(R.id.speak).setOnClickListener(v -> app.speaker.play(text));
        findViewById(R.id.close).setOnClickListener(v -> finish());
        pinyin.setOnClickListener(v -> {
            app.prefs.put("pinyin", !app.prefs.pinyin());
            showChinese();
        });
        // Short lines can be huge. Long ones have to fit without endless scrolling.
        float scale = Math.min(1.6f, Math.max(0.8f, getResources().getConfiguration().smallestScreenWidthDp / 480f));
        chinese.setTextSize((text.length() <= 8 ? 64 : text.length() <= 20 ? 52 : text.length() <= 45 ? 42 : 34) * scale);
    }

    private void showChinese() {
        boolean on = app.prefs.pinyin();
        pinyin.setText(on ? "Hide pinyin" : "Show pinyin");
        chinese.setText(on && app.pinyin != null
                ? RubySpan.annotate(text, app.pinyin.annotate(text), getResources().getFont(R.font.pinyin), getColor(R.color.soft))
                : text);
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.observe(observer);
        showChinese();
    }

    @Override
    protected void onResume() {
        super.onResume();
        app.speaker.onVoiceMissing = () -> VoiceHelp.show(this);
    }

    @Override
    protected void onStop() {
        app.ignore(observer);
        super.onStop();
    }
}
