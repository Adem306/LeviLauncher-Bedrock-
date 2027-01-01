package org.levimc.launcher.core.mods.inbuilt.overlay;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.KeyEvent;
import android.widget.ImageButton;

import org.levimc.launcher.R;
import org.levimc.launcher.core.mods.inbuilt.MoreButtonsSvgBridge;
import org.levimc.launcher.core.mods.inbuilt.manager.MoreButtonsManager;
import org.levimc.launcher.core.mods.inbuilt.model.MoreButtonConfig;
import org.levimc.launcher.core.mods.inbuilt.nativemod.MoreButtonsMod;
import org.levimc.pojavcontrols.KeyMapper;

public final class MoreButtonOverlay extends BaseOverlayButton {
    private final String buttonId;
    private MoreButtonConfig config;
    private boolean active;
    private boolean keyDown;
    // With keepHeld, "active" is the user's latch and "keyDown" is what the game was sent.
    private boolean gameplayActive = true;
    private final android.os.Handler heldHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable syncHeld = this::syncHeldKey;
    private final Runnable pulse = this::pulseStep;
    private int tapsLeft; // -1 = repeat until stopped
    private Bitmap normalBitmap;
    private Bitmap pressedBitmap;

    public MoreButtonOverlay(Activity activity, MoreButtonConfig config) {
        super(activity);
        this.buttonId = config.id;
        this.config = config.copy();
    }

    public String getButtonId() {
        return buttonId;
    }

    @Override
    protected String getModId() {
        return config.overlayKey();
    }

    @Override
    protected int getIconResource() {
        return 0;
    }

    @Override
    protected void configureOverlayView(android.view.View view) {
        rebuildBitmaps();
        updateVisual();
        view.setContentDescription(config.name);
    }

    @Override
    protected void onButtonPressStart() {
        if (!MoreButtonConfig.isSupportedMapping(config.keyCode)) return;

        if (config.repeatMs > 0) {
            active = !active;
            stopPulses();
            if (active && gameplayActive) startRepeat();
            updateVisual();
            return;
        }

        if (config.holdRepeatMs > 0) {
            stopPulses();
            active = true;
            startRepeat();
            updateVisual();
            return;
        }

        if (config.burstCount > 1) {
            if (active) return;
            active = true;
            tapsLeft = config.burstCount;
            updateVisual();
            pulseStep();
            return;
        }

        if (config.keepHeld) {
            active = !active;
            syncHeldKey();
            updateVisual();
            return;
        }

        if (config.toggle) {
            active = !active;
            sendMappedInput(config.keyCode, active);
            updateVisual();
            return;
        }

        if (keyDown) return;
        keyDown = true;
        active = true;
        sendMappedInput(config.keyCode, true);
        updateVisual();
    }

    @Override
    protected void onButtonPressEnd() {
        if (config.repeatMs <= 0 && config.holdRepeatMs > 0) {
            active = false;
            stopPulses();
            updateVisual();
            return;
        }
        if (isPulseMode() || config.keepHeld || config.toggle || !keyDown) return;
        sendMappedInput(config.keyCode, false);
        keyDown = false;
        active = false;
        updateVisual();
    }

    /** Releases a latched key while a game screen is open, and presses it again afterwards. */
    public void setGameplayActive(boolean gameplay) {
        if (gameplayActive == gameplay) return;
        gameplayActive = gameplay;
        heldHandler.removeCallbacks(syncHeld);
        if (isPulseMode()) {
            stopPulses();
            if (config.repeatMs <= 0) {
                active = false;
                updateVisual();
            } else if (gameplay && active) {
                heldHandler.postDelayed(pulse, 150L);
                tapsLeft = -1;
            }
            return;
        }
        if (!config.keepHeld) return;
        // A short delay on the way back, so the game is ready to receive the key.
        if (gameplay) heldHandler.postDelayed(syncHeld, 150L);
        else syncHeldKey();
    }

    private boolean isPulseMode() {
        return config.repeatMs > 0 || config.holdRepeatMs > 0 || config.burstCount > 1;
    }

    private void startRepeat() {
        tapsLeft = -1;
        pulseStep();
    }

    /** Alternates key down and key up until the taps run out. */
    private void pulseStep() {
        long period = config.repeatMs > 0 ? config.repeatMs
                : config.holdRepeatMs > 0 ? config.holdRepeatMs : config.burstGapMs;
        long downTime = Math.min(40L, period / 2);
        if (!keyDown) {
            keyDown = true;
            sendMappedInput(config.keyCode, true);
            if (tapsLeft > 0) tapsLeft--;
            heldHandler.postDelayed(pulse, downTime);
            return;
        }
        keyDown = false;
        sendMappedInput(config.keyCode, false);
        if (tapsLeft == 0) {
            active = false;
            updateVisual();
            return;
        }
        heldHandler.postDelayed(pulse, Math.max(1L, period - downTime));
    }

    private void stopPulses() {
        heldHandler.removeCallbacks(pulse);
        if (keyDown) {
            keyDown = false;
            sendMappedInput(config.keyCode, false);
        }
    }

