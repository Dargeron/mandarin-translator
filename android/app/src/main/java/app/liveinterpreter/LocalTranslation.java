package app.liveinterpreter;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import java.util.concurrent.TimeUnit;

/** On-device translation with ML Kit. Needs a language pack that downloads once. */
class LocalTranslation {
    private final Translator toEnglish;
    private final Translator toChinese;
    private Task<Void> download;

    LocalTranslation() {
        this(client(TranslateLanguage.CHINESE, TranslateLanguage.ENGLISH),
                client(TranslateLanguage.ENGLISH, TranslateLanguage.CHINESE));
    }

    LocalTranslation(Translator toEnglish, Translator toChinese) {
        this.toEnglish = toEnglish;
        this.toChinese = toChinese;
    }

    private static Translator client(String source, String target) {
        return Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(source)
                .setTargetLanguage(target)
                .build());
    }

    Task<Void> prepare() {
        if (download == null || (download.isComplete() && !download.isSuccessful())) {
            DownloadConditions anyNetwork = new DownloadConditions.Builder().build();
            download = Tasks.whenAll(
                    toEnglish.downloadModelIfNeeded(anyNetwork),
                    toChinese.downloadModelIfNeeded(anyNetwork));
        }
        return download;
    }

    /** Blocks. Call from a background thread. */
    String translate(String source, String text) throws Exception {
        Translator translator = Language.CHINESE.equals(source) ? toEnglish : toChinese;
        String result = Tasks.await(translator.translate(text), 12, TimeUnit.SECONDS).trim();
        if (result.isEmpty()) throw new IllegalStateException();
        return result;
    }
}
