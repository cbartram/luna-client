/**
 * The floor definitions of {@code flo.dat} as the world map colours them.
 * <p>
 * The game reads the same file into {@link TileDefinition}, but there the minimap colour is shifted by random amounts
 * and the colour a floor gives the minimap (opcode 7) is not kept. This copy keeps both without the randomness, so a
 * region paints the same every time. The values follow {@code TileDefinition.method209}.
 */
final class WorldMapFloors {
    /** The underlay blend inputs, as {@code TileDefinition.anInt323}, {@code anInt321}, {@code anInt322}, {@code anInt324}. */
    private final int[] blendHue, blendSaturation, blendLightness, blendWeight;
    /** The packed hue, saturation and lightness the minimap shows an overlay in. */
    private final int[] overlayHsl;
    /** The texture an overlay shows, or -1. */
    private final int[] textures;

    private WorldMapFloors(int count) {
        blendHue = new int[count];
        blendSaturation = new int[count];
        blendLightness = new int[count];
        blendWeight = new int[count];
        overlayHsl = new int[count];
        textures = new int[count];
        java.util.Arrays.fill(textures, -1);
    }

    /** Reads {@code flo.dat}, passing over unknown opcodes as {@code TileDefinition.method208} does. */
    static WorldMapFloors decode(byte[] data) {
        JagBuffer buffer = new JagBuffer(data);
        int count = buffer.getShort();
        WorldMapFloors floors = new WorldMapFloors(count);
        for (int floor = 0; floor < count; floor++) {
            int primary = -1, map = -1;
            while (true) {
                int opcode = buffer.getByte();
                if (opcode == 0) break;
                if (opcode == 1) {
                    primary = buffer.getTriByte();
                } else if (opcode == 2) {
                    floors.textures[floor] = buffer.getByte();
                } else if (opcode == 6) {
                    buffer.getString();
                } else if (opcode == 7) {
                    map = buffer.getTriByte();
                }
            }
            floors.set(floor, primary, map);
        }
        return floors;
    }

    /**
     * Builds floors from colours, for tests.
     *
     * @param colours the RGB colour of each floor
     * @param maps    the colour each floor gives the minimap (opcode 7), or -1 to use its own colour
     */
    static WorldMapFloors of(int[] colours, int[] maps, int[] textures) {
        WorldMapFloors floors = new WorldMapFloors(colours.length);
        for (int floor = 0; floor < colours.length; floor++) {
            floors.set(floor, colours[floor], maps == null ? -1 : maps[floor]);
            if (textures != null) floors.textures[floor] = textures[floor];
        }
        return floors;
    }

    private void set(int floor, int primary, int map) {
        if (primary != -1) {
            int[] hsl = hsl(primary);
            blendHue[floor] = hsl[3];
            blendSaturation[floor] = hsl[1];
            blendLightness[floor] = hsl[2];
            // the game reads opcode 7 after opcode 1 and puts the first colour back, all but the weight, which it
            // sets to the first colour's weighted hue
            blendWeight[floor] = map == -1 ? hsl[4] : hsl[3];
        }
        int shown = map != -1 ? map : primary;
        if (shown != -1) {
            int[] hsl = hsl(shown);
            overlayHsl[floor] = pack(hsl[0], hsl[1], hsl[2]);
        }
    }

    int count() {
        return textures.length;
    }

    int blendHue(int floor) {
        return blendHue[floor];
    }

    int blendSaturation(int floor) {
        return blendSaturation[floor];
    }

    int blendLightness(int floor) {
        return blendLightness[floor];
    }

    int blendWeight(int floor) {
        return blendWeight[floor];
    }

    int overlayHsl(int floor) {
        return overlayHsl[floor];
    }

    int texture(int floor) {
        return textures[floor];
    }

    /**
     * The hue, saturation, lightness, weighted hue and weight of an RGB colour, as {@code TileDefinition.method209}
     * works them out. Hue, saturation and lightness are kept within 0 to 255, as the game does before it packs them.
     */
    static int[] hsl(int rgb) {
        if (rgb == 0xff00ff) rgb = 0;
        double red = (rgb >> 16 & 0xff) / 256D;
        double green = (rgb >> 8 & 0xff) / 256D;
        double blue = (rgb & 0xff) / 256D;
        double min = Math.min(red, Math.min(green, blue));
        double max = Math.max(red, Math.max(green, blue));
        double hue = 0, saturation = 0, lightness = (min + max) / 2D;
        if (min != max) {
            if (lightness < 0.5D) saturation = (max - min) / (max + min);
            if (lightness >= 0.5D) saturation = (max - min) / (2D - max - min);
            if (red == max) hue = (green - blue) / (max - min);
            else if (green == max) hue = 2D + (blue - red) / (max - min);
            else if (blue == max) hue = 4D + (red - green) / (max - min);
        }
        hue /= 6D;
        int weight = (int) ((lightness > 0.5D ? (1.0D - lightness) : lightness) * saturation * 512D);
        if (weight < 1) weight = 1;
        return new int[] {clamp((int) (hue * 256D)), clamp((int) (saturation * 256D)),
                clamp((int) (lightness * 256D)), (int) (hue * weight), weight};
    }

    /** Packs hue, saturation and lightness into the 16 bit form of the colour table, as {@code Region.method177}. */
    static int pack(int hue, int saturation, int lightness) {
        if (lightness > 179) saturation /= 2;
        if (lightness > 192) saturation /= 2;
        if (lightness > 217) saturation /= 2;
        if (lightness > 243) saturation /= 2;
        return (hue / 4 << 10) + (saturation / 32 << 7) + lightness / 2;
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }
}
