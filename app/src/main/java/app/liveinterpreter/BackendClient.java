package app.liveinterpreter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateException;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.SSLPeerUnverifiedException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Talks to the user's own Worker. All calls block.
 *
 * <p>Connections stay open between requests: a new TLS connection costs two or three round trips,
 * and every caption needs two requests.
 */
final class BackendClient {
    /** An answer other than 200. The message is meant for the user. */
    static final class Refused extends IOException {
        final int status;

        Refused(int status, String message) {
            super(message);
            this.status = status;
        }

        /** The Worker says that today's Workers AI allowance is used up. */
        boolean allowanceUsedUp() {
            return status == 429 && String.valueOf(getMessage()).contains("allowance");
        }
    }

    interface Call<T> {
        T run() throws IOException, JSONException;
    }

    /** Lets a caller give up on a request that is being repeated, and learn that it is waiting. */
    interface Watch {
        boolean cancelled();

        void offline();
    }

    private static final long[] SERVER_PAUSES = {500, 1_500};
    private static final long[] OFFLINE_PAUSES = {300, 1_000, 2_000, 4_000, 8_000};
    /** How long a request waits for the network to come back. */
    static final long PATIENCE = 90_000;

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
            throw new IllegalArgumentException("That is an OpenAI key. Enter the app access code here, and keep API keys in your Worker.");
        }
        if (token.length() < 24 || token.length() > 256 || !token.matches("[!-~]+")) {
            throw new IllegalArgumentException("Enter the app access code. It has at least 24 characters.");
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
            throw new IllegalArgumentException("Enter the full address of your Worker, starting with https://");
        }
    }

    void check() throws IOException, JSONException {
        JSONObject health = requestJson("/health", null, null);
        if (health.optInt("version") != 1) {
            throw new IOException("There is no Live Interpreter Worker at this address.");
        }
        supportsGemma = health.optBoolean("gemma", false);
        supportsOpenAI = health.optBoolean("openai", true);
        if (cloudflareWhisper && !health.optBoolean("cloudflareWhisper")) {
            throw new IOException("This Worker has no Workers AI binding, so it can’t run Whisper. Add the binding, or choose OpenAI.");
        }
    }

    /** Opens a connection ahead of the first phrase. Failure doesn't matter here. */
    void warmUp() {
        try {
            request("/health", null, null, 60_000);
        } catch (IOException e) {
            // The first real request will report it.
        }
    }

    /**
     * Repeats a request that failed for a passing reason: busy server, broken connection, or no
     * network at all, for up to {@link #PATIENCE}. Every request here is safe to repeat.
     */
    static <T> T persist(Watch watch, Call<T> call) throws IOException, JSONException {
        long started = System.nanoTime();
        int refusals = 0;
        int timeouts = 0;
        int breaks = 0;
        for (;;) {
            long pause;
            try {
                return call.run();
            } catch (Refused e) {
                boolean passing = e.status == 502 || e.status == 503 || e.status == 504
                        || e.status == 429 && !e.allowanceUsedUp();
                if (!passing || refusals == SERVER_PAUSES.length) throw e;
                pause = SERVER_PAUSES[refusals++];
            } catch (IOException e) {
                if (untrusted(e)) throw e;
                boolean slowAnswer = e instanceof SocketTimeoutException
                        && !String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT).contains("connect");
                if (slowAnswer) {
                    if (timeouts++ == 1) throw e;
                    if (watch.cancelled()) throw e;
                    continue;
                }
                // An idle connection that the network dropped fails once and works at once after that.
                pause = breaks == 0 ? 0 : OFFLINE_PAUSES[Math.min(breaks - 1, OFFLINE_PAUSES.length - 1)];
                breaks++;
                if (breaks > 1) watch.offline();
                if ((System.nanoTime() - started) / 1_000_000 + pause > PATIENCE) throw e;
            }
            try {
                Thread.sleep(pause);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted");
            }
            if (watch.cancelled()) throw new IOException("Cancelled");
        }
    }

    /** A bad certificate stays bad. A handshake that merely broke off is worth another try. */
    private static boolean untrusted(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof CertificateException || cause instanceof SSLPeerUnverifiedException) return true;
        }
        return false;
    }

    JSONObject transcribe(byte[] wav) throws IOException, JSONException {
        return requestJson(cloudflareWhisper ? "/transcribe-whisper" : "/transcribe", "audio/wav", wav);
    }

    /** Tells Whisper which language it is, after it guessed a wrong one. */
    JSONObject retry(byte[] wav, String language) throws IOException, JSONException {
        return requestJson("/transcribe-whisper?language=" + language, "audio/wav", padOnset(wav));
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
        boolean reusable = false;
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
                String message = "The Worker answered with an error (HTTP " + status + ").";
                try (InputStream error = connection.getErrorStream()) {
                    if (error != null) {
                        message = new JSONObject(new String(read(error, 8_192), StandardCharsets.UTF_8))
                                .optString("error", message);
                    }
                } catch (IOException | JSONException ignored) {
                    // Keep the status message.
                }
                reusable = true;
                throw new Refused(status, message);
            }
            try (InputStream in = connection.getInputStream()) {
                byte[] answer = read(in, limit);
                reusable = true;
                return answer;
            }
        } finally {
            // Reading to the end hands the connection back for the next request.
            if (!reusable) connection.disconnect();
        }
    }

    private static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[4_096];
        for (int count; (count = in.read(chunk)) != -1; ) {
            if (out.size() + count > limit) throw new IOException("The Worker’s answer was too large.");
            out.write(chunk, 0, count);
        }
        return out.toByteArray();
    }
}
