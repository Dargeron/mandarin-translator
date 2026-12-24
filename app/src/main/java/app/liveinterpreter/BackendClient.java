package app.liveinterpreter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Talks to the user's own Worker. All calls block. */
final class BackendClient {
    /** The Worker accepts at most 9 s of 16 kHz mono PCM plus the WAV header. */
    static final int MAX_WAV_BYTES = 16_000 * 2 * 9 + 44;
    static final int ONSET_BYTES = 3_200;

    final boolean cloudflareWhisper;
    boolean supportsGemma;
    boolean supportsOpenAI = true;
    private final String endpoint;
    private final String token;

    BackendClient(String endpoint, String token, boolean cloudflareWhisper) {
        this.endpoint = normalizedEndpoint(endpoint);
        if (token.startsWith("sk-")) {
            throw new IllegalArgumentException("Only enter the app access code. Store API keys in your Worker.");
        }
        if (token.length() < 24 || token.length() > 256 || !token.matches("[!-~]+")) {
            throw new IllegalArgumentException("Enter your app access code (at least 24 characters).");
        }
        this.token = token;
        this.cloudflareWhisper = cloudflareWhisper;
    }

    boolean sameServer(BackendClient other) {
        return other != null && endpoint.equals(other.endpoint) && token.equals(other.token);
    }

    static String normalizedEndpoint(String address) {
        try {
            URI uri = new URI(address.trim());
            String host = uri.getHost();
            boolean local = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host);
            boolean allowed = "https".equalsIgnoreCase(uri.getScheme())
                    || (local && "http".equalsIgnoreCase(uri.getScheme()));
            if (host == null || !allowed || uri.getUserInfo() != null
                    || uri.getQuery() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException();
            }
            return uri.toASCIIString().replaceFirst("/+$", "");
        } catch (Exception e) {
            throw new IllegalArgumentException("Enter the full HTTPS address of your backend.");
        }
    }

    void check() throws IOException, JSONException {
        JSONObject health = requestJson("/health", null, null);
        if (health.optInt("version") != 1) {
            throw new IOException("This address didn’t return a Live Interpreter backend.");
        }
        supportsGemma = health.optBoolean("gemma", false);
        supportsOpenAI = health.optBoolean("openai", true);
        if (cloudflareWhisper && !health.optBoolean("cloudflareWhisper")) {
            throw new IOException("This backend doesn’t support Cloudflare Whisper. Select OpenAI or update the backend.");
        }
    }

    JSONObject transcribe(byte[] wav) throws IOException, JSONException {
        return requestJson(cloudflareWhisper ? "/transcribe-whisper" : "/transcribe", "audio/wav", wav);
    }

    JSONObject retryMandarin(byte[] wav) throws IOException, JSONException {
        if (!cloudflareWhisper) throw new IOException("Requires Whisper.");
        return requestJson("/transcribe-whisper?language=zh", "audio/wav", padOnset(wav));
    }

    /** Adds up to 0.1 s of silence before the speech, within the Worker's size limit. */
    static byte[] padOnset(byte[] wav) {
        int added = Math.min(ONSET_BYTES, MAX_WAV_BYTES - wav.length);
        if (added <= 0 || wav.length < 44) return wav;
        byte[] padded = new byte[wav.length + added];
        System.arraycopy(wav, 0, padded, 0, 44);
        System.arraycopy(wav, 44, padded, 44 + added, wav.length - 44);
        ByteBuffer header = ByteBuffer.wrap(padded).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(4, padded.length - 8);
        header.putInt(40, padded.length - 44);
        return padded;
    }

    JSONObject translate(String transcript, String hint, List<String> previous) throws IOException, JSONException {
        return requestJson("/translate", "application/json", jsonBytes(new JSONObject()
                .put("transcript", transcript)
                .put("hint", hint)
                .put("previous", new JSONArray(previous))));
    }

    JSONObject gemma(String transcript, String source, List<String> previous) throws IOException, JSONException {
        return requestJson("/translate-gemma", "application/json", jsonBytes(new JSONObject()
                .put("transcript", transcript)
                .put("sourceLanguage", source)
                .put("previous", new JSONArray(previous))));
    }

    byte[] speak(String text) throws IOException, JSONException {
        return request("/speak", "application/json", jsonBytes(new JSONObject().put("text", text)), 2_000_000);
    }

    private static byte[] jsonBytes(JSONObject json) {
        return json.toString().getBytes(StandardCharsets.UTF_8);
    }

    private JSONObject requestJson(String path, String type, byte[] body) throws IOException, JSONException {
        return new JSONObject(new String(request(path, type, body, 60_000), StandardCharsets.UTF_8));
    }

    private byte[] request(String path, String type, byte[] body, int limit) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(endpoint + path).toURL().openConnection();
        try {
            connection.setConnectTimeout(6_000);
            connection.setReadTimeout(21_000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setFixedLengthStreamingMode(body.length);
                connection.setRequestProperty("Content-Type", type);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(body);
                }
            }
            int status = connection.getResponseCode();
            if (status != 200) {
                String message = "Backend request failed (HTTP " + status + ").";
                try (InputStream error = connection.getErrorStream()) {
                    if (error != null) {
                        message = new JSONObject(new String(read(error, 8_192), StandardCharsets.UTF_8))
                                .optString("error", message);
                    }
                } catch (IOException | JSONException ignored) {
                    // Keep the status message.
                }
                throw new IOException(message);
            }
            try (InputStream in = connection.getInputStream()) {
                return read(in, limit);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[4_096];
        for (int count; (count = in.read(chunk)) != -1; ) {
            if (out.size() + count > limit) throw new IOException("The backend response was too large.");
            out.write(chunk, 0, count);
        }
        return out.toByteArray();
    }
}
