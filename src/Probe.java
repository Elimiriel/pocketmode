package dev.hcy.quietpocket;

import android.hardware.*;
import android.os.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// One listener per burst. Only the sensor thread completes or unregisters a probe.
final class Probe implements SensorEventListener, Runnable {
    private static final int TIMEOUT_MS = 300;
    private final SensorManager sensors;
    private final Sensor proximity;
    private final Handler worker;
    private final PowerManager power;
    private final CountDownLatch done = new CountDownLatch(1);
    private PowerManager.WakeLock lock;
    private boolean registered;
    private final java.util.List<Runnable> callbacks = new java.util.ArrayList<>();

    void whenReady(final Runnable callback) {
        worker.post(new Runnable() {
            public void run() {
                if (done.getCount() == 0) callback.run();
                else callbacks.add(callback);
            }
        });
    }
    private volatile boolean far;
    private volatile long finished;
    private final long start = SystemClock.elapsedRealtime();

    Probe(SensorManager sensors, Sensor proximity, Handler worker, PowerManager power) {
        this.sensors = sensors;
        this.proximity = proximity;
        this.worker = worker;
        this.power = power;
    }

    void begin() {
        worker.post(new Runnable() {
            public void run() {
                try {
                    lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "QuietPocket:probe");
                    lock.acquire(TIMEOUT_MS + 100);
                    registered = sensors.registerListener(Probe.this, proximity,
                            SensorManager.SENSOR_DELAY_NORMAL, worker);
                    if (registered) worker.postDelayed(Probe.this, TIMEOUT_MS);
                    else finish(false);
                } catch (RuntimeException e) {
                    android.util.Log.e("QuietPocket", "Probe failed", e);
                    finish(false);
                }
            }
        });
    }

    boolean reusable() {
        long now = SystemClock.elapsedRealtime();
        long completed = finished;
        return completed == 0 ? now - start < TIMEOUT_MS : now - completed < 80;
    }

    boolean awaitFar(int millis) {
        try {
            return done.await(millis, TimeUnit.MILLISECONDS) && far;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override public void onSensorChanged(SensorEvent event) {
        float distance = event.values[0];
        finish(distance >= Math.min(5f, proximity.getMaximumRange()));
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    @Override public void run() { finish(false); }

    private void finish(boolean clear) {
        if (done.getCount() == 0) return;
        worker.removeCallbacks(this);
        far = clear && SystemClock.elapsedRealtime() - start <= TIMEOUT_MS;
        finished = SystemClock.elapsedRealtime();
        done.countDown();
        try {
            if (registered) sensors.unregisterListener(this);
        } catch (RuntimeException e) {
            android.util.Log.e("QuietPocket", "Probe failed", e);
        } finally {
            try {
                for (Runnable callback : callbacks) callback.run();
                callbacks.clear();
            } finally {
                try {
                    if (lock != null && lock.isHeld()) lock.release();
                } catch (RuntimeException e) { android.util.Log.e("QuietPocket", "Probe failed", e); }
            }
        }
    }
}
