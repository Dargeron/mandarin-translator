package app.liveinterpreter;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.Base64;
import android.view.View;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Locale;

/** Connects the Worker, and holds every choice that isn't needed in the middle of a conversation. */
public final class SettingsActivity extends Screen {
    private static final String DEPLOY =
            "https://deploy.workers.cloudflare.com/?url=https://github.com/Dargeron/mandarin-translator";
    private static final int[] ENGINES = {R.id.translator_device, R.id.translator_none, R.id.translator_luna, R.id.translator_gemma};
    private static final int[] PACES = {R.id.pace_quick, R.id.pace_conversation, R.id.pace_long};
    private static final int[] MICROPHONES = {R.id.microphone_auto, R.id.microphone_near, R.id.microphone_far};
    private static final int[] THEMES = {R.id.theme_system, R.id.theme_light, R.id.theme_dark};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable observer = this::refresh;
    private RadioGroup route;
    private EditText address;
    private EditText code;
    private RadioGroup transcriber;
    private RadioGroup translator;
    private TextView connect;
    private TextView message;
    private boolean checking;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        route = findViewById(R.id.route);
        address = findViewById(R.id.address);
        code = findViewById(R.id.code);
        transcriber = findViewById(R.id.transcriber);
        translator = findViewById(R.id.translator);
        connect = findViewById(R.id.connect);
        message = findViewById(R.id.message);
        if (state == null) {
            address.setText(app.prefs.endpoint());
            code.setText(app.prefs.accessCode());
            boolean fresh = app.backend == null;
            // Whisper and Gemma are the free choice, so they are where a new user starts.
            transcriber.check(fresh || app.prefs.whisper() ? R.id.transcriber_whisper : R.id.transcriber_openai);
            translator.check(ENGINES[fresh ? Prefs.GEMMA : app.prefs.engine()]);
            boolean halfway = app.prefs.setupDraft() != null;
            route.check(halfway ? R.id.route_new : R.id.route_existing);
            if (halfway) code.setText(app.prefs.setupDraft());
        }
        route.setOnCheckedChangeListener((group, id) -> refresh());
        findViewById(R.id.deploy).setOnClickListener(v -> deploy());
        findViewById(R.id.copy_code).setOnClickListener(v -> copyNewCode());
        findViewById(R.id.cloudflare_only).setOnClickListener(v -> {
            transcriber.check(R.id.transcriber_whisper);
            translator.check(R.id.translator_gemma);
        });
        connect.setOnClickListener(v -> connect());
        preferences();
    }

    @Override
    protected void onStart() {
        super.onStart();
        app.observe(observer);
        refresh();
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

    // Choices that apply at once

    private void preferences() {
        Switch keepListening = findViewById(R.id.keep_listening);
        keepListening.setChecked(app.prefs.keepListening());
        keepListening.setOnCheckedChangeListener((view, on) -> app.prefs.put("screenOff", on));
        choices(R.id.pace, PACES, app.prefs.pace(), choice -> app.prefs.put("pace", choice));
        choices(R.id.microphone, MICROPHONES, app.prefs.microphone(), app.microphone::setSensitivity);

        Switch aloud = findViewById(R.id.read_aloud);
        aloud.setChecked(app.prefs.readAloud());
        aloud.setOnCheckedChangeListener((view, on) -> {
            app.prefs.put("readAloud", on);
            if (!on) app.speaker.stop();
        });
        RadioGroup voice = findViewById(R.id.voice);
        voice.check(app.prefs.deviceVoice() ? R.id.voice_device : R.id.voice_cloud);
        voice.setOnCheckedChangeListener((group, id) -> app.prefs.put("tabletVoice", id == R.id.voice_device));
        findViewById(R.id.voice_setup).setOnClickListener(v -> VoiceHelp.show(this));

        choices(R.id.theme, THEMES, app.prefs.theme(), choice -> {
            app.prefs.put("theme", choice);
            recreate();
        });
        findViewById(R.id.billing).setOnClickListener(v -> browse("https://platform.openai.com/account/billing/overview"));
        TextView about = findViewById(R.id.about);
        about.setText("Version " + BuildConfig.VERSION_NAME
                + "\n\nThe pinyin is worked out on this device from CC-CEDICT, © MDBG, licensed under CC BY-SA 4.0, with word frequencies from jieba and readings from pypinyin. English is set in Literata and pinyin in a cut of Andika, both under the SIL Open Font License.");
        findViewById(R.id.licences).setOnClickListener(v -> showLicences());
    }

    private interface Chosen {
        void choose(int choice);
    }

    private void choices(int group, int[] ids, int current, Chosen chosen) {
        RadioGroup view = findViewById(group);
        view.check(ids[Math.min(current, ids.length - 1)]);
        view.setOnCheckedChangeListener((g, id) -> {
            for (int i = 0; i < ids.length; i++) if (ids[i] == id) chosen.choose(i);
        });
    }

    private void refresh() {
        boolean isNew = route.getCheckedRadioButtonId() == R.id.route_new;
        visible(findViewById(R.id.steps), isNew);
        visible(findViewById(R.id.moving), !isNew && app.backend == null);
        BackendClient backend = app.backend;
        TextView connected = findViewById(R.id.connected);
        if (backend == null) {
            connected.setText("Not connected. Live speech needs a Worker, a small server in your own Cloudflare account.");
        } else {
            connected.setText("Connected to " + URI.create(app.prefs.endpoint()).getHost() + ", which offers "
                    + offers(backend) + ".");
        }

        boolean busy = app.microphone.active() || app.conversation.unfinished() > 0;
        connect.setEnabled(!busy && !checking);
        connect.setText(checking ? "Checking" : backend == null ? "Connect" : "Check and save");
        if (busy && !checking) message.setText("Stop listening to change the connection.");
        else if (message.length() > 0 && message.getText().toString().startsWith("Stop listening")) message.setText("");
        RadioGroup pace = findViewById(R.id.pace);
        for (int i = 0; i < pace.getChildCount(); i++) pace.getChildAt(i).setEnabled(!app.microphone.active());
        RadioButton cloudVoice = findViewById(R.id.voice_cloud);
        cloudVoice.setEnabled(backend != null && backend.supportsOpenAI);

        String usage = String.format(Locale.US, "Cloudflare today: about %,.0f of 10,000 free Neurons, counted on this device only. The count starts again at 00:00 UTC. From %,.0f on, translation moves to the device, to leave the rest for Whisper.",
                app.budget.used(), CloudBudget.LIMIT);
        if (app.budget.lunaCalls() > 0) {
            usage += String.format(Locale.US, "\n\nLuna so far: %,d translations, about $%.4f, estimated from the length of the text. Transcription and speech from OpenAI aren’t included.",
                    app.budget.lunaCalls(), app.budget.lunaDollars());
        }
        ((TextView) findViewById(R.id.usage)).setText(usage);
        visible(findViewById(R.id.billing), backend != null && backend.supportsOpenAI);
    }

    private String offers(BackendClient backend) {
        if (!backend.supportsGemma) return backend.supportsOpenAI ? "OpenAI" : "Whisper";
        return backend.supportsOpenAI ? "Whisper, Gemma 4 and OpenAI" : "Whisper and Gemma 4";
    }

    // Setting up

    /** Creates the private code once, so that it survives leaving the app in the middle of the setup. */
    private String newCode() {
        String draft = app.prefs.setupDraft();
        if (draft == null) {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            draft = "li_" + Base64.encodeToString(random, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
            app.prefs.store.edit().putString("setupDraft", draft).apply();
        }
        code.setText(draft);
        return draft;
    }

    private void copyNewCode() {
        ClipData clip = ClipData.newPlainText("Private app code", newCode());
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
        clip.getDescription().setExtras(extras);
        getSystemService(ClipboardManager.class).setPrimaryClip(clip);
        app.toast("Code copied. Paste it into your Worker.");
    }

    private void deploy() {
        copyNewCode();
        address.setText("");
        transcriber.check(R.id.transcriber_whisper);
        translator.check(R.id.translator_gemma);
        browse(DEPLOY);
    }

    private void browse(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException e) {
            app.toast("There is no browser on this device. The address is " + url);
        }
    }

    private void connect() {
        String endpoint = address.getText().toString().trim();
        String access = code.getText().toString().trim();
        boolean whisper = transcriber.getCheckedRadioButtonId() == R.id.transcriber_whisper;
        int engine = Prefs.DEVICE;
        for (int i = 0; i < ENGINES.length; i++) if (ENGINES[i] == translator.getCheckedRadioButtonId()) engine = i;
        BackendClient client;
        try {
            client = new BackendClient(endpoint, access, whisper);
        } catch (IllegalArgumentException e) {
            message.setText(e.getMessage());
            return;
        }
        checking = true;
        message.setText("");
        refresh();
        int chosen = engine;
        new Thread(() -> {
            String problem = null;
            try {
                client.check();
                if (chosen == Prefs.GEMMA && !client.supportsGemma) {
                    problem = "This Worker can’t run Gemma. Update its code, or choose another translator. Nothing was changed.";
                } else if (!client.supportsOpenAI && (!whisper || chosen == Prefs.LUNA)) {
                    problem = "This Worker has no OpenAI key. Tap “Use Cloudflare for both”, then try again. Nothing was changed.";
                }
            } catch (Exception e) {
                problem = Errors.text(e);
            }
            String result = problem;
            main.post(() -> {
                checking = false;
                if (result == null && !app.microphone.active()) app.connect(client, endpoint, access, chosen);
                if (isDestroyed()) return;
                message.setText(result == null ? "Connected" : result);
                if (result == null) route.check(R.id.route_existing);
                refresh();
            });
        }, "connection check").start();
    }

    private void showLicences() {
        String text;
        try (InputStream in = getResources().openRawResource(R.raw.licences)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8_192];
            for (int n; (n = in.read(chunk)) != -1; ) out.write(chunk, 0, n);
            text = new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            text = "The licences couldn’t be read.";
        }
        new AlertDialog.Builder(this).setTitle("Licences").setMessage(text).setPositiveButton("Close", null).show();
    }
}
