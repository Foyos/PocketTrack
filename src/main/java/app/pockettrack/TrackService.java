package app.pockettrack;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

public final class TrackService extends Service implements SensorEventListener {
    static final String STOP = "app.pockettrack.STOP";
    static final long COUNTDOWN_MS = 5000;
    private static final String CHANNEL = "route_recording";
    private static final long SAMPLE_WINDOW_NS = 1_000_000_000L;

    static long startedMs;
    static String error;
    private final float[] rotation = new float[9];
    private TrackStore store;
    private SensorManager sensors;
    private PowerManager.WakeLock wakeLock;
    private WalkingTrack track;
    private long routeId;
    private long readyNs;
    private long lastRotationNs;
    private long lastAccelerationNs;
    private long largestGapNs;

    static Sensor rotationSensor(SensorManager sensors) {
        Sensor gameRotation = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
        return gameRotation != null ? gameRotation : sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            finish(true);
            return START_NOT_STICKY;
        }
        if (startedMs != 0) return START_NOT_STICKY;
        error = null;
        try {
            startForeground(1, notification());
            sensors = getSystemService(SensorManager.class);
            Sensor accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            Sensor orientation = rotationSensor(sensors);
            if (accelerometer == null || orientation == null
                    || !sensors.registerListener(this, accelerometer, 20_000, 0)
                    || !sensors.registerListener(this, orientation, 20_000, 0)) {
                error = "无法启动运动传感器";
                finish(false);
                return START_NOT_STICKY;
            }
            PowerManager power = getSystemService(PowerManager.class);
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PocketTrack:Recording");
            wakeLock.acquire();
            double stride = Math.max(0.25, Math.min(1.20, intent.getIntExtra("strideCm", 70) / 100.0));
            store = new TrackStore(this);
            routeId = store.start(stride);
            startedMs = SystemClock.elapsedRealtime();
            readyNs = SystemClock.elapsedRealtimeNanos() + COUNTDOWN_MS * 1_000_000L;
            track = new WalkingTrack(stride, (x, y, time) ->
                    store.append(routeId, x, y, Math.max(0, time / 1_000_000L - startedMs)));
        } catch (RuntimeException failure) {
            Log.e("PocketTrack", "Could not start recording", failure);
            error = "录制启动失败";
            finish(false);
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "轨迹录制",
                NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, TrackService.class)
                .setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.notification_icon)
                .setContentTitle("正在记录水平轨迹")
                .setContentText("点按返回口袋轨迹")
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "停止", stop).build())
                .setOngoing(true)
                .build();
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (track == null || event.timestamp < readyNs) return;
        float[] values = event.values;
        long time = event.timestamp;
        try {
            if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
                largestGapNs = Math.max(largestGapNs, time - Math.max(readyNs, lastAccelerationNs));
                lastAccelerationNs = Math.max(time, lastAccelerationNs);
                double magnitude = Math.sqrt(values[0] * values[0] + values[1] * values[1]
                        + values[2] * values[2]);
                track.acceleration(magnitude, time);
            } else {
                largestGapNs = Math.max(largestGapNs, time - Math.max(readyNs, lastRotationNs));
                lastRotationNs = Math.max(time, lastRotationNs);
                SensorManager.getRotationMatrixFromVector(rotation, values);
                track.rotate(rotation, time);
            }
        } catch (RuntimeException failure) {
            Log.e("PocketTrack", "Recording was interrupted", failure);
            error = "采样或保存失败，已停止录制";
            finish(false);
        }
    }

    static boolean missingSamples(long gapMs) {
        return gapMs >= SAMPLE_WINDOW_NS / 1_000_000L;
    }

    private void finish(boolean completed) {
        saveAndRelease(completed);
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void saveAndRelease(boolean completed) {
        if (sensors != null) sensors.unregisterListener(this);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (store != null) {
            try {
                if (routeId != 0) {
                    long now = SystemClock.elapsedRealtimeNanos();
                    long gap = Math.max(largestGapNs,
                            now - Math.max(readyNs, Math.min(lastAccelerationNs, lastRotationNs)));
                    store.finish(routeId, SystemClock.elapsedRealtime() - startedMs,
                            gap / 1_000_000L, completed);
                }
            } catch (RuntimeException failure) {
                Log.e("PocketTrack", "Could not finalize recording", failure);
                error = "结束记录时保存失败，已保留此前写入的轨迹";
            } finally {
                store.close();
                store = null;
            }
        }
        routeId = 0;
        track = null;
        lastAccelerationNs = 0;
        lastRotationNs = 0;
        largestGapNs = 0;
        startedMs = 0;
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        saveAndRelease(false);
        super.onDestroy();
    }
}