    private void syncHeldKey() {
        if (!config.keepHeld || !MoreButtonConfig.isSupportedMapping(config.keyCode)) return;
        boolean wanted = active && gameplayActive;
        if (wanted == keyDown) return;
        keyDown = wanted;
        sendMappedInput(config.keyCode, wanted);
    }

    @Override
    public void pauseInput() {
        if (config.keepHeld || isPulseMode()) setGameplayActive(false);
        else super.pauseInput();
    }

    @Override
    protected void onButtonClick() {
    }

    @Override
    public void hide() {
        heldHandler.removeCallbacks(syncHeld);
        heldHandler.removeCallbacks(pulse);
        if ((keyDown || active) && MoreButtonConfig.isSupportedMapping(config.keyCode)) {
            sendMappedInput(config.keyCode, false);
        }
        keyDown = false;
        active = false;
        super.hide();
        recycleBitmaps();
    }

    @Override
    public void applyConfigurationChanges() {
        MoreButtonConfig latest = MoreButtonsManager.getInstance(activity).getButton(buttonId);
        if (latest != null) {
            if ((keyDown || active)
                    && (latest.keyCode != config.keyCode || latest.toggle != config.toggle
                    || latest.keepHeld != config.keepHeld || latest.repeatMs != config.repeatMs
                    || latest.burstCount != config.burstCount || latest.holdRepeatMs != config.holdRepeatMs)
                    && MoreButtonConfig.isSupportedMapping(config.keyCode)) {
                heldHandler.removeCallbacks(pulse);
                sendMappedInput(config.keyCode, false);
                keyDown = false;
                active = false;
            }
            config = latest.copy();
            rebuildBitmaps();
            updateVisual();
        }
        super.applyConfigurationChanges();
    }

    /** In the HUD editor a disabled button is tinted red. */
    @Override
    protected int hudEditorColor(boolean selected) {
        if (!config.visible) return selected ? 0xCCFF3B30 : 0x77FF3B30;
        return super.hudEditorColor(selected);
    }

    private void sendMappedInput(int mappingCode, boolean down) {
        int bedrockCode = KeyMapper.toBedrock(mappingCode);
        if (bedrockCode <= 0) return;
        if (MoreButtonsMod.sendKey(bedrockCode, down)) return;
        int androidCode = KeyMapper.toAndroidKeyCode(mappingCode);
        if (androidCode == KeyEvent.KEYCODE_UNKNOWN) return;
        if (down) sendKeyDown(androidCode); else sendKeyUp(androidCode);
    }

    private void updateVisual() {
        if (!(overlayView instanceof ImageButton)) return;
        ImageButton button = (ImageButton) overlayView;
        button.setImageBitmap(active ? pressedBitmap : normalBitmap);
        button.setScaleType(ImageButton.ScaleType.FIT_CENTER);
        button.setAlpha(getButtonOpacity());
        button.setContentDescription(config.name);
    }

    private void rebuildBitmaps() {
        recycleBitmaps();
        normalBitmap = createButtonBitmap(activity, config, false);
        pressedBitmap = createButtonBitmap(activity, config, true);
    }

    private void recycleBitmaps() {
        if (normalBitmap != null && !normalBitmap.isRecycled()) normalBitmap.recycle();
        if (pressedBitmap != null && !pressedBitmap.isRecycled()) pressedBitmap.recycle();
        normalBitmap = null;
        pressedBitmap = null;
    }

    public static Bitmap createButtonBitmap(Activity activity, MoreButtonConfig config, boolean pressed) {
        Bitmap base = BitmapFactory.decodeResource(activity.getResources(),
                pressed ? R.drawable.more_button_base_pressed : R.drawable.more_button_base_normal);
        if (base == null) return Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
        Bitmap output = base.copy(Bitmap.Config.ARGB_8888, true);
        if (base != output && !base.isRecycled()) base.recycle();

        boolean hasPressedSvg = config.pressedSvg != null && !config.pressedSvg.trim().isEmpty();
        String svg = pressed && hasPressedSvg ? config.pressedSvg : config.normalSvg;
        if (svg == null || svg.trim().isEmpty()) return output;

        boolean keepColors = pressed ? config.keepPressedColors : config.keepNormalColors;
        if (!keepColors) {
            svg = MoreButtonsManager.recolorSvg(svg, pressed ? "#E6E6E6" : "#000000");
        }

        int iconSize = Math.max(96, Math.min(410, Math.round(512f * config.iconScale / 100f)));
        byte[] png = MoreButtonsSvgBridge.renderSvg(svg, iconSize, iconSize);
        if (png == null || png.length == 0) return output;
        Bitmap icon = BitmapFactory.decodeByteArray(png, 0, png.length);
        if (icon == null) return output;

        int left = (512 - iconSize) / 2 + config.iconOffsetX;
        int top = (512 - iconSize) / 2 + config.iconOffsetY + (pressed ? 8 : 0);
        Canvas canvas = new Canvas(output);
        canvas.drawBitmap(icon, null, new Rect(left, top, left + iconSize, top + iconSize), null);
        icon.recycle();
        return output;
    }
}
