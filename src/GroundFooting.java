/**
 * Where an object larger than one tile stands, for a model that takes the shape of the ground under each of its vertices.
 *
 * @param heights the height of the corners of the tiles, by x and y, on the plane the object stands on.
 * @param x where the model is drawn, in scene units, and the same for {@code z}.
 * @param height the height the model is drawn at, which grows downwards.
 * @param yaw how far {@code Model.render} turns the model, where 2048 is a full turn.
 */
record GroundFooting(int[][] heights, int x, int z, int height, int yaw) {

    /**
     * The footing of an object as {@code Region} places it: types 10 and 11 stand in the middle of their footprint and
     * the others in the middle of their tile, at the mean height of the corners of their first tile.
     *
     * @return null for an object that takes no shape from the ground under its vertices: one of a single tile, one that
     *         never follows the ground, and a wall decoration.
     */
    static GroundFooting of(ObjectDefinition definition, int type, int orientation, int[][] heights, int tileX,
            int tileY) {
        if (definition.anInt801 <= 1 && definition.anInt775 <= 1) return null;
        // An object with children takes the shape of one of them, which may follow the ground.
        if (!definition.aBoolean769 && definition.anIntArray805 == null) return null;
        if (type >= 4 && type <= 8) return null;
        int width = 1;
        int length = 1;
        if (type == 10 || type == 11) {
            boolean turned = orientation == 1 || orientation == 3;
            width = turned ? definition.anInt775 : definition.anInt801;
            length = turned ? definition.anInt801 : definition.anInt775;
        }
        int height = heights[tileX][tileY] + heights[tileX + 1][tileY] + heights[tileX + 1][tileY + 1]
                + heights[tileX][tileY + 1] >> 2;
        return new GroundFooting(heights, tileX * 128 + width * 64, tileY * 128 + length * 64, height,
                type == 11 ? 256 : 0);
    }
}
