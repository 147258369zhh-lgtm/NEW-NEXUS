package io.github.zhh_lgtm.nexo.test.ggufhost;

import android.content.Context;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SharedMemory;
import android.system.OsConstants;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

final class NativeHostProbe {
    private static final String ENGINE = "io.github.mangi.nexo.agent.model.IGgufEngine";
    private static final String EVENTS = "io.github.mangi.nexo.agent.model.IGgufEvents";
    private static final int FIRST = IBinder.FIRST_CALL_TRANSACTION;

    static File unpack(Context test, Context app) throws Exception {
        File model = File.createTempFile("gguf-host-test-", ".gguf", app.getCacheDir());
        try (InputStream in = test.getAssets().open("stories260K.gguf");
             FileOutputStream out = new FileOutputStream(model)) {
            byte[] buf = new byte[16384];
            for (int size; (size = in.read(buf)) != -1;) out.write(buf, 0, size);
        } catch (Exception failure) {
            if (!model.delete()) failure.addSuppressed(new java.io.IOException("Temporary model cleanup failed"));
            throw failure;
        }
        return model;
    }

    static void loadAndGenerate(IBinder engine, File model, Bundle evidence, String phase) throws Exception {
        Events events = new Events(null);
        evidence.putString("jni_stage", phase + ":load");
        String meta = HostIsolationTest.call(engine, ENGINE, FIRST, data -> {
            data.writeString(model.getAbsolutePath());
            data.writeInt(256);
            data.writeInt(1);
            data.writeInt(0);
            data.writeStrongBinder(events);
        }, Parcel::readString);
        evidence.putString(phase + "_architecture", new JSONObject(meta).getString("architecture"));
        evidence.putString("jni_stage", phase + ":generate");
        JSONObject stats = generate(engine, events, 2);
        int count = stats.getInt("generatedTokens");
        evidence.putInt(phase + "_tokens", count);
        evidence.putInt(phase + "_piece_bytes", events.bytes);
        int stop = stats.getInt("stop");
        if ((stop != 0 && stop != 1) || count < 1 || count > 2 || events.bytes == 0)
            throw new AssertionError("Missing successful short generation: " + stats);
    }

    static void cancelDuringGeneration(IBinder engine, Bundle evidence) throws Exception {
        evidence.putString("jni_stage", "cancel on first nonempty piece");
        HostIsolationTest.call(engine, ENGINE, FIRST + 4, data -> {}, reply -> null); // reset()
        Events events = new Events(engine);
        JSONObject stats = generate(engine, events, 16);
        evidence.putBoolean("cancel_requested", events.cancelled);
        evidence.putInt("cancel_stop", stats.getInt("stop"));
        if (!events.cancelled || stats.getInt("stop") != 2)
            throw new AssertionError("No confirmed in-flight native cancellation: " + stats);
    }

    private static JSONObject generate(IBinder engine, Events events, int limit) throws Exception {
        byte[] role = "user".getBytes(StandardCharsets.UTF_8);
        byte[] text = "Once upon a time".getBytes(StandardCharsets.UTF_8);
        try (SharedMemory prompt = SharedMemory.create("gguf-test-prompt", 12 + role.length + text.length)) {
            ByteBuffer mapped = prompt.mapReadWrite();
            try {
                mapped.putInt(1).putInt(role.length).put(role).putInt(text.length).put(text);
            } finally { SharedMemory.unmap(mapped); }
            if (!prompt.setProtect(OsConstants.PROT_READ)) throw new AssertionError("Cannot seal prompt");
            String raw = HostIsolationTest.call(engine, ENGINE, FIRST + 1, data -> {
                data.writeTypedObject(prompt, 0);
                data.writeFloatArray(new float[]{0, 1, 0, 1, 0, 0});
                data.writeIntArray(new int[]{1, 64, limit, -1, 1, 1, 0, 4});
                data.writeStrongBinder(events);
            }, Parcel::readString);
            JSONObject stats = new JSONObject(raw);
            if (!stats.optString("error").isEmpty()) throw new AssertionError(stats.toString());
            return stats;
        }
    }

    private static final class Events extends Binder {
        final IBinder cancelEngine;
        volatile int bytes;
        volatile boolean cancelled;

        Events(IBinder cancelEngine) {
            this.cancelEngine = cancelEngine;
            attachInterface(null, EVENTS);
        }

        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
                throws RemoteException {
            if (code != FIRST && code != FIRST + 1) return super.onTransact(code, data, reply, flags);
            data.enforceInterface(EVENTS);
            if (code == FIRST) {
                data.readInt();
            } else {
                byte[] piece = data.createByteArray();
                if (piece != null && piece.length > 0) {
                    bytes += piece.length;
                    if (cancelEngine != null && !cancelled) {
                        HostIsolationTest.call(cancelEngine, ENGINE, FIRST + 2, p -> {}, p -> null);
                        cancelled = true;
                    }
                }
            }
            reply.writeNoException();
            reply.writeBoolean(true);
            return true;
        }
    }
}
