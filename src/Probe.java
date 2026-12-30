package dev.hcy.quietpocket;

import android.hardware.*;
import android.os.*;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

// The worker owns the listener. The first verdict belongs only to the original
// input. Uncovering the sensor must never replay a previously blocked input.
final class Probe implements SensorEventListener, Runnable {
    private static final int TIMEOUT_MS = 300;
    private enum State { PENDING, FAR, COVERED, CLOSED }
    private volatile State state = State.PENDING;
    private final SensorManager sensors;
    private final Sensor proximity;
    private final Handler worker;
    private final PowerManager power;
    private final Runnable changed;
    private final CountDownLatch done = new CountDownLatch(1);
    private final ArrayList<Runnable> callbacks = new ArrayList<>();
    private final long start = SystemClock.elapsedRealtime();
    private volatile long finished;
    private PowerManager.WakeLock lock;
    private boolean registered;

    Probe(SensorManager sensors, Sensor proximity, Handler worker, PowerManager power,
          Runnable changed) {
        this.sensors = sensors;
        this.proximity = proximity;
        this.worker = worker;
        this.power = power;
        this.changed = changed;
    }

    void begin() {
        worker.post(() -> {
            if (state != State.PENDING) return;
            try {
                lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "QuietPocket:probe");
                lock.acquire(TIMEOUT_MS + 100);
                registered = sensors.registerListener(this, proximity,
                        SensorManager.SENSOR_DELAY_NORMAL, worker);
                if (registered) worker.postDelayed(this, TIMEOUT_MS);
                else complete(State.CLOSED);
            } catch (RuntimeException e) {
                android.util.Log.e("QuietPocket", "Probe failed", e);
                complete(State.CLOSED);
            }
        });
    }

    void whenReady(Runnable callback) {
        worker.post(() -> {
            if (state == State.PENDING) callbacks.add(callback);
            else callback.run();
        });
    }

    boolean covered() { return state == State.COVERED; }

    boolean reusable(boolean allowRecentFar) {
        State current = state;
        return current == State.PENDING || current == State.COVERED ||
                (allowRecentFar && current == State.FAR && SystemClock.elapsedRealtime() - finished < 80);
    }

    boolean awaitFar(int millis) {
        try {
            return done.await(millis, TimeUnit.MILLISECONDS) && state == State.FAR;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    @Override public void onSensorChanged(SensorEvent event) {
        float distance = event.values[0];
        if (!Float.isFinite(distance) || distance < 0) return;
        boolean far = distance >= Math.min(5f, proximity.getMaximumRange());
        if (state == State.COVERED) {
            if (far) {
                state = State.CLOSED;
                unregister();
                changed.run();
            }
        } else if (state == State.PENDING) {
            if (SystemClock.elapsedRealtime() - start > TIMEOUT_MS) complete(State.CLOSED);
            else complete(far ? State.FAR : State.COVERED);
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    @Override public void run() { complete(State.CLOSED); }

    void cancel() {
        worker.post(() -> {
            if (state == State.PENDING) complete(State.CLOSED);
            else {
                state = State.CLOSED;
                unregister();
            }
        });
    }

    private void unregister() {
        if (!registered) return;
        try {
            sensors.unregisterListener(this);
            registered = false;
        } catch (RuntimeException e) {
            android.util.Log.e("QuietPocket", "Sensor cleanup failed", e);
        }
    }

    private void complete(State result) {
        if (state != State.PENDING) return;
        worker.removeCallbacks(this);
        finished = SystemClock.elapsedRealtime();
        state = result;
        done.countDown();
        try {
            if (result == State.COVERED) changed.run();
            else unregister();
            for (Runnable callback : callbacks) callback.run();
            callbacks.clear();
        } finally {
            // The on-change wake-up sensor reports FAR without polling or a held CPU lock.
            try {
                if (lock != null && lock.isHeld()) lock.release();
            } catch (RuntimeException e) { android.util.Log.e("QuietPocket", "Probe failed", e); }
            lock = null;
        }
    }
}
