package org.levimc.launcher.core.mods.inbuilt.overlay;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.levimc.launcher.R;
import org.levimc.launcher.core.mods.inbuilt.manager.InbuiltModManager;
import org.levimc.launcher.core.mods.inbuilt.manager.MoreButtonsManager;
import org.levimc.launcher.core.mods.inbuilt.model.ModIds;
import org.levimc.launcher.core.mods.inbuilt.model.MoreButtonConfig;
import org.levimc.pojavcontrols.KeyMapper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MoreButtonsEditor {
    private static final int REQUEST_SVG = 0x4D42;
    private static final int ACCENT = 0xFF4AE0A0;
    private static EditorHost editor;
    private static WeakReference<Activity> editorActivity = new WeakReference<>(null);
    private static WeakReference<EditPage> pendingSession;
    private static boolean pendingPressedSvg;
    private static final int REQUEST_ICONS = 0x4D43;
    private static String initialSelection;

    private MoreButtonsEditor() {}

    public static void show(Activity activity) {
        activity.runOnUiThread(() -> {
            if (editor != null && editorActivity.get() == activity && editor.isAttachedToWindow()) {
                editor.bringToFront();
                applyImmersive(activity);
                return;
            }
            closeImmediately();
            View content = activity.findViewById(android.R.id.content);
            if (!(content instanceof ViewGroup)) return;
            editor = new EditorHost(activity);
            ((ViewGroup) content).addView(editor, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            editorActivity = new WeakReference<>(activity);
            editor.bringToFront();
            InbuiltOverlayManager overlayManager = InbuiltOverlayManager.getInstance();
            if (overlayManager != null) overlayManager.setMoreButtonsEditorOpen(true);
            applyImmersive(activity);
        });
    }

    /** Opens the editor scrolled to the settings of one button. */
    public static void show(Activity activity, String buttonId) {
        initialSelection = buttonId;
        show(activity);
    }

    public static String keyLabel(Activity activity, int keyCode) {
        return keyName(activity, keyCode);
    }

    /** Saves a copy with its own icon files and the same settings, placed next to the source. */
    public static MoreButtonConfig duplicate(Activity activity, MoreButtonConfig source, int[] position) {
        MoreButtonsManager manager = MoreButtonsManager.getInstance(activity);
        if (manager.getButtons().size() >= MoreButtonsManager.MAX_BUTTONS) {
            Toast.makeText(activity, activity.getString(R.string.more_buttons_limit_reached, MoreButtonsManager.MAX_BUTTONS), Toast.LENGTH_SHORT).show();
            return null;
        }
        MoreButtonConfig copy = source.copy();
        copy.id = java.util.UUID.randomUUID().toString();
        copy.normalSvgFile = "";
        copy.pressedSvgFile = "";
        if (!manager.saveButton(copy)) {
            Toast.makeText(activity, R.string.more_buttons_save_failed, Toast.LENGTH_SHORT).show();
            return null;
        }
        InbuiltModManager inbuilt = InbuiltModManager.getInstance(activity);
        String from = source.overlayKey();
        String to = copy.overlayKey();
        inbuilt.setOverlayButtonSize(to, inbuilt.getOverlayButtonSize(from));
        inbuilt.setOverlayOpacity(to, inbuilt.getOverlayOpacity(from));
        inbuilt.setOverlayLocked(to, inbuilt.isOverlayLocked(from));
        inbuilt.setOverlayShowEverywhere(to, inbuilt.isOverlayShowEverywhere(from));
        int x = position != null ? position[0] : inbuilt.getOverlayPositionX(from, Integer.MIN_VALUE);
        int y = position != null ? position[1] : inbuilt.getOverlayPositionY(from, Integer.MIN_VALUE);
        if (x != Integer.MIN_VALUE && y != Integer.MIN_VALUE) {
            int shift = Math.round(36 * density(activity));
            inbuilt.setOverlayPosition(to, x + shift, y + shift);
        }
        return copy;
    }

    public static void confirmDelete(Activity activity, MoreButtonConfig config, Runnable after) {
        new android.app.AlertDialog.Builder(activity)
                .setMessage("متأكد إنك بدك تحذف «" + config.name + "»؟")
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    MoreButtonsManager.getInstance(activity).deleteButton(config.id);
                    InbuiltModManager.getInstance(activity).clearOverlaySettings(config.overlayKey());
                    after.run();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** The keyboard in a dialog, for use over the game. */
    public static void pickKey(Activity activity, int current, java.util.function.IntConsumer onPick) {
        android.app.Dialog dialog = new android.app.Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout root = screenRoot(activity);
        root.addView(toolbar(activity, activity.getString(R.string.more_buttons_choose_key),
                activity.getString(R.string.back), dialog::dismiss));
        root.addView(buildKeyboard(activity, current, code -> {
            dialog.dismiss();
            onPick.accept(code);
        }), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        dialog.setContentView(root);
        dialog.show();
    }

    public static void onResume() {
        Activity activity = editorActivity.get();
        if (editor != null && activity != null) applyImmersive(activity);
    }

    public static boolean closeEditor() {
        if (editor == null) return false;
        editor.handleBack();
        return true;
    }

    public static boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_ICONS) {
            Activity host = editorActivity.get();
            if (host == null) return true;
            applyImmersive(host);
            EditPage page = pendingSession == null ? null : pendingSession.get();
            pendingSession = null;
            if (resultCode == Activity.RESULT_OK && data != null) IconLibrary.importFrom(host, data);
            if (page != null && editor != null) editor.showIconPicker(page, pendingPressedSvg);
            return true;
        }
        if (requestCode != REQUEST_SVG) return false;
        Activity activity = editorActivity.get();
        if (activity != null) applyImmersive(activity);
        EditPage session = pendingSession == null ? null : pendingSession.get();
        pendingSession = null;
        if (session == null || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return true;
        }
        return true;
    }

    private static void closeImmediately() {
        if (editor != null) editor.dispose();
        if (editor != null && editor.getParent() instanceof ViewGroup) {
            ((ViewGroup) editor.getParent()).removeView(editor);
        }
        editor = null;
        editorActivity.clear();
        pendingSession = null;
        InbuiltOverlayManager overlayManager = InbuiltOverlayManager.getInstance();
        if (overlayManager != null) overlayManager.setMoreButtonsEditorOpen(false);
    }

    private static void applyImmersive(Activity activity) {
        View decor = activity.getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private static final class EditorHost extends FrameLayout {
        private final Activity activity;
        private final MoreButtonsManager manager;
        private Runnable backAction;
        private EditPage currentEdit;

        EditorHost(Activity activity) {
            super(activity);
            this.activity = activity;
            this.manager = MoreButtonsManager.getInstance(activity);
            setBackgroundColor(0xFF111315);
            setClickable(true);
            setFocusable(true);
            setFocusableInTouchMode(true);
            setOnSystemUiVisibilityChangeListener(visibility -> postDelayed(() -> applyImmersive(activity), 120));
            if (initialSelection != null) {
                selectedId = initialSelection;
                jumpToSettings = true;
                initialSelection = null;
            }
            IconLibrary.addIconsInUse(activity, manager.getButtons());
            showMain();
        }

        void handleBack() {
            if (backAction != null) backAction.run();
            else close();
        }

        void close() {
            closeImmediately();
            applyImmersive(activity);
        }

        void dispose() {
            if (currentEdit != null) currentEdit.dispose();
            currentEdit = null;
        }

        private String selectedId;
        private ScrollView gridScroll;
        private ScrollView panelScroll;
        private View settingsStart;
        private boolean jumpToSettings;

        void showMain() {
            int gridY = gridScroll != null ? gridScroll.getScrollY() : 0;
            int panelY = panelScroll != null ? panelScroll.getScrollY() : 0;
            if (currentEdit != null) currentEdit.dispose();
            currentEdit = null;
            settingsStart = null;
            backAction = this::close;
            float d = density(activity);
            LinearLayout root = screenRoot(activity);
            root.addView(toolbar(activity.getString(R.string.inbuilt_mod_more_buttons), activity.getString(R.string.close), this::close));

            List<MoreButtonConfig> buttons = manager.getButtons();
            MoreButtonConfig selected = buttons.isEmpty() ? null : buttons.get(0);
            for (MoreButtonConfig cfg : buttons) {
                if (cfg.id.equals(selectedId)) selected = cfg;
            }
            selectedId = selected == null ? null : selected.id;

            // Grid on the left, selected button on the right, whatever the app language.
            LinearLayout body = horizontal(activity);
            body.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

            gridScroll = new ScrollView(activity);
            LinearLayout grid = vertical(activity, 6);
            if (buttons.isEmpty()) {
                TextView empty = text(activity, activity.getString(R.string.more_buttons_empty), 13, 0xFF9FA7AE);
                empty.setGravity(Gravity.CENTER);
                grid.addView(empty, topMargin(24, d));
            }
            LinearLayout row = null;
            for (int i = 0; i < buttons.size(); i++) {
                if (i % 3 == 0) {
                    row = horizontal(activity);
                    row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
                    grid.addView(row, topMargin(0, d));
                }
                row.addView(buttonCard(buttons.get(i), buttons.get(i).id.equals(selectedId), d), cell(d));
            }
            for (int i = buttons.size() % 3; i > 0 && i < 3; i++) row.addView(new View(activity), cell(d));
            gridScroll.addView(grid);
            body.addView(gridScroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.25f));

            View divider = new View(activity);
            divider.setBackgroundColor(0xFF34393F);
            body.addView(divider, new LinearLayout.LayoutParams(Math.round(d), LinearLayout.LayoutParams.MATCH_PARENT));

            panelScroll = new ScrollView(activity);
            LinearLayout panel = vertical(activity, 12);
            panel.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);
            buildPanel(panel, selected, d);
            panelScroll.addView(panel);
            body.addView(panelScroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

            root.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            replace(root);
            ScrollView g = gridScroll, p = panelScroll;
            View settings = settingsStart;
            boolean jump = jumpToSettings;
            jumpToSettings = false;
            root.post(() -> {
                g.scrollTo(0, gridY);
                p.scrollTo(0, jump && settings != null ? settings.getTop() : panelY);
            });
        }

        private LinearLayout.LayoutParams cell(float d) {
            LinearLayout.LayoutParams params = weighted();
            int gap = Math.round(4 * d);
            params.setMargins(gap, gap, gap, gap);
            return params;
        }

        private View buttonCard(MoreButtonConfig cfg, boolean selected, float d) {
            LinearLayout card = vertical(activity, 4);
            android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
            background.setColor(0xFF24282C);
            background.setCornerRadius(10 * d);
            if (selected) background.setStroke(Math.round(2 * d), ACCENT);
            card.setBackground(background);

            ImageView icon = iconView(cfg, 44, d);
            icon.setAlpha(cfg.visible ? 1f : 0.35f);
            card.addView(icon, centeredMargin(2, d));

            String badge = cfg.repeatMs > 0 ? "  ↻" : cfg.holdRepeatMs > 0 ? "  ⇊"
                    : cfg.burstCount > 1 ? "  ×" + cfg.burstCount : (cfg.keepHeld || cfg.toggle) ? "  ●" : "";
            TextView label = text(activity, keyName(activity, cfg.keyCode) + badge, 13, Color.WHITE);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            card.addView(label);

            LinearLayout actions = cardRow();
            actions.addView(glyph(cfg.visible ? GlyphView.EYE : GlyphView.EYE_OFF, () -> {
                MoreButtonConfig updated = cfg.copy();
                updated.visible = !cfg.visible;
                persist(updated);
                showMain();
            }), glyphParams(d));
            actions.addView(glyph(GlyphView.COPY, () -> {
                MoreButtonConfig copy = duplicate(activity, cfg, null);
                if (copy == null) return;
                selectedId = copy.id;
                refreshOverlays();
                showMain();
            }), glyphParams(d));
            actions.addView(glyph(GlyphView.TRASH, () -> confirmDelete(activity, cfg, () -> {
                refreshOverlays();
                showMain();
            })), glyphParams(d));
            card.addView(actions);

            card.setOnClickListener(v -> {
                selectedId = cfg.id;
                jumpToSettings = true;
                showMain();
            });
            return card;
        }

        private LinearLayout cardRow() {
            LinearLayout row = horizontal(activity);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            return row;
        }

        private View glyph(int type, Runnable action) {
            GlyphView view = new GlyphView(activity, type);
            view.setOnClickListener(v -> action.run());
            return view;
        }

        private LinearLayout.LayoutParams glyphParams(float d) {
            return new LinearLayout.LayoutParams(0, Math.round(30 * d), 1f);
        }

        void showIconPicker(EditPage page, boolean pressed) {
            page.syncName();
            currentEdit = page;
            backAction = this::showMain;
            float d = density(activity);
            LinearLayout root = screenRoot(activity);
            root.addView(toolbar(pressed ? "أيقونة الضغط" : "اختر أيقونة",
                    activity.getString(R.string.back), this::showMain));

            LinearLayout actions = horizontal(activity);
            Button importIcons = compact(actionButton(activity, "استيراد أيقونات SVG"), d);
            actions.addView(importIcons, weighted());
            importIcons.setOnClickListener(v -> {
                pendingSession = new WeakReference<>(page);
                pendingPressedSvg = pressed;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType("image/svg+xml");
                intent.putExtra(Intent.EXTRA_MIME_TYPES,
                        new String[]{"image/svg+xml", "text/xml", "application/xml", "text/plain"});
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                activity.startActivityForResult(intent, REQUEST_ICONS);
            });
            if (pressed) {
                Button none = compact(actionButton(activity, "بدون أيقونة ضغط"), d);
                actions.addView(none, weighted());
                none.setOnClickListener(v -> page.applyIcon("", "", true));
            }
            root.addView(actions);
            root.addView(text(activity, "ضغطة مطوّلة على الأيقونة بتحذفها من المكتبة", 11, 0xFF9FA7AE));

            ScrollView scroll = new ScrollView(activity);
            LinearLayout grid = vertical(activity, 8);
            List<java.io.File> files = IconLibrary.list(activity);
            int columns = 7;
            LinearLayout row = null;
            for (int i = 0; i < files.size(); i++) {
                if (i % columns == 0) {
                    row = horizontal(activity);
                    grid.addView(row);
                }
                java.io.File file = files.get(i);
                String svg = IconLibrary.read(file);
                MoreButtonConfig sample = new MoreButtonConfig();
                sample.normalSvg = svg;
                LinearLayout item = vertical(activity, 4);
                item.addView(iconView(sample, 48, d), centeredMargin(0, d));
                TextView name = text(activity, file.getName().replace(".svg", ""), 9, 0xFFB8C0C8);
                name.setSingleLine(true);
                name.setGravity(Gravity.CENTER);
                item.addView(name);
                item.setOnClickListener(v -> page.applyIcon(svg, file.getName(), pressed));
                item.setOnLongClickListener(v -> {
                    new android.app.AlertDialog.Builder(activity)
                            .setMessage("حذف «" + file.getName() + "» من المكتبة؟")
                            .setPositiveButton(R.string.delete, (dialog, which) -> {
                                if (file.delete()) showIconPicker(page, pressed);
                            })
                            .setNegativeButton(R.string.cancel, null)
                            .show();
                    return true;
                });
                row.addView(item, weighted());
            }
            for (int i = files.size() % columns; i > 0 && i < columns; i++) row.addView(new View(activity), weighted());
            if (files.isEmpty()) grid.addView(text(activity, "المكتبة فاضية، استورد أيقونات.", 13, 0xFF9FA7AE));
            scroll.addView(grid);
            root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            replace(root);
        }

        private ImageView iconView(MoreButtonConfig cfg, int sizeDp, float d) {
            ImageView view = new ImageView(activity);
            int px = Math.round(sizeDp * d);
            Bitmap full = MoreButtonOverlay.createButtonBitmap(activity, cfg, false);
            Bitmap small = Bitmap.createScaledBitmap(full, px, px, true);
            if (small != full) full.recycle();
            view.setImageBitmap(small);
            view.setLayoutParams(new LinearLayout.LayoutParams(px, px));
            return view;
        }

        private void buildPanel(LinearLayout panel, MoreButtonConfig cfg, float d) {
            Button add = actionButton(activity, "＋ " + activity.getString(R.string.more_buttons_add_button));
            panel.addView(add, topMargin(0, d));
            add.setOnClickListener(v -> {
                if (limitReached()) return;
                MoreButtonConfig fresh = new MoreButtonConfig();
                fresh.name = activity.getString(R.string.more_buttons_default_name);
                selectedId = fresh.id;
                jumpToSettings = true;
                persist(fresh);
                showMain();
            });

            if (cfg != null) {
                currentEdit = new EditPage(this, cfg.copy());
                settingsStart = currentEdit.buildInline(panel);
            }

            Button tutorial = actionButton(activity, activity.getString(R.string.tutorial));
            panel.addView(tutorial, topMargin(12, d));
            tutorial.setOnClickListener(v -> showTutorial());
        }

        /** A whole number plus a unit picked from a list: milliseconds, seconds or minutes. */
        private void addTimeField(LinearLayout panel, String label, int currentMs,
                                  java.util.function.IntConsumer consumer, float d) {
            String[] units = {"ملي ثانية", "ثانية", "دقيقة"};
            int[] factors = {1, 1000, 60000};
            int start = currentMs % 60000 == 0 ? 2 : currentMs % 1000 == 0 ? 1 : 0;
            int[] unit = {start};

            panel.addView(sectionLabel(activity, label, d));
            LinearLayout row = horizontal(activity);
            EditText field = new EditText(activity);
            field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            field.setText(String.valueOf(currentMs / factors[start]));
            field.setTextColor(Color.WHITE);
            row.addView(field, weighted());
            Button picker = actionButton(activity, units[start] + " ▾");
            row.addView(picker);
            panel.addView(row);
            TextView hint = text(activity, speedHint(currentMs), 12, ACCENT);
            panel.addView(hint);

            Runnable apply = () -> {
                long number;
                try {
                    number = Long.parseLong(field.getText().toString().trim());
                } catch (NumberFormatException e) {
                    return;
                }
                if (number < 1) return;
                int ms = (int) Math.min(3600000L, Math.min(number, 3600000L) * factors[unit[0]]);
                consumer.accept(ms);
                hint.setText(speedHint(ms));
            };
            onText(field, value -> apply.run());
            picker.setOnClickListener(v -> new android.app.AlertDialog.Builder(activity)
                    .setItems(units, (dialog, which) -> {
                        unit[0] = which;
                        picker.setText(units[which] + " ▾");
                        apply.run();
                    })
                    .show());
        }

        private String speedHint(int ms) {
            if (ms > 1000) return "نقرة كل " + (ms / 1000f) + " ثانية";
            int perSecond = Math.round(1000f / ms);
            String hint = perSecond + " نقرة بالثانية";
            return ms < 50 ? hint + "\n⚠️ اللعبة ممكن ما تلقط أسرع من حوالي 20 بالثانية" : hint;
        }

        private EditText numberField(LinearLayout panel, String label, String value, int inputType, float d) {
            panel.addView(sectionLabel(activity, label, d));
            EditText field = new EditText(activity);
            field.setInputType(inputType);
            field.setText(value);
            field.setTextColor(Color.WHITE);
            panel.addView(field);
            return field;
        }

        private void onText(EditText field, java.util.function.Consumer<String> consumer) {
            field.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    consumer.accept(s.toString().trim());
                }
            });
        }

        private void persist(MoreButtonConfig cfg) {
            if (!manager.saveButton(cfg)) {
                Toast.makeText(activity, R.string.more_buttons_save_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            refreshOverlays();
        }

        private boolean limitReached() {
            if (manager.getButtons().size() < MoreButtonsManager.MAX_BUTTONS) return false;
            Toast.makeText(activity, activity.getString(R.string.more_buttons_limit_reached, MoreButtonsManager.MAX_BUTTONS), Toast.LENGTH_SHORT).show();
            return true;
        }

        /** Saves what a picker screen changed and returns to the main screen. */
        void showEditPage(EditPage page) {
            persist(page.working);
            showMain();
        }

        void showKeyPicker(EditPage page) {
            page.syncName();
            backAction = () -> showEditPage(page);
            float d = density(activity);
            LinearLayout root = screenRoot(activity);
            root.addView(toolbar(activity.getString(R.string.more_buttons_choose_key), activity.getString(R.string.back), () -> showEditPage(page)));

            View keyboard = buildKeyboard(activity, page.working.keyCode, code -> {
                page.working.keyCode = code;
                showEditPage(page);
            });
            root.addView(keyboard, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

            Button hardware = actionButton(activity, activity.getString(R.string.more_buttons_press_hardware_key));
            root.addView(hardware);
            hardware.setOnClickListener(v -> showHardwareCapture(page));
            replace(root);
        }

        void showHardwareCapture(EditPage page) {
            backAction = () -> showKeyPicker(page);
            LinearLayout root = screenRoot(activity);
            root.addView(toolbar(activity.getString(R.string.more_buttons_press_one_key), activity.getString(R.string.back), () -> showKeyPicker(page)));
            LinearLayout body = vertical(activity, 16);
            TextView message = text(activity,
                    activity.getString(R.string.more_buttons_hardware_key_help), 15, Color.WHITE);
            message.setGravity(Gravity.CENTER);
            body.setGravity(Gravity.CENTER);
            body.addView(message);
            root.addView(body, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            root.setFocusableInTouchMode(true);
            root.requestFocus();
            root.setOnKeyListener((v, androidKeyCode, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
                if (androidKeyCode == KeyEvent.KEYCODE_BACK) {
                    showKeyPicker(page);
                    return true;
                }
                int glfw = KeyMapper.fromAndroidKeyCode(androidKeyCode);
                if (!KeyMapper.isKeyboardKey(glfw)) {
                    Toast.makeText(activity, R.string.more_buttons_key_unsupported, Toast.LENGTH_SHORT).show();
                    return true;
                }
                page.working.keyCode = glfw;
                showEditPage(page);
                return true;
            });
            replace(root);
            root.requestFocus();
        }

        void showTutorial() {
            backAction = this::showMain;
            LinearLayout root = screenRoot(activity);
            root.addView(toolbar(activity.getString(R.string.more_buttons_tutorial_title), activity.getString(R.string.back), this::showMain));
            ScrollView scroll = new ScrollView(activity);
            LinearLayout content = vertical(activity, 16);
            content.addView(text(activity,
                    activity.getString(R.string.more_buttons_tutorial_body),
                    13, 0xFFD6DADF));

            Button svgRepo = actionButton(activity, activity.getString(R.string.more_buttons_open_svg_repo));
            Button theSvg = actionButton(activity, activity.getString(R.string.more_buttons_open_the_svg));
            content.addView(svgRepo, topMargin(12, density(activity)));
            content.addView(theSvg, topMargin(8, density(activity)));
            svgRepo.setOnClickListener(v -> openUrl(activity, "https://www.svgrepo.com/"));
            theSvg.setOnClickListener(v -> openUrl(activity, "https://thesvg.org/"));
            scroll.addView(content);
            root.addView(scroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            replace(root);
        }

        private LinearLayout toolbar(String titleText, String backText, Runnable action) {
            return MoreButtonsEditor.toolbar(activity, titleText, backText, action);
        }

        private void replace(View view) {
            removeAllViews();
            addView(view, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            requestFocus();
            bringToFront();
            applyImmersive(activity);
        }
    }

    private static LinearLayout toolbar(Activity activity, String titleText, String backText, Runnable action) {
        float d = density(activity);
        LinearLayout bar = horizontal(activity);
        bar.setPadding(Math.round(8 * d), Math.round(5 * d), Math.round(8 * d), Math.round(5 * d));
        bar.setBackgroundColor(0xFF202428);
        TextView title = text(activity, titleText, 18, Color.WHITE);
        title.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(title, weighted());
        Button back = actionButton(activity, backText);
        back.setOnClickListener(v -> action.run());
        bar.addView(back, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return bar;
    }

    private static View buildKeyboard(Activity activity, int selectedCode, java.util.function.IntConsumer onPick) {
        float d = density(activity);
        LinearLayout keyboard = vertical(activity, 4);
        // A physical keyboard stays left-to-right even in Arabic.
        keyboard.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

        // Each key is "label:glfwCode:width"; an empty label is a gap. Every row is 23 units wide.
        String[] rows = {
                "Esc:256:1 ::1 F1:290:1 F2:291:1 F3:292:1 F4:293:1 ::0.5 F5:294:1 F6:295:1 F7:296:1 F8:297:1 ::0.5 F9:298:1 F10:299:1 F11:300:1 F12:301:1 ::0.5 PrtSc:283:1 ScrLk:281:1 Pause:284:1 ::0.5 ::4",
                "`:96:1 1:49:1 2:50:1 3:51:1 4:52:1 5:53:1 6:54:1 7:55:1 8:56:1 9:57:1 0:48:1 -:45:1 =:61:1 ⌫:259:2 ::0.5 Ins:260:1 Home:268:1 PgUp:266:1 ::0.5 Num:282:1 /:331:1 *:332:1 -:333:1",
                "Tab:258:1.5 Q:81:1 W:87:1 E:69:1 R:82:1 T:84:1 Y:89:1 U:85:1 I:73:1 O:79:1 P:80:1 [:91:1 ]:93:1 \\:92:1.5 ::0.5 Del:261:1 End:269:1 PgDn:267:1 ::0.5 7:327:1 8:328:1 9:329:1 +:334:1",
                "Caps:280:1.75 A:65:1 S:83:1 D:68:1 F:70:1 G:71:1 H:72:1 J:74:1 K:75:1 L:76:1 ;:59:1 ':39:1 Enter:257:2.25 ::0.5 ::3 ::0.5 4:324:1 5:325:1 6:326:1 =:336:1",
                "Shift:340:2.25 Z:90:1 X:88:1 C:67:1 V:86:1 B:66:1 N:78:1 M:77:1 ,:44:1 .:46:1 /:47:1 Shift:344:2.75 ::0.5 ::1 ↑:265:1 ::1 ::0.5 1:321:1 2:322:1 3:323:1 Ent:335:1",
                "Ctrl:341:1.5 Win:343:1.25 Alt:342:1.25 Space:32:7 Alt:346:1.25 Menu:348:1.25 Ctrl:345:1.5 ::0.5 ←:263:1 ↓:264:1 →:262:1 ::0.5 0:320:2 .:330:1 ::1"
        };
        for (String rowSpec : rows) {
            LinearLayout row = horizontal(activity);
            row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            for (String keySpec : rowSpec.split(" ")) {
                // Split from the right, because a label can itself be ':' or ';'.
                int widthAt = keySpec.lastIndexOf(':');
                int codeAt = keySpec.lastIndexOf(':', widthAt - 1);
                String label = keySpec.substring(0, codeAt);
                String code = keySpec.substring(codeAt + 1, widthAt);
                float width = Float.parseFloat(keySpec.substring(widthAt + 1));
                View key = label.isEmpty() ? new View(activity) : keyCap(activity, label, Integer.parseInt(code), selectedCode, onPick, d);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.MATCH_PARENT, width);
                int gap = Math.round(1.5f * d);
                params.setMargins(gap, gap, gap, gap);
                row.addView(key, params);
            }
            keyboard.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        return keyboard;
    }

    private static View keyCap(Activity activity, String label, int glfwCode, int selectedCode,
                               java.util.function.IntConsumer onPick, float d) {
        TextView key = text(activity, label, 12, Color.WHITE);
        key.setGravity(Gravity.CENTER);
        key.setSingleLine(true);
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setCornerRadius(6 * d);
        background.setColor(selectedCode == glfwCode ? 0xFF10B981 : 0xFF3C3C3C);
        key.setBackground(background);
        key.setOnClickListener(v -> onPick.accept(glfwCode));
        return key;
    }

    private static Button compact(Button button, float d) {
        button.setMinHeight(0);
        button.setMinimumHeight(Math.round(36 * d));
        button.setPadding(Math.round(6 * d), 0, Math.round(6 * d), 0);
        button.setTextSize(12);
        return button;
    }

    /** The launcher's own folder of imported SVG icons. */
    private static final class IconLibrary {
        private static java.io.File folder(Activity activity) {
            java.io.File folder = new java.io.File(activity.getFilesDir(), "more_button_icons");
            folder.mkdirs();
            return folder;
        }

        static List<java.io.File> list(Activity activity) {
            java.io.File[] files = folder(activity).listFiles((dir, name) -> name.endsWith(".svg"));
            List<java.io.File> result = new ArrayList<>();
            if (files != null) java.util.Collections.addAll(result, files);
            java.util.Collections.sort(result);
            return result;
        }

        static String read(java.io.File file) {
            try {
                return new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        }

        /** Adds an icon once; a different icon with a taken name gets a number. */
        static void add(Activity activity, String name, String svg) {
            if (svg == null || svg.isEmpty()) return;
            for (java.io.File file : list(activity)) {
                if (read(file).equals(svg)) return;
            }
            String base = (name == null || name.isEmpty() ? "icon" : name)
                    .replaceAll("(?i)\\.svg$", "").replaceAll("[\\\\/:*?\"<>|]", "_");
            java.io.File target = new java.io.File(folder(activity), base + ".svg");
            for (int i = 2; target.exists(); i++) target = new java.io.File(folder(activity), base + "-" + i + ".svg");
            try {
                java.nio.file.Files.write(target.toPath(), svg.getBytes(StandardCharsets.UTF_8));
            } catch (Exception e) {
                Toast.makeText(activity, R.string.more_buttons_save_failed, Toast.LENGTH_SHORT).show();
            }
        }

        static void addIconsInUse(Activity activity, List<MoreButtonConfig> buttons) {
            for (MoreButtonConfig config : buttons) {
                add(activity, config.normalSvgName, config.normalSvg);
                add(activity, config.pressedSvgName, config.pressedSvg);
            }
        }

        static void importFrom(Activity activity, Intent data) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            int failed = 0;
            for (Uri uri : uris) {
                try {
                    String svg = new String(readLimited(activity, uri, MoreButtonsManager.MAX_SVG_BYTES), StandardCharsets.UTF_8);
                    if (MoreButtonsManager.looksLikeSvg(svg)) add(activity, displayName(activity, uri), svg);
                    else failed++;
                } catch (Exception e) {
                    failed++;
                }
            }
            if (failed > 0) Toast.makeText(activity, "ما انستوردت " + failed + " ملفات (مش SVG أو كبيرة)", Toast.LENGTH_LONG).show();
        }
    }

    /** Small line drawings for the card actions. */
    private static final class GlyphView extends View {
        static final int EYE = 0;
        static final int EYE_OFF = 1;
        static final int COPY = 2;
        static final int TRASH = 3;
        private final int type;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        GlyphView(android.content.Context context, int type) {
            super(context);
            this.type = type;
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            paint.setStrokeJoin(android.graphics.Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            float u = Math.min(getWidth(), getHeight()) * 0.62f / 24f;
            canvas.translate((getWidth() - 24 * u) / 2f, (getHeight() - 24 * u) / 2f);
            canvas.scale(u, u);
            paint.setStrokeWidth(2f);
            paint.setColor(type == TRASH ? 0xFFFF6B6B : type == EYE_OFF ? 0xFF7A828A : 0xFFD6DADF);
            android.graphics.Path path = new android.graphics.Path();
            if (type == EYE || type == EYE_OFF) {
                path.moveTo(2, 12);
                path.quadTo(12, 1, 22, 12);
                path.quadTo(12, 23, 2, 12);
                canvas.drawPath(path, paint);
                canvas.drawCircle(12, 12, 3, paint);
                if (type == EYE_OFF) canvas.drawLine(4, 3, 20, 21, paint);
            } else if (type == COPY) {
                canvas.drawRoundRect(8, 8, 21, 21, 2, 2, paint);
                path.moveTo(16, 4);
                path.lineTo(5, 4);
                path.lineTo(4, 5);
                path.lineTo(4, 16);
                canvas.drawPath(path, paint);
            } else {
                canvas.drawLine(4, 7, 20, 7, paint);
                path.moveTo(9, 7);
                path.lineTo(10, 3);
                path.lineTo(14, 3);
                path.lineTo(15, 7);
                path.moveTo(6, 7);
                path.lineTo(7, 21);
                path.lineTo(17, 21);
                path.lineTo(18, 7);
                canvas.drawPath(path, paint);
                canvas.drawLine(10, 11, 10, 17, paint);
                canvas.drawLine(14, 11, 14, 17, paint);
            }
        }
    }

    private static final class EditPage {
        private final EditorHost host;
        private final Activity activity;
        private final InbuiltModManager inbuilt;
        private final MoreButtonConfig working;
        private EditText nameInput;

        EditPage(EditorHost host, MoreButtonConfig working) {
            this.host = host;
            this.activity = host.activity;
            this.inbuilt = InbuiltModManager.getInstance(activity);
            this.working = working;
        }

        View buildInline(LinearLayout panel) {
            float d = density(activity);
            String key = working.overlayKey();

            ImageView icon = host.iconView(working, 72, d);
            panel.addView(icon, centeredMargin(10, d));

            TextView nameLabel = sectionLabel(activity, activity.getString(R.string.more_buttons_name), d);
            panel.addView(nameLabel);
            nameInput = new EditText(activity);
            nameInput.setSingleLine(true);
            nameInput.setText(working.name);
            nameInput.setTextColor(Color.WHITE);
            panel.addView(nameInput);
            host.onText(nameInput, value -> {
                if (value.isEmpty()) return;
                working.name = value;
                host.persist(working);
            });

            Button keyButton = actionButton(activity, "المفتاح: " + keyName(activity, working.keyCode));
            panel.addView(compact(keyButton, d));
            keyButton.setOnClickListener(v -> host.showKeyPicker(this));

            Button normalPick = actionButton(activity, "الأيقونة: " + svgName(activity, working.normalSvgName));
            LinearLayout iconRow = horizontal(activity);
            iconRow.addView(compact(normalPick, d), weighted());
            panel.addView(iconRow);
            normalPick.setOnClickListener(v -> host.showIconPicker(this, false));
            Button pressedPick = actionButton(activity, "أيقونة الضغط: " + svgName(activity, working.pressedSvgName));
            iconRow.addView(compact(pressedPick, d), weighted());
            pressedPick.setOnClickListener(v -> host.showIconPicker(this, true));

            panel.addView(sectionLabel(activity, "نوع الزر", d));
            int mode = working.repeatMs > 0 ? 2 : working.holdRepeatMs > 0 ? 3 : working.burstCount > 1 ? 4
                    : (working.keepHeld || working.toggle) ? 1 : 0;
            String[] names = {"عادي", "يبقى مكبوسًا", "تكرار تلقائي", "تكرار أثناء الضغط", "عدة نقرات بكبسة"};
            Button type = actionButton(activity, names[mode] + " ▾");
            panel.addView(compact(type, d));
            type.setOnClickListener(v -> new android.app.AlertDialog.Builder(activity)
                    .setItems(names, (dialog, chosen) -> {
                        if (chosen == mode) return;
                        working.toggle = false;
                        working.keepHeld = chosen == 1;
                        working.repeatMs = chosen == 2 ? 1000 : 0;
                        working.holdRepeatMs = chosen == 3 ? 100 : 0;
                        working.burstCount = chosen == 4 ? 4 : 0;
                        host.showEditPage(this);
                    })
                    .show());

            if (mode == 2) {
                host.addTimeField(panel, "كبسة كل", working.repeatMs, ms -> {
                    working.repeatMs = ms;
                    host.persist(working);
                }, d);
            }
            if (mode == 3) {
                host.addTimeField(panel, "وأنت كابس: كبسة كل", working.holdRepeatMs, ms -> {
                    working.holdRepeatMs = ms;
                    host.persist(working);
                }, d);
            }
            if (mode == 4) {
                EditText count = host.numberField(panel, "عدد النقرات (من 2 إلى 50)",
                        String.valueOf(working.burstCount), android.text.InputType.TYPE_CLASS_NUMBER, d);
                host.onText(count, value -> {
                    int number;
                    try {
                        number = Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        return;
                    }
                    if (number < 2 || number > 50) return;
                    working.burstCount = number;
                    host.persist(working);
                });
                host.addTimeField(panel, "السرعة: نقرة كل", working.burstGapMs, ms -> {
                    working.burstGapMs = ms;
                    host.persist(working);
                }, d);
            }

            addSlider(panel, activity.getString(R.string.more_buttons_button_size), 24, 100,
                    inbuilt.getOverlayButtonSize(key), " " + activity.getString(R.string.more_buttons_unit_dp),
                    value -> inbuilt.setOverlayButtonSize(key, value), d);
            addSlider(panel, activity.getString(R.string.more_buttons_opacity), 0, 100,
                    inbuilt.getOverlayOpacity(key), "%", value -> inbuilt.setOverlayOpacity(key, value), d);
            addSlider(panel, activity.getString(R.string.more_buttons_icon_size), 20, 80, working.iconScale, "%", value -> {
                if (value == working.iconScale) return;
                working.iconScale = value;
                host.persist(working);
            }, d);

            Switch colors = switchView(activity, activity.getString(R.string.more_buttons_keep_original_colors),
                    working.keepNormalColors);
            panel.addView(colors, topMargin(8, d));
            colors.setOnCheckedChangeListener((b, checked) -> {
                working.keepNormalColors = checked;
                working.keepPressedColors = checked;
                host.showEditPage(this);
            });
            Switch lock = switchView(activity, activity.getString(R.string.more_buttons_lock_position),
                    inbuilt.isOverlayLocked(key));
            panel.addView(lock);
            lock.setOnCheckedChangeListener((b, checked) -> inbuilt.setOverlayLocked(key, checked));
            Switch everywhere = switchView(activity, activity.getString(R.string.more_buttons_show_outside_hud),
                    inbuilt.isOverlayShowEverywhere(key));
            panel.addView(everywhere);
            everywhere.setOnCheckedChangeListener((b, checked) -> inbuilt.setOverlayShowEverywhere(key, checked));
            return nameLabel;
        }

        void syncName() {
            if (nameInput != null) working.name = nameInput.getText().toString();
        }

        void applyIcon(String svg, String name, boolean pressed) {
            if (pressed) {
                working.pressedSvg = svg;
                working.pressedSvgName = name;
            } else {
                working.normalSvg = svg;
                working.normalSvgName = name;
            }
            host.showEditPage(this);
        }

        void dispose() {
            nameInput = null;
        }


    }

    private interface IntConsumer {
        void accept(int value);
    }

    private static void addSlider(LinearLayout root, String label, int min, int max, int current,
                                  String suffix, IntConsumer consumer, float density) {
        root.addView(sectionLabel(root.getContext(), label, density));
        TextView value = valueText(root.getContext(), current + suffix);
        root.addView(value);
        SeekBar seek = new SeekBar(root.getContext());
        seek.setMin(min);
        seek.setMax(max);
        seek.setProgress(Math.max(min, Math.min(max, current)));
        root.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                value.setText(progress + suffix);
                consumer.accept(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }

    private static void refreshOverlays() {
        InbuiltOverlayManager overlayManager = InbuiltOverlayManager.getInstance();
        if (overlayManager != null && overlayManager.isModActive(ModIds.MORE_BUTTONS)) {
            overlayManager.refreshMoreButtons();
        }
    }

    private static LinearLayout screenRoot(Activity activity) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF111315);
        root.setClickable(true);
        root.setFocusable(true);
        return root;
    }

    private static LinearLayout vertical(android.content.Context context, int paddingDp) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(paddingDp * density(context));
        layout.setPadding(padding, padding, padding, padding);
        return layout;
    }

    private static LinearLayout horizontal(android.content.Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private static Button actionButton(android.content.Context context, String label) {
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        return button;
    }

    private static Switch switchView(android.content.Context context, String label, boolean checked) {
        Switch view = new Switch(context);
        view.setText(label);
        view.setTextColor(0xFFD6DADF);
        view.setChecked(checked);
        return view;
    }

    private static TextView text(android.content.Context context, String value, float size, int color) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private static TextView valueText(android.content.Context context, String value) {
        TextView view = text(context, value, 12, ACCENT);
        view.setGravity(Gravity.END);
        return view;
    }

    private static TextView sectionLabel(android.content.Context context, String value, float density) {
        TextView label = text(context, value, 12, 0xFFB8C0C8);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = Math.round(10 * density);
        label.setLayoutParams(params);
        return label;
    }

    private static LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    private static LinearLayout.LayoutParams topMargin(int dp, float density) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = Math.round(dp * density);
        return params;
    }

    private static LinearLayout.LayoutParams centeredMargin(int dp, float density) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.topMargin = Math.round(dp * density);
        return params;
    }

    private static LinearLayout.LayoutParams cardMargin(float density) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = Math.round(8 * density);
        return params;
    }

    private static float density(android.content.Context context) {
        return context.getResources().getDisplayMetrics().density;
    }

    private static String keyName(android.content.Context context, int glfwCode) {
        return KeyMapper.isKeyboardKey(glfwCode) ? KeyMapper.nameOf(glfwCode) : context.getString(R.string.more_buttons_choose_key);
    }

    private static String svgName(android.content.Context context, String name) {
        return name == null || name.trim().isEmpty() ? context.getString(R.string.more_buttons_no_svg_selected) : name;
    }

    private static void openUrl(Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(activity, url, Toast.LENGTH_LONG).show();
        }
    }

    private static byte[] readLimited(Activity activity, Uri uri, int limit) throws Exception {
        try (InputStream input = activity.getContentResolver().openInputStream(uri);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (input == null) throw new IllegalStateException();
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > limit) throw new IllegalArgumentException();
                output.write(buffer, 0, read);
            }
            return output.toByteArray();
        }
    }

    private static String displayName(Activity activity, Uri uri) {
        try (Cursor cursor = activity.getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    String value = cursor.getString(index);
                    if (value != null && !value.isEmpty()) return value;
                }
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last == null ? "icon.svg" : last;
    }
}
