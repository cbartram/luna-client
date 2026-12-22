/**
 * A sprite group decoded from a newer game cache, where each group holds one or more frames that share a palette.
 * <p>
 * The group ends in a footer: the frame count in its last two bytes, then (read backwards) each frame's offset and
 * size, the largest frame size, and the palette. Pixel data starts at the beginning of the group. Each frame stores
 * palette indices row by row or column by column, and optionally one alpha byte per pixel in the same order. Index 0
 * is see-through. A frame whose alpha bytes are all 0 does not use them: its pixels are opaque. Frames are kept as
 * ARGB pixels with alpha 0 where nothing is drawn.
 */
final class OsrsSprite {

    final int maxWidth;
    final int maxHeight;
    final Frame[] frames;

    /** One image of a sprite group, placed at its offset inside the group's largest frame size. */
    static final class Frame {
        final int offsetX;
        final int offsetY;
        final int width;
        final int height;
        final int[] argb;

        Frame(int offsetX, int offsetY, int width, int height, int[] argb) {
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.width = width;
            this.height = height;
            this.argb = argb;
        }
    }

    private OsrsSprite(int maxWidth, int maxHeight, Frame[] frames) {
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.frames = frames;
    }

    /**
     * Decodes a sprite group.
     *
     * @throws IllegalArgumentException when the data is too short for the sizes it declares
     */
    static OsrsSprite decode(byte[] data) {
        if (data.length < 9) throw new IllegalArgumentException("sprite group is too short");
        int count = unsignedShort(data, data.length - 2);
        int footer = data.length - 7 - count * 8;
        if (count == 0 || footer < 0) throw new IllegalArgumentException("bad sprite frame count " + count);
        int maxWidth = unsignedShort(data, footer);
        int maxHeight = unsignedShort(data, footer + 2);
        int paletteSize = (data[footer + 4] & 0xff) + 1;
        int[] offsetX = new int[count], offsetY = new int[count], width = new int[count], height = new int[count];
        int position = footer + 5;
        for (int i = 0; i < count; i++, position += 2) offsetX[i] = unsignedShort(data, position);
        for (int i = 0; i < count; i++, position += 2) offsetY[i] = unsignedShort(data, position);
        for (int i = 0; i < count; i++, position += 2) width[i] = unsignedShort(data, position);
        for (int i = 0; i < count; i++, position += 2) height[i] = unsignedShort(data, position);

        int paletteStart = footer - (paletteSize - 1) * 3;
        if (paletteStart < 0) throw new IllegalArgumentException("sprite palette does not fit");
        int[] palette = new int[paletteSize];
        for (int i = 1; i < paletteSize; i++) {
            int offset = paletteStart + (i - 1) * 3;
            int colour = (data[offset] & 0xff) << 16 | (data[offset + 1] & 0xff) << 8 | data[offset + 2] & 0xff;
            palette[i] = colour == 0 ? 1 : colour;
        }

        Frame[] frames = new Frame[count];
        position = 0;
        for (int frame = 0; frame < count; frame++) {
            int w = width[frame], h = height[frame], pixels = w * h;
            int[] argb = new int[pixels];
            // every frame has a flags byte, an empty one too
            if (position >= paletteStart) throw new IllegalArgumentException("sprite pixels do not fit");
            int flags = data[position++] & 0xff;
            boolean columns = (flags & 1) != 0;
            boolean alpha = (flags & 2) != 0;
            if (pixels > 0) {
                if (position + pixels * (alpha ? 2 : 1) > paletteStart)
                    throw new IllegalArgumentException("sprite pixels do not fit");
                for (int i = 0; i < pixels; i++) {
                    int index = data[position++] & 0xff;
                    if (index >= paletteSize) throw new IllegalArgumentException("sprite colour out of range");
                    int target = columns ? i / h + i % h * w : i;
                    argb[target] = index == 0 ? 0 : 0xff000000 | palette[index];
                }
                if (alpha) {
                    if (anyNonZero(data, position, pixels)) {
                        for (int i = 0; i < pixels; i++) {
                            int target = columns ? i / h + i % h * w : i;
                            int value = data[position + i] & 0xff;
                            if (argb[target] != 0) argb[target] = value << 24 | argb[target] & 0xffffff;
                        }
                    }
                    position += pixels;
                }
            }
            frames[frame] = new Frame(offsetX[frame], offsetY[frame], w, h, argb);
        }
        return new OsrsSprite(maxWidth, maxHeight, frames);
    }

    /**
     * Copies a frame into an {@link RgbSprite}. The client's sprites have no partial transparency, so pixels at least
     * half opaque are drawn and the rest are see-through.
     */
    RgbSprite toRgbSprite(int frameIndex) {
        Frame frame = frames[frameIndex];
        RgbSprite sprite = new RgbSprite(frame.width, frame.height);
        for (int i = 0; i < frame.argb.length; i++) {
            sprite.pixels_1489[i] = opaque(frame.argb[i]) ? visibleRgb(frame.argb[i]) : 0;
        }
        sprite.attrib_492 = frame.offsetX;
        sprite.attrib_1493 = frame.offsetY;
        sprite.width_1494 = maxWidth;
        sprite.height_1495 = maxHeight;
        return sprite;
    }

