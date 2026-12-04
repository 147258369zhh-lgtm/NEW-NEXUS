package io.github.zhh_lgtm.nexo.test.ggufhost;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.app.Instrumentation;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.Process;
import android.os.RemoteException;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class HostIsolationTest extends Instrumentation {
    private static final String TARGET = "io.github.zhh_lgtm.nexo";
    private static final String HOST = TARGET + ":gguf";
    private static final String API = "io.github.mangi.nexo.agent.model.IGgufHost";
    private static final String ENGINE = "io.github.mangi.nexo.agent.model.IGgufEngine";
    // Wire ordinals in IGgufHost.aidl and IGgufEngine.aidl, independent of Java/R8 names.
    private static final int PID = IBinder.FIRST_CALL_TRANSACTION;
    private static final int OPEN_SESSION = IBinder.FIRST_CALL_TRANSACTION + 1;
    private static final int CANCEL = IBinder.FIRST_CALL_TRANSACTION + 2;
    private static final int RELEASE = IBinder.FIRST_CALL_TRANSACTION + 5;
    private static final ComponentName SERVICE =
            new ComponentName(TARGET, "io.github.mangi.nexo.agent.model.GgufHostService");
    private final Bundle evidence = new Bundle();
    private boolean jni;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        jni = args != null && "jni".equals(args.getString("mode"));
        start();
    }

    @Override public void onStart() {
        int result = Activity.RESULT_CANCELED;
        try {
            verifyIsolation();
            evidence.putString("gguf_isolation", "PASS");
            result = Activity.RESULT_OK;
        } catch (Throwable failure) {
            evidence.putString("gguf_isolation", "FAIL");
            evidence.putString("failure", Log.getStackTraceString(failure));
        }
        finish(result, evidence);
    }

    private void verifyIsolation() throws Exception {
        check(Build.VERSION.SDK_INT == 34 &&
                ("ranchu".equals(Build.HARDWARE) || "goldfish".equals(Build.HARDWARE)),
                "Requires Android 14 Android Emulator");
        Context app = getTargetContext();
        int main = Process.myPid();
        check(TARGET.equals(app.getPackageName()) && TARGET.equals(Application.getProcessName()),
                "Instrumentation must be in the target main process");
        verifyProcess(app, main, TARGET);
        evidence.putInt("main_pid", main);
        ServiceInfo info = app.getPackageManager().getServiceInfo(SERVICE, 0);
        check(!info.exported && HOST.equals(info.processName), "Expected private :gguf service");

        File model = jni ? NativeHostProbe.unpack(getContext(), app) : null;
        try (Binding first = new Binding(app); Binding other = new Binding(app)) {
            IBinder stale = first.bind();
            check(API.equals(stale.getInterfaceDescriptor()), "Unexpected AIDL descriptor");
            int oldPid = pid(stale);
            evidence.putInt("old_host_pid", oldPid);
            check(oldPid > 1 && oldPid != main, "Host must have a separate PID");
            verifyProcess(app, oldPid, HOST);
            check(pid(other.bind()) == oldPid, "Second binding did not reach the same host");
            other.close();
            check(pid(stale) == oldPid, "Unbinding one client broke the remaining client");
            evidence.putString("two_bindings", "surviving client answered pid()");
            checkNativeMaps(oldPid, "old_host_jni");
            release(openSession(stale));
            IBinder oldEngine = openSession(stale);
            // With no loaded model cancel is a synchronous round trip and does not enter JNI.
            call(oldEngine, ENGINE, CANCEL, reply -> null);
            evidence.putString("session", "openSession/release and live engine cancel returned");
            if (jni) {
                NativeHostProbe.loadAndGenerate(oldEngine, model, evidence, "before");
                NativeHostProbe.cancelDuringGeneration(oldEngine, evidence);
            }

            CountDownLatch died = new CountDownLatch(1);
            stale.linkToDeath(died::countDown, 0);
            verifyProcess(app, oldPid, HOST);
            Process.killProcess(oldPid);
            await(died, "old binder death");
            await(first.disconnected, "service disconnection");
            check(!stale.isBinderAlive() && !stale.pingBinder(), "Old binder still alive");
            try {
                pid(stale);
                throw new AssertionError("Dead AIDL proxy still answered pid()");
            } catch (DeadObjectException expected) {
                evidence.putString("old_binder", "death, disconnect, DeadObjectException");
            }
            try {
                call(oldEngine, ENGINE, CANCEL, reply -> null);
                throw new AssertionError("Dead engine still answered cancel()");
            } catch (DeadObjectException expected) {
                evidence.putString("old_engine", "DeadObjectException");
            }
            first.close();
            checkMain(app, main);
            // Android may already have restarted the service for the original binding.
            // A new ServiceConnection must still reach a different process and binder.
            try (Binding replacement = new Binding(app)) {
                IBinder fresh = replacement.bind();
                check(API.equals(fresh.getInterfaceDescriptor()), "Replacement descriptor mismatch");
                int newPid = pid(fresh);
                evidence.putInt("new_host_pid", newPid);
                check(newPid > 1 && newPid != oldPid && newPid != main && fresh != stale,
                        "Missing replacement binder/PID");
                verifyProcess(app, newPid, HOST);
                checkNativeMaps(newPid, "new_host_jni");
                IBinder freshEngine = openSession(fresh);
                try {
                    if (jni) NativeHostProbe.loadAndGenerate(freshEngine, model, evidence, "after");
                } finally {
                    release(freshEngine);
                }
                evidence.putString("new_engine", "replacement host opened and released a session");
                checkMain(app, main);
            }
        } finally {
            if (model != null && !model.delete()) evidence.putString("model_cleanup", "failed");
        }
    }

    private static int pid(IBinder host) throws RemoteException {
        return call(host, API, PID, Parcel::readInt);
    }

    private static IBinder openSession(IBinder host) throws RemoteException {
        IBinder engine = call(host, API, OPEN_SESSION, Parcel::readStrongBinder);
        check(engine != null && ENGINE.equals(engine.getInterfaceDescriptor()), "Invalid engine binder");
        return engine;
    }

    private static void release(IBinder engine) throws RemoteException {
        call(engine, ENGINE, RELEASE, reply -> null);
    }

    private static <T> T call(IBinder remote, String descriptor, int code, Function<Parcel, T> read)
            throws RemoteException {
        return call(remote, descriptor, code, data -> {}, read);
    }

    static <T> T call(IBinder remote, String descriptor, int code, Consumer<Parcel> write,
                      Function<Parcel, T> read) throws RemoteException {
        Parcel data = Parcel.obtain(remote);
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(descriptor);
            write.accept(data);
            check(remote.transact(code, data, reply, 0), "Unsupported transaction " + descriptor + "#" + code);
            reply.readException();
            return read.apply(reply);
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void checkMain(Context app, int main) throws Exception {
        check(Process.myPid() == main, "Main PID changed");
        verifyProcess(app, main, TARGET);
        CountDownLatch responsive = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(responsive::countDown);
        await(responsive, "main looper");
    }

    private static void verifyProcess(Context app, int pid, String name) {
        List<ActivityManager.RunningAppProcessInfo> processes =
                app.getSystemService(ActivityManager.class).getRunningAppProcesses();
        if (processes != null) {
            for (ActivityManager.RunningAppProcessInfo p : processes) {
                if (p.pid == pid && p.uid == Process.myUid() && name.equals(p.processName)) return;
            }
        }
        throw new AssertionError("Could not verify target UID, process name and PID: " + name + " " + pid);
    }

    private void checkNativeMaps(int pid, String key) {
        try (BufferedReader maps = new BufferedReader(new FileReader("/proc/" + pid + "/maps"))) {
            String line;
            while ((line = maps.readLine()) != null) {
                check(!line.contains("libiris_llama.so"), "pid() loaded libiris_llama.so");
            }
            evidence.putString(key, "no named libiris_llama.so mapping");
        } catch (IOException unavailable) {
            evidence.putString(key, "maps unavailable");
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void await(CountDownLatch latch, String event) throws InterruptedException {
        check(latch.await(20, TimeUnit.SECONDS), "Timed out waiting for " + event);
    }

    private static final class Binding implements ServiceConnection, AutoCloseable {
        final Context context;
        final CountDownLatch connected = new CountDownLatch(1);
        final CountDownLatch disconnected = new CountDownLatch(1);
        private volatile IBinder initial;
        private boolean registered;

        Binding(Context context) { this.context = context; }

        IBinder bind() throws InterruptedException {
            registered = context.bindService(new Intent().setComponent(SERVICE), this, Context.BIND_AUTO_CREATE);
            check(registered, "bindService refused " + SERVICE);
            await(connected, "onServiceConnected");
            check(initial != null, "Service returned null binding");
            return initial;
        }

        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (initial == null) initial = binder;
            connected.countDown();
        }

        @Override public void onNullBinding(ComponentName name) { connected.countDown(); }
        @Override public void onServiceDisconnected(ComponentName name) { disconnected.countDown(); }

        @Override public void close() {
            if (registered) {
                context.unbindService(this);
                registered = false;
            }
        }
    }
}
