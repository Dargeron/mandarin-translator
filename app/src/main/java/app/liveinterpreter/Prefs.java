package app.liveinterpreter;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

/** Settings. Key names are those of v1.5, so an update in place keeps them. */
final class Prefs {
    // Translation engines.
    static final int DEVICE = 0;
    static final int TRANSCRIPT_ONLY = 1;
    static final int LUNA = 2;
    static final int GEMMA = 3;

    // Layouts.
    static final int AUTOMATIC = 0;
    static final int SIDE_BY_SIDE = 1;
    static final int STACKED = 2;
    static final int ACROSS_TABLE = 3;

    // Themes.
    static final int SYSTEM = 0;
    static final int LIGHT = 1;
    static final int DARK = 2;

    static final int MIN_TEXT = 14;
    static final int MAX_TEXT = 40;

    final SharedPreferences store;

    Prefs(Context context) {
        store = context.getSharedPreferences("connection", Context.MODE_PRIVATE);
    }

    String endpoint() {
        return store.getString("endpoint", "");
    }

    String accessCode() {
        return store.getString("access", "");
    }

    /** The code made for a new Worker, until that Worker is connected. */
    String setupDraft() {
        return store.getString("setupDraft", null);
    }

    boolean whisper() {
        return store.getBoolean("cloudflareWhisper", false);
    }

    int engine() {
        return store.getInt("translationMode", DEVICE);
    }

    boolean deviceVoice() {
        return store.getBoolean("tabletVoice", true);
    }

    boolean readAloud() {
        return store.getBoolean("readAloud", false);
    }

    boolean pinyin() {
        return store.getBoolean("pinyin", true);
    }

    boolean exportPinyin() {
        return store.getBoolean("exportPinyin", true);
    }

    int pace() {
        return store.getInt("pace", SpeechGate.CONVERSATION);
    }

    int microphone() {
        return store.getInt("micMode", SpeechGate.AUTO);
    }

    boolean keepListening() {
        return store.getBoolean("screenOff", false);
    }

    int layout() {
        return store.getInt("layout", AUTOMATIC);
    }

    /** Size of the Chinese text in sp. English is a little smaller. */
    int textSize(Configuration screen) {
        return store.getInt("textSize", screen.smallestScreenWidthDp >= 600 ? 24 : 20);
    }

    int theme() {
        // v1.5 only knew "light" and was dark otherwise.
        if (store.contains("theme") || !store.contains("light")) return store.getInt("theme", SYSTEM);
        return store.getBoolean("light", false) ? LIGHT : DARK;
    }

    void put(String key, boolean value) {
        store.edit().putBoolean(key, value).apply();
    }

    void put(String key, int value) {
        store.edit().putInt(key, value).apply();
    }
}
