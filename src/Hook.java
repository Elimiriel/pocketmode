package dev.hcy.quietpocket;

import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;

public final class Hook extends XposedModule {
    private static final String SONY = "com.sonymobile.pocketmode2";

    @Override public void onSystemServerStarting(SystemServerStartingParam param) {
        try {
            PocketGate.install(this, param.getClassLoader(), true);
        } catch (Throwable e) { report(e); }
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!param.isFirstPackage()) return;
        try {
            if ("com.android.systemui".equals(param.getPackageName())) {
                PocketGate.install(this, param.getClassLoader(), false);
            } else if (SONY.equals(param.getPackageName())) {
                installSony(param.getClassLoader());
            }
        } catch (Throwable e) { report(e); }
    }

    private void installSony(ClassLoader loader) throws Exception {
        Class<?> service = loader.loadClass(SONY + ".PocketModeService");
        Method show = service.getDeclaredMethod("startPocketModeTouchBlockerActivity");
        Method sleep = service.getDeclaredMethod("goToSleep");
        if (show.getReturnType() != void.class || sleep.getReturnType() != void.class) return;
        sleep.setAccessible(true);
        hook(show).intercept(chain -> {
            try {
                sleep.invoke(chain.getThisObject());
            } catch (Exception e) {
                report(e);
                return chain.proceed();
            }
            return null;
        });
        log(4, "QuietPocket", "Sony hook installed");
    }

    void report(Throwable e) { log(6, "QuietPocket", "Module error", e); }
}
