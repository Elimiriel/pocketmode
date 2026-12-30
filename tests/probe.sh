#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
t=$(mktemp -d)
trap 'rm -rf "$t"' EXIT
mkdir -p "$t/android/"{hardware,os}
cat > "$t/android/os/SystemClock.java" <<'JAVA'
package android.os;
public class SystemClock {
    public static long now = 1000;
    public static long elapsedRealtime() { return now; }
}
JAVA
cat > "$t/android/os/Handler.java" <<'JAVA'
package android.os;
public class Handler {
    public Runnable timeout;
    public void post(Runnable r) { r.run(); }
    public void postDelayed(Runnable r, long ms) { assert ms == 300; timeout = r; }
    public void removeCallbacks(Runnable r) { if (timeout == r) timeout = null; }
}
JAVA
cat > "$t/android/os/PowerManager.java" <<'JAVA'
package android.os;
public class PowerManager {
    public static final int PARTIAL_WAKE_LOCK = 1;
    public boolean held;
    public int acquisitions;
    public WakeLock newWakeLock(int type, String tag) { return new WakeLock(); }
    public class WakeLock {
        public void acquire(long ms) { assert !held; held = true; acquisitions++; }
        public boolean isHeld() { return held; }
        public void release() { held = false; }
    }
}
JAVA
cat > "$t/android/hardware/SensorManager.java" <<'JAVA'
package android.hardware;
import android.os.Handler;
public class SensorManager {
    public static final int SENSOR_DELAY_NORMAL = 3;
    public boolean available = true;
    public int registrations;
    public SensorEventListener current;
    public boolean registerListener(SensorEventListener l, Sensor s, int delay, Handler h) {
        assert current == null; registrations++; if (available) current = l;
        return available;
    }
    public void unregisterListener(SensorEventListener l) { assert l == current; current = null; }
}
JAVA
echo 'package android.hardware; public class Sensor { public float getMaximumRange(){return 5f;} }' > "$t/android/hardware/Sensor.java"
echo 'package android.hardware; public class SensorEvent { public float[] values = new float[1]; }' > "$t/android/hardware/SensorEvent.java"
echo 'package android.hardware; public interface SensorEventListener { void onSensorChanged(SensorEvent e); void onAccuracyChanged(Sensor s,int i); }' > "$t/android/hardware/SensorEventListener.java"
cat > "$t/Test.java" <<'JAVA'
package dev.hcy.quietpocket;
import android.hardware.*;
import android.os.*;
public class Test {
    final Handler worker = new Handler();
    final PowerManager power = new PowerManager();
    final SensorManager manager = new SensorManager();
    int changes, calls;
    final Probe p = new Probe(manager, new Sensor(), worker, power, () -> changes++);

    void start() {
        assert manager.current == null && !power.held;
        p.begin();
        p.whenReady(() -> calls++);
    }
    void emit(float distance) {
        SensorEvent event = new SensorEvent();
        event.values[0] = distance;
        p.onSensorChanged(event);
    }
    void clean() {
        assert manager.current == null && !power.held && worker.timeout == null;
        assert calls == 1 && !p.covered();
    }
    void pocket() {
        start();
        assert p.reusable(false) && !p.awaitFar(0);
        emit(0);
        assert p.covered() && changes == 1 && calls == 1;
        assert !power.held && worker.timeout == null;
        for (int i = 0; i < 100; i++) {
            SystemClock.now += 2000;
            assert p.reusable(false) && !p.awaitFar(0);
            emit(0);
            assert manager.current == p && p.covered() && changes == 1;
        }
        assert manager.registrations == 1 && power.acquisitions == 1;
        emit(5);
        clean();
        assert changes == 2 && !p.awaitFar(0) && !p.reusable(true);
        emit(0);
        assert changes == 2 && !p.covered();
    }
    void cancel(boolean alreadyCovered) {
        start();
        if (alreadyCovered) emit(0);
        p.cancel();
        p.cancel();
        emit(0);
        emit(5);
        clean();
        assert !p.reusable(true) && !p.awaitFar(0);
    }
    void once(int value) {
        manager.available = value != -2;
        start();
        if (value == -1) {
            emit(Float.NaN);
            emit(-1);
            SystemClock.now += 300;
            worker.timeout.run();
            emit(0);
        } else if (manager.available) {
            if (value < -2) SystemClock.now += 301;
            emit(value == -4 ? 0 : 5);
        }
        clean();
        assert changes == 0 && p.awaitFar(0) == (value == 5);
        assert p.reusable(true) == (value == 5) && !p.reusable(false);
        SystemClock.now += 81;
        assert !p.reusable(true);
    }
    public static void main(String[] args) {
        new Test().pocket();
        new Test().cancel(true);
        new Test().cancel(false);
        for (int value : new int[]{5, -1, -2, -3, -4}) new Test().once(value);
        System.out.println("PASS NEAR hold without CPU lock, FAR release, no replay, cancellation, timeout and failure");
    }
}
JAVA
mkdir -p "$t/android/util"
echo "package android.util; public class Log { public static int e(String tag,String msg,Throwable e){return 0;} }" > "$t/android/util/Log.java"
javac --release 8 -d "$t" src/Probe.java $(find "$t" -name '*.java')
java -ea -cp "$t" dev.hcy.quietpocket.Test
