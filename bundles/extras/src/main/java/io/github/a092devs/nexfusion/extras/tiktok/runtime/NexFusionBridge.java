package io.github.a092devs.nexfusion.extras.tiktok.runtime;

import android.app.Application;

import java.lang.reflect.Member;
import java.util.ArrayDeque;
import java.util.Deque;

import io.github.a092devs.nexfusion.compat.XC_MethodHook;
import io.github.a092devs.nexfusion.compat.XposedBridge;

// Inspired by hik0w/TiktokPatchXposed (GPL-3.0).
// https://github.com/hik0w/TiktokPatchXposed
// Bridged to NexFusion Extras by a092devs, 2027.

public final class NexFusionBridge {
    private static volatile boolean loaded = false;

    private NexFusionBridge() {}

    public static synchronized void load(
            String packageName,
            String processName,
            ClassLoader classLoader,
            Application application
    ) {
        if (!Module.targets(packageName)) return;
        String proc = processName != null ? processName : packageName;
        boolean main = packageName.equals(proc);

        if (!loaded) {
            if (!Hooks.attach(new NexFusionBackend())) return;
            loaded = true;
            Module.load(packageName, proc, classLoader);
        }

        // In NexFusion, Application.attach(Context) has already completed before patch blocks run,
        // so trigger Module.ensureStarted() immediately with the live Application instance.
        if (application != null) {
            Module.ensureStarted(application, classLoader, main);
        }
    }

    private static final class NexFusionBackend implements Hooks.Backend {
        @Override
        public String framework() {
            return "NexFusion Extras";
        }

        @Override
        public void hook(Member target, Hooks.Hook hook) {
            // Use a per-hook ThreadLocal stack instead of XCallback.Param.setObjectExtra(),
            // because NexFusion's compat Bundle requires Serializable values.
            final ThreadLocal<Deque<Hooks.Call>> callStack = new ThreadLocal<Deque<Hooks.Call>>() {
                @Override
                protected Deque<Hooks.Call> initialValue() {
                    return new ArrayDeque<>(2);
                }
            };
            XposedBridge.hookMethod(target, new XC_MethodHook() {
                @Override
                public void beforeHookedMethod(MethodHookParam param) {
                    Hooks.Call call = new Hooks.Call(param.method, param.thisObject, param.args);
                    callStack.get().push(call);
                    Hooks.before(hook, call);
                    if (!call.returnEarly) return;
                    if (call.hasThrowable()) {
                        param.setThrowable(call.getThrowable());
                    } else {
                        param.setResult(call.getResult());
                    }
                }

                @Override
                public void afterHookedMethod(MethodHookParam param) {
                    Deque<Hooks.Call> stack = callStack.get();
                    Hooks.Call call = (stack != null && !stack.isEmpty())
                            ? stack.pop()
                            : new Hooks.Call(param.method, param.thisObject, param.args);
                    call.finish(param.getResult(), param.getThrowable());
                    Hooks.after(hook, call);
                    if (call.hasThrowable()) {
                        param.setThrowable(call.getThrowable());
                    } else {
                        param.setResult(call.getResult());
                    }
                }
            });
        }

        @Override
        public void log(String message) {
            XposedBridge.log("TikTok: " + message);
        }
    }
}
