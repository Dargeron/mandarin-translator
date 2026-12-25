package app.liveinterpreter;

import android.content.Context;
import android.os.Handler;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import java.util.Comparator;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/** Speaks Mandarin with an installed offline voice. Use from the main thread. */
final class DeviceSpeech {
    static final String MISSING_VOICE = "missing_mandarin";
    private static final String FAILED = "Couldn’t play the device’s Mandarin voice.";

    private final Context context;
    private final Handler main;
    private TextToSpeech engine;
    private boolean initializing;
    private boolean ready;
    private Voice offlineVoice;

    private String utteranceId;
    private String pendingText;
    private Runnable onPlayback;
    private Consumer<String> onFinished;

    DeviceSpeech(Context context, Handler main) {
        this.context = context.getApplicationContext();
        this.main = main;
    }

    /** onFinished receives null, {@link #MISSING_VOICE} or a message to show. */
    void speak(String text, int id, Runnable onPlayback, Consumer<String> onFinished) {
        utteranceId = Integer.toString(id);
        pendingText = text;
        this.onPlayback = onPlayback;
        this.onFinished = onFinished;
        if (engine == null) {
            initializing = true;
            engine = new TextToSpeech(context, status -> main.post(() -> initialized(status)));
        } else if (!initializing) {
            playPending();
        }
    }

    private void initialized(int status) {
        if (engine == null) return;
        initializing = false;
        ready = status == TextToSpeech.SUCCESS;
        if (ready) {
            engine.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String id) {}

                @Override
                public void onDone(String id) {
                    main.post(() -> finish(id, null));
                }

                @Override
                public void onError(String id) {
                    main.post(() -> finish(id, FAILED));
                }

                @Override
                public void onStop(String id, boolean interrupted) {
                    main.post(() -> finish(id, null));
                }
            });
        }
        playPending();
    }

    private void playPending() {
        String text = pendingText;
        if (text == null) return;
        pendingText = null;
        if (ready && offlineVoice == null) {
            Set<Voice> voices = engine.getVoices();
            if (voices != null) {
                offlineVoice = voices.stream()
                        .filter(DeviceSpeech::isOfflineMandarin)
                        .max(Comparator.comparing((Voice voice) -> "CN".equals(voice.getLocale().getCountry()))
                                .thenComparingInt(Voice::getQuality))
                        .orElse(null);
            }
        }
        if (offlineVoice == null || engine.setVoice(offlineVoice) != TextToSpeech.SUCCESS) {
            offlineVoice = null;
            finish(utteranceId, MISSING_VOICE);
            return;
        }
        onPlayback.run();
        if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) != TextToSpeech.SUCCESS) {
            finish(utteranceId, FAILED);
        }
    }

    String enginePackage() {
        return engine == null ? null : engine.getDefaultEngine();
    }

    private static boolean isOfflineMandarin(Voice voice) {
        Locale locale = voice.getLocale();
        String language = locale.getLanguage();
        boolean chinese = "zh".equals(language) || "cmn".equals(language)
                || "zho".equals(language) || "chi".equals(language);
        boolean otherRegion = "Hant".equals(locale.getScript())
                || "HK".equals(locale.getCountry()) || "MO".equals(locale.getCountry());
        Set<String> features = voice.getFeatures();
        boolean notInstalled = features != null
                && features.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);
        return chinese && !otherRegion && !voice.isNetworkConnectionRequired() && !notInstalled;
    }

    private void finish(String id, String error) {
        if (id == null || !id.equals(utteranceId)) return;
        Consumer<String> finished = onFinished;
        clearPending();
        finished.accept(error);
    }

    private void clearPending() {
        utteranceId = null;
        pendingText = null;
        onPlayback = null;
        onFinished = null;
    }

    void stop() {
        clearPending();
        if (engine != null && ready) engine.stop();
    }

    void close() {
        stop();
        if (engine != null) engine.shutdown();
        engine = null;
    }
}
