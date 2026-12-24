package app.liveinterpreter;

import android.app.AlertDialog;
import android.content.Intent;

/** Helps to install a Mandarin voice, which Android leaves out by default. */
final class VoiceHelp {
    private VoiceHelp() {}

    static void show(Screen screen) {
        if (screen.isFinishing() || screen.isDestroyed()) return;
        new AlertDialog.Builder(screen)
                .setTitle("Install a Mandarin voice")
                .setMessage("Choose Chinese (Mainland China) and download it. If you don’t see it, open the voice settings, tap the gear next to your preferred engine, then Install voice data. If Samsung’s engine has no Mandarin, try Google’s.\n\nThen come back and tap Speak again.")
                .setPositiveButton("Install", (dialog, which) -> open(screen, true))
                .setNeutralButton("Voice settings", (dialog, which) -> open(screen, false))
                .setNegativeButton("Later", null)
                .show();
    }

    private static void open(Screen screen, boolean install) {
        String engine = screen.app.speaker.enginePackage();
        screen.app.speaker.refreshVoices();
        if (install) {
            Intent installer = new Intent("android.speech.tts.engine.INSTALL_TTS_DATA");
            if (engine != null) installer.setPackage(engine);
            if (start(screen, installer)) return;
        }
        String[] settings = {"com.android.settings.TTS_SETTINGS",
            "android.settings.ACCESSIBILITY_SETTINGS", "android.settings.SETTINGS"};
        for (String action : settings) if (start(screen, new Intent(action))) return;
        screen.app.toast("Open Android’s settings and search for text-to-speech.");
    }

    private static boolean start(Screen screen, Intent intent) {
        try {
            screen.startActivity(intent);
            return true;
        } catch (RuntimeException e) {
            return false; // This device doesn't have that screen.
        }
    }
}
