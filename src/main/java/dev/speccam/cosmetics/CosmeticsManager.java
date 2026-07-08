package dev.speccam.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.speccam.camera.CameraController;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.MathHelper;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Screen-space cosmetic overlays for the spectator camera. Every cosmetic in
 * the catalog is free and available to all players equally — nothing is
 * locked, purchased, or randomized.
 */
public final class CosmeticsManager {
    private static final CosmeticsManager INSTANCE = new CosmeticsManager();

    public static CosmeticsManager get() {
        return INSTANCE;
    }

    /** 0..1: strength of the darkened screen edges. */
    private float vignette = 0f;
    /** 0..1: fraction of screen height covered by cinematic bars (total). */
    private float letterbox = 0f;
    /** ARGB tint drawn over the whole frame; alpha comes from tintStrength. */
    private int tintRgb = 0xFFFFFF;
    private float tintStrength = 0f;
    private boolean ruleOfThirds = false;
    private boolean recIndicator = false;
    private String activeStyle = "clean";

    /** Preset styles. Values: letterbox, vignette, tintRgb, tintStrength. */
    private static final Map<String, float[]> STYLES = new LinkedHashMap<>();

    static {
        STYLES.put("clean", new float[]{0f, 0f, 0xFFFFFF, 0f});
        STYLES.put("cinema", new float[]{0.12f, 0.25f, 0x0E2A33, 0.10f});
        STYLES.put("vintage", new float[]{0.06f, 0.45f, 0xC9A15A, 0.16f});
        STYLES.put("noir", new float[]{0.10f, 0.55f, 0x1A1A22, 0.28f});
        STYLES.put("dream", new float[]{0f, 0.30f, 0xFFE8F1, 0.12f});
        STYLES.put("action", new float[]{0.08f, 0.20f, 0x22303F, 0.10f});
    }

    private CosmeticsManager() {
    }

    // ------------------------------------------------------------------
    // Configuration
    // ------------------------------------------------------------------

    public void applyStyle(String name) {
        float[] style = STYLES.get(name == null ? "clean" : name.toLowerCase());
        if (style == null) return;
        activeStyle = name.toLowerCase();
        letterbox = style[0];
        vignette = style[1];
        tintRgb = (int) style[2];
        tintStrength = style[3];
    }

    public void setVignette(float value) {
        vignette = MathHelper.clamp(value, 0f, 1f);
        activeStyle = "custom";
    }

    public void setLetterbox(float value) {
        letterbox = MathHelper.clamp(value, 0f, 0.4f);
        activeStyle = "custom";
    }

    public void setTint(int rgb, float strength) {
        tintRgb = rgb & 0xFFFFFF;
        tintStrength = MathHelper.clamp(strength, 0f, 0.6f);
        activeStyle = "custom";
    }

    public void setRuleOfThirds(boolean enabled) {
        ruleOfThirds = enabled;
    }

    public void setRecIndicator(boolean enabled) {
        recIndicator = enabled;
    }

    // ------------------------------------------------------------------
    // Status
    // ------------------------------------------------------------------

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("style", activeStyle);
        o.addProperty("vignette", vignette);
        o.addProperty("letterbox", letterbox);
        o.addProperty("tint", String.format("#%06X", tintRgb));
        o.addProperty("tintStrength", tintStrength);
        o.addProperty("ruleOfThirds", ruleOfThirds);
        o.addProperty("recIndicator", recIndicator);
        return o;
    }

    public static JsonArray catalogJson() {
        JsonArray array = new JsonArray();
        for (String name : STYLES.keySet()) {
            JsonObject o = new JsonObject();
            o.addProperty("id", name);
            o.addProperty("free", true);
            array.add(o);
        }
        return array;
    }

    // ------------------------------------------------------------------
    // Rendering (registered as a HUD render callback)
    // ------------------------------------------------------------------

    public void render(DrawContext context) {
        if (!CameraController.get().isActive()) return;

        int width = context.getScaledWindowWidth();
        int height = context.getScaledWindowHeight();

        if (tintStrength > 0f) {
            int alpha = (int) (tintStrength * 255) << 24;
            context.fill(0, 0, width, height, alpha | tintRgb);
        }

        if (vignette > 0f) {
            int edge = (int) (vignette * 200) << 24; // black with alpha
            int band = Math.max(8, height / 4);
            context.fillGradient(0, 0, width, band, edge, 0);
            context.fillGradient(0, height - band, width, height, 0, edge);
            // Vertical bands drawn as stacked horizontal slices to fake a radial falloff.
            int sideBand = Math.max(8, width / 5);
            for (int i = 0; i < 8; i++) {
                int a = (int) ((vignette * 200) * (1.0 - i / 8.0) / 8.0) << 24;
                int inset = sideBand * i / 8;
                context.fill(inset, 0, inset + sideBand / 8, height, a);
                context.fill(width - inset - sideBand / 8, 0, width - inset, height, a);
            }
        }

        if (letterbox > 0f) {
            int bar = (int) (height * letterbox / 2f);
            context.fill(0, 0, width, bar, 0xFF000000);
            context.fill(0, height - bar, width, height, 0xFF000000);
        }

        if (ruleOfThirds) {
            int color = 0x50FFFFFF;
            context.fill(width / 3, 0, width / 3 + 1, height, color);
            context.fill(2 * width / 3, 0, 2 * width / 3 + 1, height, color);
            context.fill(0, height / 3, width, height / 3 + 1, color);
            context.fill(0, 2 * height / 3, width, 2 * height / 3 + 1, color);
        }

        if (recIndicator) {
            boolean blink = (System.currentTimeMillis() / 600) % 2 == 0;
            if (blink) {
                context.fill(12, 12, 20, 20, 0xFFE53935);
            }
        }
    }
}
