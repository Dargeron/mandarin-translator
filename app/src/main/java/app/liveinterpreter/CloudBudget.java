package app.liveinterpreter;

import android.content.SharedPreferences;

/** Estimates today's Workers AI usage from this installation, in Neurons. Resets at 00:00 UTC. */
final class CloudBudget {
    /** Above this estimate Gemma hands over to device translation, leaving the rest for Whisper. */
    static final double LIMIT = 8_000;
    private static final long DAY_MS = 86_400_000;

    private final SharedPreferences prefs;

    CloudBudget(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    private long day() {
        return System.currentTimeMillis() / DAY_MS;
    }

    synchronized double used() {
        return day() == prefs.getLong("cfDay", -1) ? prefs.getLong("cfMilli", 0) / 1000.0 : 0;
    }

    boolean reserveForSpeech() {
        return used() >= LIMIT;
    }

    private synchronized void add(double neurons) {
        prefs.edit()
                .putLong("cfDay", day())
                .putLong("cfMilli", Math.round((used() + neurons) * 1000))
                .apply();
    }

    /** Whisper costs 46.63 Neurons per audio minute; one minute of our PCM is 1,920,000 bytes. */
    void whisper(int wavBytes) {
        if (wavBytes > 44) add((wavBytes - 44) * 46.63 / 1_920_000);
    }

    void gemma(long inputTokens, long outputTokens) {
        add((inputTokens * 9091.0 + outputTokens * 27273.0) / 1_000_000);
    }
}
