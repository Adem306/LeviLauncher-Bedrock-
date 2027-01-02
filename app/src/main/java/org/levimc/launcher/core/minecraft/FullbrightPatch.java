package org.levimc.launcher.core.minecraft;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.RandomAccessFile;
import java.util.Arrays;

/**
 * Test build: raises the maximum of the game's brightness option (gfx_gamma) from 1.0 to 10.0
 * by changing one instruction in the loaded libminecraftpe.so.
 * The offset and bytes belong to Minecraft 1.26.31.1 arm64; any other build is left untouched.
 */
public final class FullbrightPatch {
    private static final long FILE_OFFSET = 0xB624BF0L;
    // Four instructions leading up to, and including, "fmov s2, #1.0".
    private static final long CONTEXT_OFFSET = 0xB624BE0L;
    private static final byte[] EXPECTED = bytes("e84d825201e4002f00102c1e6850a77202102e1e");
    private static final byte[] PATCHED = bytes("0290241e"); // fmov s2, #10.0

    private FullbrightPatch() {}

    public static void apply(Context context) {
        String result;
        try {
            result = patch();
        } catch (Throwable error) {
            result = "failed: " + error;
        }
        Log.i("FullbrightPatch", result);
        Context app = context.getApplicationContext();
        String message = "Fullbright: " + result;
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
    }

    private static String patch() throws Exception {
        long patchAt = addressOf(FILE_OFFSET);
        long contextAt = addressOf(CONTEXT_OFFSET);
        if (patchAt == 0 || contextAt == 0) return "libminecraftpe.so not found in memory";
        try (RandomAccessFile memory = new RandomAccessFile("/proc/self/mem", "rw")) {
            byte[] found = new byte[EXPECTED.length];
            memory.seek(contextAt);
            memory.readFully(found);
            // Already applied in this process: only the last instruction differs.
            if (Arrays.equals(Arrays.copyOfRange(found, 16, 20), PATCHED)) return "ON";
            if (!Arrays.equals(found, EXPECTED)) return "unsupported game version";
            memory.seek(patchAt);
            memory.write(PATCHED);
            byte[] check = new byte[PATCHED.length];
            memory.seek(patchAt);
            memory.readFully(check);
            return Arrays.equals(check, PATCHED) ? "ON" : "write did not stick";
        }
    }

    private static long addressOf(long fileOffset) throws Exception {
        try (BufferedReader maps = new BufferedReader(new FileReader("/proc/self/maps"))) {
            String line;
            while ((line = maps.readLine()) != null) {
                if (!line.endsWith("libminecraftpe.so")) continue;
                String[] parts = line.split("\\s+");
                String[] range = parts[0].split("-");
                long start = Long.parseLong(range[0], 16);
                long end = Long.parseLong(range[1], 16);
                long offset = Long.parseLong(parts[2], 16);
                if (parts[1].contains("x") && fileOffset >= offset && fileOffset < offset + (end - start)) {
                    return start + (fileOffset - offset);
                }
            }
        }
        return 0;
    }

    private static byte[] bytes(String hex) {
        byte[] result = new byte[hex.length() / 2];
        for (int i = 0; i < result.length; i++) {
            result[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        }
        return result;
    }
}
