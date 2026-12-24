package app.liveinterpreter;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/** Keeps the microphone alive with the screen off. {@link Microphone} owns the recording itself. */
public final class ListeningService extends Service {
    static final String CHANNEL = "live_microphone";
    static final int NOTICE = 143;
    static final String START = "live.start";
    static final String STOP = "live.stop";
    private static final long LOCK_TIME = 20 * 60_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable renewal = this::holdLock;
    private LiveApp app;
    private PowerManager.WakeLock lock;
    private boolean listening;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        app = (LiveApp) getApplication();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) {
            if (listening) app.microphone.stop(); else stopSelf();
        } else if (!listening) {
            if (START.equals(action) && app.microphone.awaits(intent.getIntExtra("session", -1))) begin(); else stopSelf(startId);
        }
        // After process death only the user may open the microphone again.
        return START_NOT_STICKY;
    }

    private void begin() {
        try {
            NotificationManager notices = getSystemService(NotificationManager.class);
            notices.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Live microphone", NotificationManager.IMPORTANCE_LOW));
            if (!notices.areNotificationsEnabled()
                    || notices.getNotificationChannel(CHANNEL).getImportance() == NotificationManager.IMPORTANCE_NONE) {
                // A microphone that nobody can see running isn't acceptable.
                throw new IllegalStateException("Notifications are off");
            }
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(NOTICE, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTICE, notification());
            }
        } catch (RuntimeException e) {
            finish();
            app.microphone.serviceFailed();
            return;
        }
        listening = true;
        lock = getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LiveInterpreter:Listening");
        lock.setReferenceCounted(false);
        holdLock();
        app.microphone.serviceReady(this);
    }

    /** The lock times out by itself if this service ever dies without releasing it. */
    private void holdLock() {
        if (!listening) return;
        lock.acquire(LOCK_TIME);
        main.postDelayed(renewal, LOCK_TIME / 2);
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, ListeningService.class).setAction(STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_mic)
                .setColor(getColor(R.color.jade))
                .setContentTitle("Listening")
                .setContentText("The microphone is on. Tap to open the conversation.")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setUsesChronometer(true)
                .setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder((Icon) null, "Stop", stop).build());
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    private void release() {
        listening = false;
        main.removeCallbacks(renewal);
        if (lock != null && lock.isHeld()) lock.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
    }

    void finish() {
        release();
        stopSelf();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Swiping the app away means stop.
        if (listening) app.microphone.stop(); else stopSelf();
    }

    @Override
    public void onDestroy() {
        boolean interrupted = listening;
        release();
        if (interrupted) app.microphone.serviceLost();
        super.onDestroy();
    }
}
