package app.liveinterpreter;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;

/** The real application, without ML Kit, whose native library only runs on a device. */
public final class TestApp extends LiveApp {
    static boolean packAvailable = true;

    @Override
    LocalTranslation localTranslation() {
        return new LocalTranslation(null, null) {
            @Override
            Task<Void> prepare() {
                return packAvailable ? Tasks.forResult(null) : Tasks.forException(new Exception("no pack"));
            }

            @Override
            String translate(String source, String text) {
                return Language.CHINESE.equals(source) ? "[en] " + text : "[中] " + text;
            }
        };
    }
}
