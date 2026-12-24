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
import android.os.IBinder;
import android.os.PowerManager;

/** Keeps the microphone alive with the screen off. {@link LiveApp} owns the capture itself. */
public final class ListeningService extends Service {
    static final String CHANNEL = "live_microphone";
    static final int NOTICE = 143;
    static final String START = "live.start";
    static final String STOP = "live.stop";

    private LiveApp app;
    private PowerManager.WakeLock cpu;
    private boolean owns;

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
        if (intent != null && STOP.equals(intent.getAction())) {
            if (owns) app.stop(); else stopSelf();
            return START_NOT_STICKY;
        }
        if (owns) return START_NOT_STICKY;
        if (intent == null || !START.equals(intent.getAction()) || !app.starting
                || intent.getIntExtra("generation", -1) != app.generation) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        try {
            NotificationManager notices = getSystemService(NotificationManager.class);
            notices.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Live microphone", NotificationManager.IMPORTANCE_LOW));
            if (!notices.areNotificationsEnabled()
                    || notices.getNotificationChannel(CHANNEL).getImportance() == NotificationManager.IMPORTANCE_NONE) {
                throw new IllegalStateException("Recording notification disabled");
            }
            Notification notice = notification();
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(NOTICE, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(NOTICE, notice);
            }
            cpu = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LiveInterpreter:Listening");
            cpu.setReferenceCounted(false);
            cpu.acquire();
            owns = true;
            app.serviceFinished = this::finish;
            app.beginCapture();
            app.changed();
        } catch (RuntimeException e) {
            finish();
            app.startupFailed();
        }
        return START_NOT_STICKY;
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
                .setContentTitle("Live Interpreter is listening")
                .setContentText("Microphone on · Tap to return to the conversation")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(new Notification.Action.Builder((Icon) null, "Stop", stop).build());
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    private void release() {
        if (cpu != null && cpu.isHeld()) cpu.release();
        cpu = null;
        if (owns) app.serviceFinished = null;
        owns = false;
        stopForeground(STOP_FOREGROUND_REMOVE);
    }

    private void finish() {
        release();
        stopSelf();
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (owns) app.stop(); else stopSelf();
    }

    @Override
    public void onDestroy() {
        boolean owned = owns;
        release();
        if (owned && app.inService) app.stop();
        super.onDestroy();
    }
}
