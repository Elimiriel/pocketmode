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
    public WakeLock newWakeLock(int type, String tag) { return new WakeLock(); }
    public class WakeLock {
        public void acquire(long ms) { held = true; }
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
    public SensorEventListener current;
    public boolean registerListener(SensorEventListener l, Sensor s, int delay, Handler h) {
        if (available) current = l;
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
    public static void main(String[] args) {
        for (int value : new int[]{0, 5, -1, -2, -3}) {
            Handler worker = new Handler();
            PowerManager power = new PowerManager();
            SensorManager manager = new SensorManager();
            manager.available = value != -2;
            Probe p = new Probe(manager, new Sensor(), worker, power);
            assert manager.current == null && !power.held;
            p.begin();
            int[] calls = {0};
            p.whenReady(() -> { assert p.awaitFar(0) == (value == 5); calls[0]++; });
            if (value == -1) {
                SystemClock.now += 300;
                worker.timeout.run();
            } else if (manager.available) {
                if (value == -3) SystemClock.now += 301;
                SensorEvent e = new SensorEvent();
                e.values[0] = value == -3 ? 5 : value;
                manager.current.onSensorChanged(e);
            }
            assert manager.current == null && !power.held && worker.timeout == null;
            assert calls[0] == 1 && p.reusable();
            SystemClock.now += 81;
            assert !p.reusable();
        }
        System.out.println("PASS near, far, timeout, unavailable, late sample and cleanup");
    }
}
JAVA
mkdir -p "$t/android/util"
echo "package android.util; public class Log { public static int e(String tag,String msg,Throwable e){return 0;} }" > "$t/android/util/Log.java"
javac --release 8 -d "$t" src/Probe.java $(find "$t" -name '*.java')
java -ea -cp "$t" dev.hcy.quietpocket.Test
