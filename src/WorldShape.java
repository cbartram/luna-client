import java.util.Arrays;

/**
 * A closed shape on the screen, drawn as a smooth line around a see-through inside.
 * <p>
 * Corners are parts of pixels, and a pixel gets as much of the line's colour as the line covers of it, so the line stays
 * smooth and moves smoothly. The inside is filled row by row without that, because the line lies over its edge.
 */
final class WorldShape {
    private double[] x = new double[64], y = new double[64];
    private int size;
    /** The length of the edge that ends at each corner. */
    private double[] lengths = new double[64];
    /** Where the edges of the shape cross a row of pixels. */
    private double[] crossings = new double[64];
    /** How much the line covers of each pixel of a row, of 256. All 0 between two rows. */
    private int[] covered = new int[0];

    void clear() {
        size = 0;
    }

    void add(double x, double y) {
        if (size == this.x.length) {
            this.x = Arrays.copyOf(this.x, size * 2);
            this.y = Arrays.copyOf(this.y, size * 2);
            lengths = new double[size * 2];
            crossings = new double[size * 2];
        }
        this.x[size] = x;
        this.y[size++] = y;
    }

    int size() {
        return size;
    }

    double x(int corner) {
        return x[corner];
    }

    double y(int corner) {
        return y[corner];
    }

    /**
     * Draws the shape.
     *
     * @param pixels    a picture of {@code width} by {@code height} pixels, 0xRRGGBB
     * @param fill      how much of the colour the inside gets, from 0 to 256
     * @param lineWidth how wide the line is in pixels, half of it on either side of the edge
     */
    void draw(int[] pixels, int width, int height, int colour, int fill, double lineWidth) {
        if (size < 2) return;
        double reach = lineWidth / 2 + 0.5, top = y[0], bottom = y[0];
        for (int from = size - 1, to = 0; to < size; from = to++) {
            top = Math.min(top, y[to]);
            bottom = Math.max(bottom, y[to]);
            double alongX = x[to] - x[from], alongY = y[to] - y[from];
            lengths[to] = Math.sqrt(alongX * alongX + alongY * alongY);
        }
        if (covered.length < width) covered = new int[width];
        int last = pixel(bottom + reach, height);
        for (int row = pixel(top - reach, height); row < last; row++) {
            if (fill > 0) fillRow(pixels, row, width, colour, fill);
            int left = width, right = 0;
            for (int from = size - 1, to = 0; to < size; from = to++) {
                if (row + 0.5 < Math.min(y[from], y[to]) - reach || row + 0.5 > Math.max(y[from], y[to]) + reach) continue;
                long span = coverRow(row + 0.5, width, x[from], y[from], x[to], y[to], lengths[to], reach);
                left = Math.min(left, (int) (span >> 32));
                right = Math.max(right, (int) span);
            }
            for (int column = left; column < right; column++) {
                int alpha = covered[column];
                if (alpha == 0) continue;
                covered[column] = 0;
                int index = row * width + column;
                pixels[index] = alpha == 256 ? colour : blend(colour, pixels[index], alpha);
            }
        }
    }

    /** Fills the pixels of a row whose middle is inside. */
    private void fillRow(int[] pixels, int row, int width, int colour, int alpha) {
        double middle = row + 0.5;
        int count = 0;
        for (int from = size - 1, to = 0; to < size; from = to++) {
            if (y[from] <= middle == y[to] <= middle) continue;
            double at = x[from] + (x[to] - x[from]) * (middle - y[from]) / (y[to] - y[from]);
            int place = count++;
            for (; place > 0 && crossings[place - 1] > at; place--) crossings[place] = crossings[place - 1];
            crossings[place] = at;
        }
        for (int pair = 0; pair + 1 < count; pair += 2) {
            int end = row * width + pixel(crossings[pair + 1], width);
            for (int index = row * width + pixel(crossings[pair], width); index < end; index++)
                pixels[index] = blend(colour, pixels[index], alpha);
        }
    }

    /** The first pixel whose middle is not before a place, kept between 0 and the limit. */
    private static int pixel(double place, int limit) {
        return (int) Math.max(0, Math.min(limit, Math.ceil(place - 0.5)));
    }

    /**
     * Notes in {@link #covered} what an edge with round ends covers of the pixels of a row, which follows from how far their
     * middles are from it. A pixel where two edges meet keeps the larger part, so the corners are as smooth as the rest.
     *
     * @return the first pixel in the upper half, and the one after the last in the lower half
     */
    private long coverRow(double middle, int width, double fromX, double fromY, double toX, double toY, double length,
            double reach) {
        double alongX = length > 0 ? (toX - fromX) / length : 0, alongY = length > 0 ? (toY - fromY) / length : 0;
        // the row crosses the reach of the edge between the outermost of its round ends and its two long sides
        double left = Math.min(end(fromX, fromY, middle, reach, -1), end(toX, toY, middle, reach, -1));
        double right = Math.max(end(fromX, fromY, middle, reach, 1), end(toX, toY, middle, reach, 1));
        for (int side = -1; side <= 1 && alongY != 0; side += 2) {
            double sideX = fromX - alongY * reach * side, sideY = fromY + alongX * reach * side;
            double part = (middle - sideY) / alongY;
            if (part < 0 || part > length) continue;
            left = Math.min(left, sideX + alongX * part);
            right = Math.max(right, sideX + alongX * part);
        }
        if (left > right) return (long) width << 32;
        int first = pixel(left, width), end = pixel(right, width);
        double down = middle - fromY;
        for (int column = first; column < end; column++) {
            double across = column + 0.5 - fromX, along = across * alongX + down * alongY, distance;
            if (along <= 0) {
                distance = Math.sqrt(across * across + down * down);
            } else if (along >= length) {
                double pastX = column + 0.5 - toX, pastY = middle - toY;
                distance = Math.sqrt(pastX * pastX + pastY * pastY);
            } else {
                distance = Math.abs(across * alongY - down * alongX);
            }
            covered[column] = Math.max(covered[column], (int) Math.min(256, (reach - distance) * 256));
        }
        return (long) first << 32 | end;
    }

    /** Where a row leaves the circle around an end of a line, to the left (-1) or right (1), if it crosses it at all. */
    private static double end(double x, double y, double row, double radius, int side) {
        double square = radius * radius - (row - y) * (row - y);
        return square < 0 ? -side * Double.MAX_VALUE : x + side * Math.sqrt(square);
    }

    private static int blend(int colour, int background, int alpha) {
        int rest = 256 - alpha;
        return ((colour & 0xff00ff) * alpha + (background & 0xff00ff) * rest >>> 8 & 0xff00ff)
                | ((colour & 0xff00) * alpha + (background & 0xff00) * rest >>> 8 & 0xff00);
    }
}