    /** Copies a frame into an {@link IndexedSprite}, reducing its colours to a palette when needed. */
    IndexedSprite toIndexedSprite(int frameIndex) {
        Frame frame = frames[frameIndex];
        return Palette.indexed(frame.argb, frame.width, frame.height, maxWidth, maxHeight, frame.offsetX, frame.offsetY);
    }

    static boolean opaque(int argb) {
        return argb >>> 24 >= 128;
    }

    /** The colour of a drawn pixel, never 0, which the client's sprites use for see-through. */
    static int visibleRgb(int argb) {
        int rgb = argb & 0xffffff;
        return rgb == 0 ? 1 : rgb;
    }

    private static boolean anyNonZero(byte[] data, int offset, int length) {
        for (int i = offset; i < offset + length; i++) {
            if (data[i] != 0) return true;
        }
        return false;
    }

    private static int unsignedShort(byte[] data, int offset) {
        return (data[offset] & 0xff) << 8 | data[offset + 1] & 0xff;
    }

    /** Builds indexed sprites from ARGB pixels, which allow at most 255 colours plus see-through. */
    static final class Palette {

        private static final int MAX_COLOURS = 255;

        private Palette() {
        }

        static IndexedSprite indexed(int[] argb, int width, int height, int maxWidth, int maxHeight,
                                     int offsetX, int offsetY) {
            java.util.Map<Integer, Integer> counts = new java.util.HashMap<>();
            for (int pixel : argb) {
                if (opaque(pixel)) counts.merge(visibleRgb(pixel), 1, Integer::sum);
            }
            int[] colours = new int[counts.size()];
            int[] weights = new int[counts.size()];
            int n = 0;
            for (java.util.Map.Entry<Integer, Integer> entry : counts.entrySet()) {
                colours[n] = entry.getKey();
                weights[n++] = entry.getValue();
            }
            int[] palette;
            java.util.Map<Integer, Integer> lookup = new java.util.HashMap<>();
            if (colours.length <= MAX_COLOURS) {
                palette = new int[colours.length + 1];
                for (int i = 0; i < colours.length; i++) {
                    palette[i + 1] = colours[i];
                    lookup.put(colours[i], i + 1);
                }
            } else {
                palette = medianCut(colours, weights, lookup);
            }
            byte[] pixels = new byte[argb.length];
            for (int i = 0; i < argb.length; i++) {
                if (opaque(argb[i])) pixels[i] = (byte) (int) lookup.get(visibleRgb(argb[i]));
            }
            return new IndexedSprite(maxWidth, maxHeight, offsetX, offsetY, width, height, pixels, palette);
        }

        /**
         * Splits the colours into at most 255 boxes, each time halving the box with the widest channel range at its
         * weighted median, and uses each box's weighted mean as its palette colour.
         */
        private static int[] medianCut(int[] colours, int[] weights, java.util.Map<Integer, Integer> lookup) {
            java.util.List<int[]> boxes = new java.util.ArrayList<>();
            int[] all = new int[colours.length];
            for (int i = 0; i < all.length; i++) all[i] = i;
            boxes.add(all);
            while (boxes.size() < MAX_COLOURS) {
                int best = -1, bestRange = 0, bestChannel = 0;
                for (int b = 0; b < boxes.size(); b++) {
                    int[] box = boxes.get(b);
                    if (box.length < 2) continue;
                    for (int shift = 0; shift <= 16; shift += 8) {
                        int min = 255, max = 0;
                        for (int index : box) {
                            int value = colours[index] >> shift & 0xff;
                            min = Math.min(min, value);
                            max = Math.max(max, value);
                        }
                        if (max - min > bestRange) {
                            bestRange = max - min;
                            best = b;
                            bestChannel = shift;
                        }
                    }
                }
                if (best == -1) break;
                int[] box = boxes.remove(best);
                int shift = bestChannel;
                Integer[] sorted = new Integer[box.length];
                for (int i = 0; i < box.length; i++) sorted[i] = box[i];
                java.util.Arrays.sort(sorted, (a, b) -> Integer.compare(colours[a] >> shift & 0xff, colours[b] >> shift & 0xff));
                long total = 0;
                for (int index : box) total += weights[index];
                long running = 0;
                int split = 1;
                for (int i = 0; i < sorted.length - 1; i++) {
                    running += weights[sorted[i]];
                    split = i + 1;
                    if (running * 2 >= total) break;
                }
                int[] low = new int[split], high = new int[sorted.length - split];
                for (int i = 0; i < sorted.length; i++) {
                    if (i < split) low[i] = sorted[i];
                    else high[i - split] = sorted[i];
                }
                boxes.add(low);
                boxes.add(high);
            }
            int[] palette = new int[boxes.size() + 1];
            for (int b = 0; b < boxes.size(); b++) {
                long red = 0, green = 0, blue = 0, total = 0;
                for (int index : boxes.get(b)) {
                    int weight = weights[index];
                    red += (long) (colours[index] >> 16 & 0xff) * weight;
                    green += (long) (colours[index] >> 8 & 0xff) * weight;
                    blue += (long) (colours[index] & 0xff) * weight;
                    total += weight;
                }
                int mean = (int) (red / total) << 16 | (int) (green / total) << 8 | (int) (blue / total);
                palette[b + 1] = mean == 0 ? 1 : mean;
                for (int index : boxes.get(b)) lookup.put(colours[index], b + 1);
            }
            return palette;
        }
    }
}
