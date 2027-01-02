package org.levimc.launcher.core.minecraft;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

/** Test build: lets the game's brightness go above 100% (see cpp/fullbright). */
public final class FullbrightPatch {
    private FullbrightPatch() {}

    public static void apply(Context context) {
        String result;
        try {
            System.loadLibrary("levifullbright");
            int code = nativeApply();
            result = code == 0 ? "ON"
                    : code == -1 ? "game library not found"
                    : code == -2 ? "unsupported game version"
                    : "mprotect error " + code;
        } catch (Throwable error) {
            result = "failed: " + error;
        }
        Log.i("FullbrightPatch", result);
        Context app = context.getApplicationContext();
        String message = "Fullbright: " + result;
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(app, message, Toast.LENGTH_LONG).show());
    }

    private static native int nativeApply();
}
