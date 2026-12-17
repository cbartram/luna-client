/**
 * Turns the game's packed 16 bit colours into RGB for the world map, with the arithmetic of
 * {@code ThreeDimensionalCanvas.initColorTable} at one fixed brightness. The game's own table moves with the
 * brightness setting and a small random offset, so the map keeps its own. Entries are worked out on first use.
 */
final class WorldMapPalette {
    /** The brightness of the game's "normal" setting; lower values are brighter. */
    static final double BRIGHTNESS = 0.8;

    private final double brightness;
    private final int[] colours = new int[0x10000];

    WorldMapPalette() {
        this(BRIGHTNESS);
    }

    WorldMapPalette(double brightness) {
        this.brightness = brightness;
    }

    /** The RGB colour of a packed colour: 6 bits hue, 3 bits saturation and 7 bits lightness. Never 0. */
    int rgb(int hsl) {
        hsl &= 0xffff;
        int colour = colours[hsl];
        if (colour == 0) {
            colour = compute(hsl >> 7, hsl & 0x7f);
            colours[hsl] = colour;
        }
        return colour;
    }

    private int compute(int hueSaturation, int lightnessStep) {
        double hue = (hueSaturation / 8) / 64D + 0.0078125D;
        double saturation = (hueSaturation & 7) / 8D + 0.0625D;
        double lightness = lightnessStep / 128D;
        double red = lightness, green = lightness, blue = lightness;
        double high = lightness < 0.5D ? lightness * (1.0D + saturation) : (lightness + saturation) - lightness * saturation;
        double low = 2D * lightness - high;
        double redHue = hue + 1D / 3D;
        if (redHue > 1.0D) redHue--;
        double blueHue = hue - 1D / 3D;
        if (blueHue < 0.0D) blueHue++;
        red = channel(low, high, redHue);
        green = channel(low, high, hue);
        blue = channel(low, high, blueHue);
        int rgb = ((int) (red * 256D) << 16) + ((int) (green * 256D) << 8) + (int) (blue * 256D);
        rgb = gamma(rgb, brightness);
        return rgb == 0 ? 1 : rgb;
    }

    private static double channel(double low, double high, double hue) {
        if (6D * hue < 1.0D) return low + (high - low) * 6D * hue;
        if (2D * hue < 1.0D) return high;
        if (3D * hue < 2D) return low + (high - low) * (2D / 3D - hue) * 6D;
        return low;
    }

    /** {@code ThreeDimensionalCanvas.gammaCorrect}: raises each channel to a power. */
    static int gamma(int rgb, double power) {
        double red = Math.pow((rgb >> 16) / 256D, power);
        double green = Math.pow((rgb >> 8 & 0xff) / 256D, power);
        double blue = Math.pow((rgb & 0xff) / 256D, power);
        return ((int) (red * 256D) << 16) + ((int) (green * 256D) << 8) + (int) (blue * 256D);
    }

    /**
     * The map colour of a texture, as {@code ThreeDimensionalCanvas.getTextureAverageColor} works it out from the
     * texture's palette, at this brightness.
     *
     * @return the colour, or 0 without a palette
     */
    int textureColour(int[] texturePalette) {
        if (texturePalette == null || texturePalette.length == 0) return 0;
        long red = 0, green = 0, blue = 0;
        for (int index = 0; index < texturePalette.length; index++) {
            int colour = gamma(texturePalette[index], brightness);
            if ((colour & 0xf8f8ff) == 0 && index != 0) colour = 1;
            red += colour >> 16 & 0xff;
            green += colour >> 8 & 0xff;
            blue += colour & 0xff;
        }
        int count = texturePalette.length;
        int average = (int) (red / count) << 16 | (int) (green / count) << 8 | (int) (blue / count);
        average = gamma(average, 1.4D);
        return average == 0 ? 1 : average;
    }
}
