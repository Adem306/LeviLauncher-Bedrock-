package org.levimc.launcher.core.minecraft;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.switchmaterial.SwitchMaterial;

import org.levimc.launcher.core.versions.GameVersion;
import org.levimc.launcher.util.LauncherStorage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Night vision: lets the game's brightness go above 100% (see cpp/fullbright) and writes the
 * chosen brightness to options.txt before the game starts. The setting is kept in a small file
 * so the game process always reads the latest value.
 */
public final class FullbrightPatch {
    private static final String KEY = "gfx_gamma:";
    private static final int DEFAULT_LEVEL = 10;
    private static final int MAX_LEVEL = 25;

    private FullbrightPatch() {}

    public static void apply(Context context, GameVersion version) {
        try {
            boolean enabled = isEnabled(context);
            if (enabled) {
                System.loadLibrary("levifullbright");
                int code = nativeApply();
                if (code != 0) {
                    warn(context, code == -2 ? "إصدار اللعبة هذا غير مدعوم" : "خطأ " + code);
                    return;
                }
            }
            if (version == null) return;
            for (boolean external : new boolean[]{false, true}) {
                File data = LauncherStorage.getStorageGameDataDir(
                        context, version.getStorageProfileId(), version.versionIsolation, external);
                updateOptions(new File(data, "minecraftpe/options.txt"), enabled, getLevel(context));
            }
        } catch (Throwable error) {
            Log.e("FullbrightPatch", "failed", error);
            warn(context, String.valueOf(error.getMessage()));
        }
    }

    private static void updateOptions(File file, boolean enabled, int level) throws Exception {
        if (!file.isFile()) return;
        List<String> lines = new ArrayList<>(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8));
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (!line.startsWith(KEY)) continue;
            if (enabled) {
                lines.set(i, KEY + level);
            } else if (Float.parseFloat(line.substring(KEY.length()).trim()) > 1f) {
                lines.set(i, KEY + "0.5");
            } else {
                return;
            }
            Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
            return;
        }
    }

    private static File settingsFile(Context context) {
        return new File(context.getFilesDir(), "fullbright.txt");
    }

    /** Stored as "enabled level", for example "1 10". */
    private static int[] load(Context context) {
        try {
            String[] parts = new String(Files.readAllBytes(settingsFile(context).toPath()),
                    StandardCharsets.UTF_8).trim().split(" ");
            int level = Math.max(1, Math.min(MAX_LEVEL, Integer.parseInt(parts[1])));
            return new int[]{Integer.parseInt(parts[0]), level};
        } catch (Exception e) {
            return new int[]{0, DEFAULT_LEVEL};
        }
    }

    private static void save(Context context, boolean enabled, int level) {
        try {
            Files.write(settingsFile(context).toPath(),
                    ((enabled ? 1 : 0) + " " + level).getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            Log.e("FullbrightPatch", "save failed", e);
        }
    }

    private static boolean isEnabled(Context context) {
        return load(context)[0] == 1;
    }

    private static int getLevel(Context context) {
        return load(context)[1];
    }

    /** Adds the switch and the slider to the settings list, just above the given row. */
    public static void addSettings(Context context, View anchorRow) {
        if (!(anchorRow.getParent() instanceof ViewGroup)) return;
        ViewGroup list = (ViewGroup) anchorRow.getParent();
        float d = context.getResources().getDisplayMetrics().density;
        int pad = Math.round(12 * d);

        LinearLayout block = new LinearLayout(context);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setPadding(pad, pad, pad, pad);

        SwitchMaterial toggle = new SwitchMaterial(context);
        toggle.setText("الرؤية الليلية");
        toggle.setChecked(isEnabled(context));
        block.addView(toggle, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView label = new TextView(context);
        label.setText(levelText(getLevel(context)));
        label.setTextColor(toggle.getCurrentTextColor());
        block.addView(label);

        SeekBar bar = new SeekBar(context);
        bar.setMax(MAX_LEVEL - 1);
        bar.setProgress(getLevel(context) - 1);
        block.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        toggle.setOnCheckedChangeListener((button, checked) -> save(context, checked, getLevel(context)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                label.setText(levelText(progress + 1));
                if (fromUser) save(context, toggle.isChecked(), progress + 1);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        list.addView(block, list.indexOfChild(anchorRow));
    }

    private static String levelText(int level) {
        return "قوة الإضاءة: " + level + " (تنطبق عند تشغيل اللعبة)";
    }

    private static void warn(Context context, String message) {
        Context app = context.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(() ->
                Toast.makeText(app, "الرؤية الليلية: " + message, Toast.LENGTH_LONG).show());
    }

    private static native int nativeApply();
}
