package com.tom.firedragon.client;

/**
 * Pixel recoloring rules that turn the Ender Dragon into the Fire Dragon.
 * Colors are packed ARGB ints. Shading is kept, only the color changes:
 * <ul>
 *     <li>black → green</li>
 *     <li>gray → gold</li>
 *     <li>purple / magenta (eyes, mouth) → red</li>
 * </ul>
 */
public final class DragonPalette {
	/** Pixels darker than this (HSV value, 0..1) count as "black"; brighter gray pixels count as "gray". */
	static final float BLACK_LIMIT = 0.25F;

	private DragonPalette() {
	}

	/** Recolors a pixel of the dragon's main texture. */
	public static int body(int argb) {
		int alpha = argb >>> 24;

		if (alpha == 0) {
			return argb;
		}

		float[] hsv = toHsv(argb);
		float hue = hsv[0];
		float saturation = hsv[1];
		float value = hsv[2];

		if (isPurple(hue, saturation, value)) {
			return red(alpha, saturation, value);
		}

		if (saturation > 0.30F) {
			return argb; // some other real color: leave it alone
		}

		if (value < BLACK_LIMIT) {
			// Black → green. Brighten so the dark scales still read as green.
			float t = value / BLACK_LIMIT;
			return pack(alpha, 0.05F + 0.20F * t, 0.24F + 0.50F * t, 0.04F + 0.14F * t);
		}

		// Gray → gold, brighter grays become brighter gold.
		float k = 0.45F + 0.70F * value;
		return pack(alpha, 1.00F * k, 0.76F * k, 0.20F * k);
	}

	/** Recolors a pixel of the glowing eyes layer. */
	public static int eyes(int argb) {
		int alpha = argb >>> 24;

		if (alpha == 0) {
			return argb;
		}

		float[] hsv = toHsv(argb);

		if (isPurple(hsv[0], hsv[1], hsv[2]) || (hsv[1] > 0.15F && hsv[0] > 200.0F)) {
			return red(alpha, hsv[1], hsv[2]);
		}

		if (hsv[1] < 0.2F && hsv[2] > 0.5F) {
			// Pale highlight in the eye: hot orange-white instead of pale pink.
			float v = hsv[2];
			return pack(alpha, v, v * 0.62F, v * 0.40F);
		}

		return argb;
	}

	private static boolean isPurple(float hue, float saturation, float value) {
		return saturation > 0.18F && value > 0.10F && hue >= 240.0F && hue <= 345.0F;
	}

	private static int red(int alpha, float saturation, float value) {
		return fromHsv(alpha, 0.0F, Math.max(saturation, 0.85F), Math.max(value, 0.35F));
	}

	static float[] toHsv(int argb) {
		float r = ((argb >> 16) & 0xFF) / 255.0F;
		float g = ((argb >> 8) & 0xFF) / 255.0F;
		float b = (argb & 0xFF) / 255.0F;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float delta = max - min;
		float hue;

		if (delta == 0.0F) {
			hue = 0.0F;
		} else if (max == r) {
			hue = 60.0F * (((g - b) / delta) % 6.0F);
		} else if (max == g) {
			hue = 60.0F * (((b - r) / delta) + 2.0F);
		} else {
			hue = 60.0F * (((r - g) / delta) + 4.0F);
		}

		if (hue < 0.0F) {
			hue += 360.0F;
		}

		float saturation = max == 0.0F ? 0.0F : delta / max;
		return new float[] {hue, saturation, max};
	}

	static int fromHsv(int alpha, float hue, float saturation, float value) {
		float c = value * saturation;
		float x = c * (1.0F - Math.abs((hue / 60.0F) % 2.0F - 1.0F));
		float m = value - c;
		float r;
		float g;
		float b;

		if (hue < 60.0F) {
			r = c; g = x; b = 0.0F;
		} else if (hue < 120.0F) {
			r = x; g = c; b = 0.0F;
		} else if (hue < 180.0F) {
			r = 0.0F; g = c; b = x;
		} else if (hue < 240.0F) {
			r = 0.0F; g = x; b = c;
		} else if (hue < 300.0F) {
			r = x; g = 0.0F; b = c;
		} else {
			r = c; g = 0.0F; b = x;
		}

		return pack(alpha, r + m, g + m, b + m);
	}

	static int pack(int alpha, float r, float g, float b) {
		return (alpha << 24) | (channel(r) << 16) | (channel(g) << 8) | channel(b);
	}

	private static int channel(float value) {
		return Math.max(0, Math.min(255, Math.round(value * 255.0F)));
	}
}
