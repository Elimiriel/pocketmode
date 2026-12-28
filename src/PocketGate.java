package dev.hcy.quietpocket;

import android.content.*;
import android.database.ContentObserver;
import android.hardware.*;
import android.os.*;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.KeyEvent;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.*;

final class PocketGate {
    private static final String OPTION = "somc.pocketmode_enabled";
    private static volatile PocketGate instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final Object owner;
    private final Method update;
    private final SensorManager sensors;
    private final Sensor proximity;
    private final PowerManager power;
    private final Handler worker;
    private volatile boolean enabled;
    private volatile boolean paused;
    private volatile int generation;
    private Probe last;

    private static Hook module;

    static void install(Hook api, ClassLoader loader, boolean server) throws Exception {
        module = api;
        if (server) {
            Class<?> policy = loader.loadClass("com.android.server.policy.PhoneWindowManager");
            Method wake = policy.getDeclaredMethod("wakeUpFromWakeKey", KeyEvent.class);
            api.hook(wake).intercept(chain -> {
                KeyEvent key = (KeyEvent) chain.getArgs().get(0);
                if (key.getKeyCode() != KeyEvent.KEYCODE_WAKEUP) return chain.proceed();
                PocketGate gate = active();
                if (gate == null) return chain.proceed();
                InputDevice device = key.getDevice();
                if (device == null || !"lxs_ts_finger".equals(device.getName())) return chain.proceed();
                if (key.getAction() == KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0)
                    gate.defer(wake, chain.getThisObject(), new Object[]{new KeyEvent(key)});
                return null;
            });
            attach(policy, policy.getDeclaredMethod("systemReady"), null);
            return;
        }
        Class<?> monitor = loader.loadClass("com.android.keyguard.KeyguardUpdateMonitor");
        Method refresh = monitor.getDeclaredMethod("updateFingerprintListeningState", int.class);
        refresh.setAccessible(true);
        Class<?> taps = loader.loadClass("com.android.systemui.shade.PulsingGestureListener");
        final Method doubleTap = taps.getDeclaredMethod("onDoubleTapEvent");
        Method listen = monitor.getDeclaredMethod("shouldListenForFingerprint", boolean.class);
        if (doubleTap.getReturnType() != boolean.class || listen.getReturnType() != boolean.class) return;
        api.hook(doubleTap).intercept(chain -> {
            PocketGate gate = active();
            if (gate == null) return chain.proceed();
            gate.defer(doubleTap, chain.getThisObject(), new Object[0]);
            return true;
        });
        api.hook(listen).intercept(chain -> {
            PocketGate gate = active();
            if (gate != null && gate.paused) return false;
            return chain.proceed();
        });
        Class<?> callback = loader.loadClass(monitor.getName() + "$10");
        Method acquired = callback.getDeclaredMethod("onAuthenticationAcquired", int.class);
        Method authenticated = monitor.getDeclaredMethod("onFingerprintAuthenticated", int.class, boolean.class);
        api.hook(acquired).intercept(chain -> {
            PocketGate gate = active();
            if (gate != null) gate.checkFinger();
            return chain.proceed();
        });
        XposedInterface.Hooker checkResult = chain -> {
            PocketGate gate = active();
            if (gate != null && (gate.paused || !gate.sample().awaitFar(120))) {
                gate.pauseFingerprint();
                return null;
            }
            return chain.proceed();
        };
        api.hook(authenticated).intercept(checkResult);
        api.hook(callback.getDeclaredMethod("onAuthenticationFailed")).intercept(checkResult);
        for (Constructor<?> constructor : monitor.getDeclaredConstructors()) {
            attach(monitor, constructor, refresh);
        }
    }

    private static void attach(Class<?> type, Executable member, Method refresh) throws Exception {
        Field field = type.getDeclaredField("mContext");
        field.setAccessible(true);
        module.hook(member).intercept(chain -> {
            Object result = chain.proceed();
            if (instance == null) {
                Object target = chain.getThisObject();
                Context context = (Context) field.get(target);
                if (context != null) {
                    PocketGate gate = new PocketGate(context, target, refresh);
                    instance = gate;
                    gate.main.post(() -> {
                        try { gate.start(); } catch (RuntimeException e) { module.report(e); }
                    });
                }
            }
            return result;
        });
    }

    private static PocketGate active() {
        PocketGate gate = instance;
        return gate != null && gate.enabled && !gate.power.isInteractive() ? gate : null;
    }

    private PocketGate(Context ctx, Object target, Method refresh) {
        HandlerThread thread = new HandlerThread("QuietPocket");
        thread.start();
        worker = new Handler(thread.getLooper());
        context = ctx;
        owner = target;
        update = refresh;
        power = ctx.getSystemService(PowerManager.class);
        sensors = ctx.getSystemService(SensorManager.class);
        proximity = sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY, true);
    }

    private void start() {
        if (proximity == null || power == null) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent intent) { sync(); }
        }, filter, null, main);
        context.getContentResolver().registerContentObserver(Settings.System.getUriFor(OPTION),
                false, new ContentObserver(main) {
                    @Override public void onChange(boolean selfChange) { sync(); }
                });
        sync();
        module.log(4, "QuietPocket", "ready " + owner.getClass().getName());
    }

    private synchronized void sync() {
        generation++;
        last = null;
        try {
            enabled = Settings.System.getInt(context.getContentResolver(), OPTION, 1) != 0;
        } catch (RuntimeException e) {
            enabled = false;
            module.report(e);
        }
        main.removeCallbacks(resume);
        if (paused) resume.run();
    }

    private synchronized Probe sample() {
        if (last == null || !last.reusable()) {
            last = new Probe(sensors, proximity, worker, power);
            last.begin();
        }
        return last;
    }

    private void defer(final Method method, final Object target, final Object[] args) {
        final int epoch = generation;
        final long time = SystemClock.elapsedRealtime();
        final Probe probe = sample();
        probe.whenReady(new Runnable() {
            public void run() {
                if (!probe.awaitFar(0)) return;
                main.post(new Runnable() {
                    public void run() {
                        if (generation != epoch || active() != PocketGate.this ||
                                SystemClock.elapsedRealtime() - time > 400) return;
                        try {
                            module.getInvoker(method).setType(XposedInterface.Invoker.Type.ORIGIN).invoke(target, args);
                        } catch (Throwable e) { module.report(e); }
                    }
                });
            }
        });
    }

    private void checkFinger() {
        if (paused) return;
        final int epoch = generation;
        final Probe probe = sample();
        probe.whenReady(new Runnable() {
            public void run() {
                if (probe.awaitFar(0)) return;
                main.post(new Runnable() {
                    public void run() {
                        if (epoch == generation && active() == PocketGate.this) pauseFingerprint();
                    }
                });
            }
        });
    }

    private final Runnable resume = new Runnable() {
        public void run() {
            paused = false;
            refresh();
        }
    };

    private void pauseFingerprint() {
        if (paused) return;
        paused = true;
        main.postDelayed(resume, 1500);
        main.post(new Runnable() {
            public void run() { if (paused) refresh(); }
        });
    }

    private void refresh() {
        try {
            update.invoke(owner, 2);
        } catch (Exception e) { module.report(e); }
    }
}
