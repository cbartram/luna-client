package luna;

/**
 * Fills the color ramps of the title screen's flames.
 *
 * @author lare96
 */
public final class TitleFlamePalette {
    private TitleFlamePalette() {
    }

    /**
     * Fills the three intensity ramps consumed by the original flame simulation.
     */
    public static void fill(int[] primary, int[] alternate, int[] third) {
        for (int i = 0; i < 64; i++) {
            primary[i] = i * 0x40000;
            primary[i + 64] = 0xff0000 + 1024 * i;
            primary[i + 128] = 0xffff00 + 4 * i;
            primary[i + 192] = 0xffffff;
            alternate[i] = i * 1024;
            alternate[i + 64] = 65280 + 4 * i;
            alternate[i + 128] = 65535 + 0x40000 * i;
            alternate[i + 192] = 0xffffff;
            third[i] = i * 4;
            third[i + 64] = 255 + 0x40000 * i;
            third[i + 128] = 0xff00ff + 1024 * i;
            third[i + 192] = 0xffffff;
        }
    }
}
