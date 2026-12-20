import java.nio.ByteBuffer;
import java.util.Arrays;

import org.lwjgl.opengl.GL33C;

/**
 * The client's textures as one OpenGL texture array, with a layer of {@value #SIDE}x{@value #SIDE} texels for each. They
 * are stored unshaded, and the shader darkens them.
 *
 * <p>The texels come straight from {@link ThreeDimensionalCanvas#textures} and
 * {@link ThreeDimensionalCanvas#anIntArrayArray1549}. {@link ThreeDimensionalCanvas#getTexels} would mark each texture as
 * used, so that all of them were animated, and has room for only 20 at a time.</p>
 */
final class GlTextures {

    static final int SIDE = 128;
    private static final int LAYERS = 50;

    /** The bits that the software renderer keeps of a texel. */
    static final int COLOUR_MASK = 0xf8f8ff;
    /**
     * The alpha of a texel in a texture without holes, and in one with holes. A hole itself has 0. The software leaves a
     * pixel out when its shaded colour is 0, but only in textures with holes, so there a dark texel becomes a hole too
     * once the shade has taken the rest of it.
     */
    private static final int SOLID = 0xff << 24;
    private static final int BESIDE_HOLES = 0x80 << 24;

    private final int unit;
    private final boolean[] stale = new boolean[LAYERS];
    private final int[] texels = new int[SIDE * SIDE];

    /**
     * Makes the array in the current context and leaves it bound to a texture unit, such as {@code GL_TEXTURE1}, which it
     * keeps for itself.
     */
    GlTextures(int unit) {
        this.unit = unit;
        GL33C.glActiveTexture(unit);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_2D_ARRAY, GL33C.glGenTextures());
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D_ARRAY, GL33C.GL_TEXTURE_MIN_FILTER, GL33C.GL_NEAREST);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D_ARRAY, GL33C.GL_TEXTURE_MAG_FILTER, GL33C.GL_NEAREST);
        GL33C.glTexImage3D(GL33C.GL_TEXTURE_2D_ARRAY, 0, GL33C.GL_RGBA8, SIDE, SIDE, LAYERS, 0, GL33C.GL_BGRA,
                GL33C.GL_UNSIGNED_INT_8_8_8_8_REV, (ByteBuffer) null);
        allChanged();
    }

    /** The texels of one texture have to be uploaded again. */
    void changed(int id) {
        stale[id] = true;
    }

    /** The texels of every texture have to be uploaded again. */
    void allChanged() {
        Arrays.fill(stale, true);
    }

    /** Uploads the textures that changed since the last call, and nothing else. */
    void upload() {
        for (int id = 0; id < LAYERS; id++) {
            if (!stale[id]) continue;
            build(id);
            GL33C.glActiveTexture(unit);
            GL33C.glTexSubImage3D(GL33C.GL_TEXTURE_2D_ARRAY, 0, 0, 0, id, SIDE, SIDE, 1, GL33C.GL_BGRA,
                    GL33C.GL_UNSIGNED_INT_8_8_8_8_REV, texels);
            stale[id] = false;
        }
    }

    /** Textures are 64 or 128 texels wide, and only 64 in low memory. One that did not load is nothing but hole. */
    private void build(int id) {
        IndexedSprite texture = ThreeDimensionalCanvas.textures[id];
        int[] colours = ThreeDimensionalCanvas.anIntArrayArray1549[id];
        if (texture == null || colours == null) {
            Arrays.fill(texels, 0);
            return;
        }
        int shift = texture.width_1518 == 64 ? 1 : 0;
        boolean holes = false;
        for (int y = 0; y < SIDE; y++) {
            int row = (y >> shift) * (SIDE >> shift);
            for (int x = 0; x < SIDE; x++) {
                int texel = colours[texture.pixels_1516[row + (x >> shift)]] & COLOUR_MASK;
                texels[y * SIDE + x] = texel;
                holes |= texel == 0;
            }
        }
        int alpha = holes ? BESIDE_HOLES : SOLID;
        for (int index = 0; index < texels.length; index++) if (texels[index] != 0) texels[index] |= alpha;
    }
}
