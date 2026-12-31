package com.tirex.poweraux;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;

/**
 * Material 3 style color scheme generated from a seed color with OKLCH tonal
 * palettes (light and dark). Also supports a "dynamic" seed taken from the
 * system wallpaper.
 */
public final class Theme {

    public static final class Scheme {
        public boolean dark;
        public int primary, onPrimary, primaryContainer, onPrimaryContainer;
        public int secondary, onSecondary, secondaryContainer, onSecondaryContainer;
        public int tertiary, onTertiary, tertiaryContainer, onTertiaryContainer;
        public int surface, onSurface;
        public int surfaceContainerLowest, surfaceContainerLow, surfaceContainer;
        public int surfaceContainerHigh, surfaceContainerHighest;
        public int surfaceVariant, onSurfaceVariant;
        public int outline, outlineVariant;
        public int error, onError, errorContainer, onErrorContainer;
        public int ripple;      // ripple overlay color
        public int scrim;

        // Liquid Glass tokens (iOS 26 material): translucent fills, specular rim,
        // soft shadow, mesh backdrop and control surfaces.
        public int backdropTop, backdropBottom, backdropGlowA, backdropGlowB;
        public int glassFillTop, glassFillBottom, glassRimTop, glassRimBottom;
        public int glassShadow, glassTint, glassSelected, glassSelectedText;
        public int glassTrack, glassThumb, switchOn;
    }

    public static final int[] PRESET_SEEDS = {
            0xFF6750A4, // violet (M3 baseline)
            0xFF006A6A, // teal
            0xFF2E6C3B, // forest
            0xFF8A4E00, // amber
            0xFFA8314E, // rose
            0xFF3F5F8F, // slate blue
    };

    public static final String[] PRESET_NAMES = {
            "Violet", "Teal", "Forest", "Amber", "Rose", "Slate"
    };

    public static final int DEFAULT_SEED = PRESET_SEEDS[0];

    private Theme() {}

