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
    private static final String CHECK = "dev.hcy.quietpocket.CHECK_PROXIMITY";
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
    private boolean listeningSuppressed; // main thread only
    private volatile int generation;
    private volatile Probe last;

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
            if (gate != null && gate.covered()) return false;
            return chain.proceed();
        });
        Class<?> callback = loader.loadClass(monitor.getName() + "$10");
        Method acquired = callback.getDeclaredMethod("onAuthenticationAcquired", int.class);
        Method authenticated = monitor.getDeclaredMethod("onFingerprintAuthenticated", int.class, boolean.class);
        api.hook(acquired).intercept(chain -> {
            PocketGate gate = active();
            if (gate != null && !gate.covered()) gate.sample(false);
            return chain.proceed();
        });
        XposedInterface.Hooker checkResult = chain -> {
            PocketGate gate = active();
            if (gate != null && !gate.allowFingerprintResult()) {
                // A rejected success can leave the stock listener stopped.
                // Re-evaluate after the caller finishes its running-state cleanup.
                gate.main.post(gate::refresh);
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
        if (update != null) {
            // Only the system can request this check. A broadcast alone never
            // authorizes a gesture or changes the fingerprint verdict.
            try {
                context.registerReceiver(new BroadcastReceiver() {
                    @Override public void onReceive(Context ctx, Intent intent) {
                        if (CHECK.equals(intent.getAction()) && active() == PocketGate.this && !covered())
                            sample(false);
                    }
                }, new IntentFilter(CHECK), "android.permission.STATUS_BAR_SERVICE", main,
                        Build.VERSION.SDK_INT >= 33 ? Context.RECEIVER_EXPORTED : 0);
            } catch (RuntimeException e) { module.report(e); }
        }
        module.log(4, "QuietPocket", "ready " + owner.getClass().getName());
    }

    private synchronized void sync() {
        generation++;
        if (last != null) last.cancel();
        last = null;
        try {
            enabled = Settings.System.getInt(context.getContentResolver(), OPTION, 1) != 0;
        } catch (RuntimeException e) {
            enabled = false;
            module.report(e);
        }
        if (listeningSuppressed) refresh();
    }

    private boolean covered() {
        Probe current = last;
        return current != null && current.covered();
    }

    private boolean allowFingerprintResult() {
        if (covered()) return false;
        int epoch = generation;
        Probe probe = sample(true);
        return probe != null && probe.awaitFar(120) && epoch == generation && !covered();
    }

    private synchronized Probe sample(boolean allowRecentFar) {
        // sync() may have invalidated the request while the input thread waited.
        if (active() != this) return null;
        if (last == null || !last.reusable(allowRecentFar)) {
            final int epoch = generation;
            last = new Probe(sensors, proximity, worker, power, () -> main.post(() -> {
                if (epoch != generation) return;
                if (update != null) {
                    refresh();
                } else if (covered() && active() == this) {
                    // The screen-off wake key can arrive only in system_server.
                    // Ask SystemUI to confirm NEAR using its own sensor listener.
                    try {
                        context.sendBroadcast(new Intent(CHECK).setPackage("com.android.systemui")
                                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY));
                    } catch (RuntimeException e) { module.report(e); }
                }
            }));
            last.begin();
        }
        return last;
    }

    private void defer(final Method method, final Object target, final Object[] args) {
        if (covered()) return;
        final int epoch = generation;
        final long time = SystemClock.elapsedRealtime();
        final Probe probe = sample(false);
        if (probe == null) return;
        probe.whenReady(new Runnable() {
            public void run() {
                if (!probe.awaitFar(0)) return;
                main.post(new Runnable() {
                    public void run() {
                        if (generation != epoch || covered() || active() != PocketGate.this ||
                                SystemClock.elapsedRealtime() - time > 400) return;
                        try {
                            module.getInvoker(method).setType(XposedInterface.Invoker.Type.ORIGIN).invoke(target, args);
                        } catch (Throwable e) { module.report(e); }
                    }
                });
            }
        });
    }

    private void refresh() {
        if (update == null) return;
        listeningSuppressed = active() == this && covered();
        try {
            update.invoke(owner, 2);
        } catch (Exception e) { module.report(e); }
    }
}