    /** Seed color from the system wallpaper, or DEFAULT_SEED. */
    public static int wallpaperSeed(Context c) {
        try {
            WallpaperManager wm = WallpaperManager.getInstance(c);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                android.app.WallpaperColors wc = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                if (wc != null) {
                    Color p = wc.getPrimaryColor();
                    if (p != null) return p.toArgb() | 0xFF000000;
                }
            }
        } catch (Throwable ignored) {
        }
        return DEFAULT_SEED;
    }

    public static boolean systemIsDark(Context c) {
        int mask = c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return mask == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** Builds a full Material 3 style scheme for the given seed and mode. */
    public static Scheme build(int seed, boolean dark) {
        double[] sc = argbToOklch(seed);
        double hue = sc[2];
        double chroma = Math.max(sc[1], 0.06);

        Scheme s = new Scheme();
        s.dark = dark;

        if (dark) {
            s.primary = tone(hue, chroma, 80);
            s.onPrimary = tone(hue, chroma, 20);
            s.primaryContainer = tone(hue, chroma, 30);
            s.onPrimaryContainer = tone(hue, chroma, 90);

            s.secondary = tone(hue, chroma * 0.33, 80);
            s.onSecondary = tone(hue, chroma * 0.33, 20);
            s.secondaryContainer = tone(hue, chroma * 0.33, 30);
            s.onSecondaryContainer = tone(hue, chroma * 0.33, 90);

            s.tertiary = tone(hue + 60.0, chroma * 0.75, 80);
            s.onTertiary = tone(hue + 60.0, chroma * 0.75, 20);
            s.tertiaryContainer = tone(hue + 60.0, chroma * 0.75, 30);
            s.onTertiaryContainer = tone(hue + 60.0, chroma * 0.75, 90);

            s.surface = tone(hue, chroma * 0.10, 6);
            s.onSurface = tone(hue, chroma * 0.10, 90);
            s.surfaceContainerLowest = tone(hue, chroma * 0.10, 4);
            s.surfaceContainerLow = tone(hue, chroma * 0.10, 10);
            s.surfaceContainer = tone(hue, chroma * 0.10, 12);
            s.surfaceContainerHigh = tone(hue, chroma * 0.10, 17);
            s.surfaceContainerHighest = tone(hue, chroma * 0.10, 22);

            s.surfaceVariant = tone(hue, chroma * 0.28, 30);
            s.onSurfaceVariant = tone(hue, chroma * 0.20, 80);

            s.outline = tone(hue, chroma * 0.16, 60);
            s.outlineVariant = tone(hue, chroma * 0.16, 30);

            s.error = tone(25, 0.15, 80);
            s.onError = tone(25, 0.15, 20);
            s.errorContainer = tone(25, 0.15, 30);
            s.onErrorContainer = tone(25, 0.15, 90);

            s.ripple = 0x33FFFFFF;
            s.scrim = 0xCC000000;

            // Liquid Glass — dark: deep hue-tinted backdrop so glass has depth to refract
            s.backdropTop = tone(hue, chroma * 0.32, 7);
            s.backdropBottom = tone(hue + 28, chroma * 0.46, 16);
            s.backdropGlowA = withAlpha(tone(hue, chroma * 0.95, 52), 0x66);
            s.backdropGlowB = withAlpha(tone(hue + 72, chroma * 0.85, 44), 0x55);
            s.glassFillTop = 0x2EFFFFFF;
            s.glassFillBottom = 0x12FFFFFF;
            s.glassRimTop = 0x66FFFFFF;
            s.glassRimBottom = 0x24FFFFFF;
            s.glassShadow = 0x80000000;
            s.glassTint = s.primary;
            s.glassSelected = 0xF2F4F4F7;
            s.glassSelectedText = 0xFF0C0C11;
            s.glassTrack = 0x33FFFFFF;
            s.glassThumb = 0xFFFFFFFF;
            s.switchOn = 0xFF30D158;
        } else {
            s.primary = tone(hue, chroma, 40);
            s.onPrimary = tone(hue, chroma, 100);
            s.primaryContainer = tone(hue, chroma, 90);
            s.onPrimaryContainer = tone(hue, chroma, 10);

            s.secondary = tone(hue, chroma * 0.33, 40);
            s.onSecondary = tone(hue, chroma * 0.33, 100);
            s.secondaryContainer = tone(hue, chroma * 0.33, 90);
            s.onSecondaryContainer = tone(hue, chroma * 0.33, 10);

            s.tertiary = tone(hue + 60.0, chroma * 0.75, 40);
            s.onTertiary = tone(hue + 60.0, chroma * 0.75, 100);
            s.tertiaryContainer = tone(hue + 60.0, chroma * 0.75, 90);
            s.onTertiaryContainer = tone(hue + 60.0, chroma * 0.75, 10);

            s.surface = tone(hue, chroma * 0.08, 98);
            s.onSurface = tone(hue, chroma * 0.08, 10);
            s.surfaceContainerLowest = tone(hue, chroma * 0.08, 100);
            s.surfaceContainerLow = tone(hue, chroma * 0.08, 96);
            s.surfaceContainer = tone(hue, chroma * 0.08, 94);
            s.surfaceContainerHigh = tone(hue, chroma * 0.08, 92);
            s.surfaceContainerHighest = tone(hue, chroma * 0.08, 90);

            s.surfaceVariant = tone(hue, chroma * 0.25, 90);
            s.onSurfaceVariant = tone(hue, chroma * 0.18, 30);

            s.outline = tone(hue, chroma * 0.16, 50);
            s.outlineVariant = tone(hue, chroma * 0.16, 80);

            s.error = tone(25, 0.15, 40);
            s.onError = tone(25, 0.15, 100);
            s.errorContainer = tone(25, 0.15, 90);
            s.onErrorContainer = tone(25, 0.15, 10);

            s.ripple = 0x1F000000;
            s.scrim = 0x99000000;

            // Liquid Glass — light: airy lavender-white backdrop with soft colour bloom
            s.backdropTop = tone(hue, chroma * 0.08, 98);
            s.backdropBottom = tone(hue + 20, chroma * 0.18, 93);
            s.backdropGlowA = withAlpha(tone(hue, chroma * 0.55, 88), 0x88);
            s.backdropGlowB = withAlpha(tone(hue + 60, chroma * 0.45, 90), 0x66);
            s.glassFillTop = 0x99FFFFFF;
            s.glassFillBottom = 0x5CFFFFFF;
            s.glassRimTop = 0xFFFFFFFF;
            s.glassRimBottom = 0x80FFFFFF;
            s.glassShadow = 0x1F241A4D;
            s.glassTint = s.primary;
            s.glassSelected = 0xFFFFFFFF;
            s.glassSelectedText = 0xFF111116;
            s.glassTrack = 0x1F000000;
            s.glassThumb = 0xFFFFFFFF;
            s.switchOn = 0xFF34C759;
        }
        return s;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    // ------------------------------------------------------------------
    // OKLCH helpers
    // ------------------------------------------------------------------

    /** Tone = perceived lightness 0..100 mapped onto OKLab L. */
    private static int tone(double hueDeg, double chroma, double tone) {
        double L = clamp01(tone / 100.0);
        // reduce chroma until the color fits sRGB (gamut clamp)
        double c = Math.max(0, chroma);
        for (int i = 0; i < 24; i++) {
            double[] rgb = oklchToLinear(L, c, hueDeg);
            if (inGamut(rgb)) return linearToArgb(rgb[0], rgb[1], rgb[2]);
            c *= 0.88;
            if (c < 0.0005) break;
        }
        double[] rgb = oklchToLinear(L, 0, hueDeg);
        return linearToArgb(rgb[0], rgb[1], rgb[2]);
    }

    private static double clamp01(double v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    private static boolean inGamut(double[] rgb) {
        return rgb[0] >= -0.001 && rgb[0] <= 1.001
                && rgb[1] >= -0.001 && rgb[1] <= 1.001
                && rgb[2] >= -0.001 && rgb[2] <= 1.001;
    }

    private static int linearToArgb(double r, double g, double b) {
        int R = (int) Math.round(255 * srgbEncode(clamp01(r)));
        int G = (int) Math.round(255 * srgbEncode(clamp01(g)));
        int B = (int) Math.round(255 * srgbEncode(clamp01(b)));
        return 0xFF000000 | (R << 16) | (G << 8) | B;
    }

    private static double srgbEncode(double c) {
        return c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1.0 / 2.4) - 0.055;
    }

    private static double srgbDecode(double c) {
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    /** Returns {L, C, H(deg)} for an ARGB color. */
    public static double[] argbToOklch(int argb) {
        double r = srgbDecode(((argb >> 16) & 0xFF) / 255.0);
        double g = srgbDecode(((argb >> 8) & 0xFF) / 255.0);
        double b = srgbDecode((argb & 0xFF) / 255.0);
        double l = 0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b;
        double m = 0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b;
        double s = 0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b;
        double l_ = Math.cbrt(l), m_ = Math.cbrt(m), s_ = Math.cbrt(s);
        double L = 0.2104542553 * l_ + 0.7936177850 * m_ - 0.0040720468 * s_;
        double A = 1.9779984951 * l_ - 2.4285922050 * m_ + 0.4505937099 * s_;
        double B = 0.0259040371 * l_ + 0.7827717662 * m_ - 0.8086757660 * s_;
        double C = Math.sqrt(A * A + B * B);
        double H = Math.toDegrees(Math.atan2(B, A));
        if (H < 0) H += 360.0;
        return new double[]{L, C, H};
    }

    private static double[] oklchToLinear(double L, double C, double hueDeg) {
        double h = Math.toRadians(hueDeg);
        double A = C * Math.cos(h);
        double B = C * Math.sin(h);
        double l_ = L + 0.3963377774 * A + 0.2158037573 * B;
        double m_ = L - 0.1055613458 * A - 0.0638541728 * B;
        double s_ = L - 0.0894841775 * A - 1.2914855480 * B;
        double l = l_ * l_ * l_, m = m_ * m_ * m_, s = s_ * s_ * s_;
        double r = +4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s;
        double g = -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s;
        double b = -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s;
        return new double[]{r, g, b};
    }
}
