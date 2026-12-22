import java.nio.charset.StandardCharsets;

/**
 * Reads the definitions of a newer game cache into the client's own definition classes. Only what decides how something
 * looks is kept, everything else is skipped. The numbers of models and animations are those of the newer cache. Recent
 * revisions have attributes of their own for model numbers of 32 bits, older ones only those of 16 bits. Both are read.
 * <p>
 * Every method throws an {@link IllegalArgumentException} for a definition it does not understand, because the length of
 * an unknown attribute is not known either.
 */
final class ModernDefinitions {

    /** How many colours a spot animation or a body part can replace. */
    private static final int SMALL_RECOLOURS = 6;

    private ModernDefinitions() {
    }

    /** Reads the attribute with this number. */
    private interface Attributes {
        void read(int attribute, JagBuffer buffer);
    }

    private static void read(byte[] data, Attributes attributes) {
        JagBuffer buffer = new JagBuffer(data);
        try {
            for (int attribute = buffer.getByte(); attribute != 0; attribute = buffer.getByte())
                attributes.read(attribute, buffer);
        } catch (IndexOutOfBoundsException exception) {
            throw new IllegalArgumentException("definition is cut short", exception);
        }
        if (buffer.position != data.length) throw new IllegalArgumentException("definition has bytes left over");
    }

    /** An item, or null if it is drawn with textures in place of others, which the client cannot do. */
    static ItemDefinition item(byte[] data) {
        ItemDefinition item = new ItemDefinition();
        item.reset();
        boolean[] retextured = {false};
        read(data, (attribute, buffer) -> {
            switch (attribute) {
                case 1 -> item.modelId = buffer.getShort();
                case 2 -> item.name = string(buffer);
                case 4 -> item.modelScale = buffer.getShort();
                case 5 -> item.modelRotationX = buffer.getShort();
                case 6 -> item.modelRotationY = buffer.getShort();
                case 7 -> item.modelOffsetX = (short) buffer.getShort();
                case 8 -> item.modelOffsetY = (short) buffer.getShort();
                case 11, 15, 16, 65, 160, 251 -> { }
                case 23 -> {
                    item.anInt353 = buffer.getShort();
                    item.aByte378 = buffer.getSignedByte();
                }
                case 24 -> item.anInt331 = buffer.getShort();
                case 25 -> {
                    item.anInt326 = buffer.getShort();
                    item.aByte330 = buffer.getSignedByte();
                }
                case 26 -> item.anInt355 = buffer.getShort();
                case 40 -> {
                    int[][] colours = pairs(buffer);
                    item.srcColors = colours[0];
                    item.destColors = colours[1];
                }
                case 41 -> {
                    pairs(buffer);
                    retextured[0] = true;
                }
                case 43 -> {
                    buffer.position++;
                    while (buffer.getByte() != 0) string(buffer);
                }
                case 44 -> item.modelId = buffer.getInt();
                case 45 -> {
                    item.anInt353 = buffer.getInt();
                    item.aByte378 = buffer.getSignedByte();
                }
                case 46 -> item.anInt331 = buffer.getInt();
                case 47 -> item.anInt370 = buffer.getInt();
                case 48 -> {
                    item.anInt326 = buffer.getInt();
                    item.aByte330 = buffer.getSignedByte();
                }
                case 49 -> item.anInt355 = buffer.getInt();
                case 50 -> item.anInt367 = buffer.getInt();
                case 51 -> item.anInt334 = buffer.getInt();
                case 52 -> item.anInt361 = buffer.getInt();
                case 53 -> item.anInt375 = buffer.getInt();
                case 54 -> item.anInt362 = buffer.getInt();
                case 78 -> item.anInt370 = buffer.getShort();
                case 79 -> item.anInt367 = buffer.getShort();
                case 90 -> item.anInt334 = buffer.getShort();
                case 91 -> item.anInt375 = buffer.getShort();
                case 92 -> item.anInt361 = buffer.getShort();
                case 93 -> item.anInt362 = buffer.getShort();
                case 95 -> item.anInt339 = buffer.getShort();
                case 110 -> item.anInt366 = buffer.getShort();
                case 111 -> item.anInt357 = buffer.getShort();
                case 112 -> item.anInt368 = buffer.getShort();
                case 113 -> item.anInt354 = buffer.getSignedByte();
                case 114 -> item.anInt358 = buffer.getSignedByte() * 5;
                case 3, 9, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39 -> string(buffer);
                case 13, 14, 27, 42, 115 -> buffer.position++;
                case 10, 75, 94, 97, 98, 139, 140, 148, 149 -> buffer.position += 2;
                case 12, 100, 101, 102, 103, 104, 105, 106, 107, 108, 109 -> buffer.position += 4;
                case 161 -> skip(buffer, 2 * buffer.getShort());
                case 249 -> parameters(buffer);
                default -> throw unknown(attribute);
            }
        });
        return retextured[0] ? null : item;
    }

    /** An NPC, or null if it is drawn with textures in place of others. */
    static NpcDefinition npc(byte[] data) {
        NpcDefinition npc = new NpcDefinition();
        boolean[] retextured = {false};
        read(data, (attribute, buffer) -> {
            switch (attribute) {
                case 1 -> npc.anIntArray626 = shorts(buffer);
                case 2 -> npc.name = string(buffer);
                case 13 -> npc.anInt621 = shortOrNone(buffer);
                case 14 -> npc.anInt645 = shortOrNone(buffer);
                case 17 -> {
                    npc.anInt645 = shortOrNone(buffer);
                    npc.anInt643 = shortOrNone(buffer);
                    npc.anInt641 = shortOrNone(buffer);
                    npc.anInt633 = shortOrNone(buffer);
                }
                case 40 -> {
                    int[][] colours = pairs(buffer);
                    npc.anIntArray634 = colours[0];
                    npc.anIntArray656 = colours[1];
                }
                case 41 -> {
                    pairs(buffer);
                    retextured[0] = true;
                }
                case 60 -> npc.anIntArray625 = shorts(buffer);
                case 61 -> npc.anIntArray626 = ints(buffer);
                case 62 -> npc.anIntArray625 = ints(buffer);
                case 93, 99, 107, 109, 111, 122, 123, 129, 130, 145, 147 -> { }
                case 97 -> npc.anInt632 = buffer.getShort();
                case 98 -> npc.anInt630 = buffer.getShort();
                case 100 -> npc.anInt663 = buffer.getSignedByte();
                case 101 -> npc.anInt658 = buffer.getSignedByte() * 5;
                case 102 -> headIcons(buffer);
                case 106 -> shapes(buffer, false);
                case 118 -> shapes(buffer, true);
                case 3, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39 -> string(buffer);
                case 12 -> buffer.position++;
                case 15, 16, 18, 74, 75, 76, 77, 78, 79, 90, 91, 92, 95, 103, 114, 116, 124, 126, 146 ->
                        buffer.position += 2;
                case 115, 117 -> buffer.position += 8;
                case 249 -> parameters(buffer);
                case 251 -> option(buffer, 2);
                case 252 -> option(buffer, 13);
                default -> throw unknown(attribute);
            }
        });
        return retextured[0] ? null : npc;
    }

    /** An object, or null if it is drawn with textures in place of others. */
    static ObjectDefinition object(byte[] data) {
        try {
            return object(data, 1);
        } catch (IllegalArgumentException exception) {
            // Caches from before 2024 have one byte less in the attributes for ambient sounds.
            return object(data, 0);
        }
    }

    private static ObjectDefinition object(byte[] data, int soundBytes) {
        ObjectDefinition object = new ObjectDefinition();
        object.reset();
        boolean[] retextured = {false};
        read(data, (attribute, buffer) -> {
            switch (attribute) {
                case 1, 6 -> {
                    int count = buffer.getByte();
                    int[] models = new int[count], types = new int[count];
                    for (int i = 0; i < count; i++) {
                        models[i] = attribute == 1 ? buffer.getShort() : buffer.getInt();
                        types[i] = buffer.getByte();
                    }
                    if (count > 0 && object.anIntArray763 == null) {
                        object.anIntArray763 = models;
                        object.anIntArray789 = types;
                    }
                }
                case 2 -> object.name = string(buffer);
                case 5, 7 -> {
                    int[] models = attribute == 5 ? shorts(buffer) : ints(buffer);
                    if (models.length > 0 && object.anIntArray763 == null) object.anIntArray763 = models;
                }
                case 14 -> object.anInt801 = buffer.getByte();
                case 15 -> object.anInt775 = buffer.getByte();
                case 22 -> object.aBoolean804 = true;
                case 24 -> object.animationId = shortOrNone(buffer);
                case 29 -> object.aByte784 = buffer.getSignedByte();
                case 39 -> object.aByte787 = buffer.getSignedByte();
                case 40 -> {
                    int[][] colours = pairs(buffer);
                    object.modifiedModelColors = colours[0];
                    object.originalModelColors = colours[1];
                }
                case 41 -> {
                    pairs(buffer);
                    retextured[0] = true;
                }
                case 62 -> object.aBoolean798 = true;
                case 64 -> object.aBoolean807 = false;
                case 65 -> object.anInt780 = buffer.getShort();
                case 66 -> object.anInt760 = buffer.getShort();
                case 67 -> object.anInt796 = buffer.getShort();
                case 70 -> object.anInt761 = buffer.getSignedShort();
                case 71 -> object.anInt785 = buffer.getSignedShort();
                case 72 -> object.anInt766 = buffer.getSignedShort();
                case 77 -> shapes(buffer, false);
                case 92 -> shapes(buffer, true);
                case 97 -> wideShapes(buffer, false);
                case 98 -> wideShapes(buffer, true);
                case 78 -> buffer.position += 3 + soundBytes;
                case 79 -> {
                    buffer.position += 5 + soundBytes;
                    shorts(buffer);
                }
                case 17, 18, 21, 23, 27, 73, 74, 89, 90 -> { }
                case 3, 30, 31, 32, 33, 34, 35, 36, 37, 38 -> string(buffer);
                case 19, 28, 69, 75, 81, 95, 96 -> buffer.position++;
                case 42 -> skip(buffer, buffer.getByte());
                case 60, 61, 68, 82 -> buffer.position += 2;
                case 93 -> buffer.position += 6;
                case 100 -> option(buffer, 2);
                case 101 -> option(buffer, 13);
                case 102 -> option(buffer, 15);
                case 249 -> parameters(buffer);
                default -> throw unknown(attribute);
            }
        });
        return retextured[0] ? null : object;
    }

    /** A part of a player's body, or null if the client cannot draw it. */
    static IdentityKit bodyPart(byte[] data) {
        IdentityKit kit = new IdentityKit();
        boolean[] unusable = {false};
        read(data, (attribute, buffer) -> {
            switch (attribute) {
                case 1 -> kit.part = buffer.getByte();
                case 2 -> kit.bodyModelIds = shorts(buffer);
                case 3 -> kit.notSelectable = true;
                case 5 -> kit.bodyModelIds = ints(buffer);
                case 40 -> {
                    int[][] colours = pairs(buffer);
                    unusable[0] |= colours[0].length > SMALL_RECOLOURS;
                    copy(colours, kit.srcColors, kit.destColours);
                }
                case 41 -> {
                    pairs(buffer);
                    unusable[0] = true;
                }
                case 60, 61, 62, 63, 64 -> kit.headModelIds[attribute - 60] = buffer.getShort();
                case 70, 71, 72, 73, 74 -> kit.headModelIds[attribute - 70] = buffer.getInt();
                default -> throw unknown(attribute);
            }
        });
        return unusable[0] ? null : kit;
    }

    /** A spot animation, or null if the client cannot draw it. */
    static SpotAnimation spotAnimation(byte[] data) {
        SpotAnimation spot = new SpotAnimation();
        boolean[] unusable = {false};
        read(data, (attribute, buffer) -> {
            switch (attribute) {
                case 1 -> spot.modelId = buffer.getShort();
                case 2 -> spot.animId = shortOrNone(buffer);
                case 3 -> spot.modelId = buffer.getInt();
                case 4 -> spot.anInt561 = buffer.getShort();
                case 5 -> spot.anInt562 = buffer.getShort();
                case 6 -> spot.anInt563 = buffer.getShort();
                case 7 -> spot.anInt564 = buffer.getByte();
                case 8 -> spot.anInt565 = buffer.getByte();
                case 9 -> string(buffer);
                case 10 -> { }
                case 40 -> {
                    int[][] colours = pairs(buffer);
                    unusable[0] |= colours[0].length > SMALL_RECOLOURS;
                    copy(colours, spot.srcColors, spot.destColors);
                }
                case 41 -> {
                    pairs(buffer);
                    unusable[0] = true;
                }
                default -> throw unknown(attribute);
            }
        });
        return unusable[0] ? null : spot;
    }

    /** The frames and timing of an animation. */
    static final class Sequence {
        /** The group of each frame in the high 16 bits and its file in the low ones. Empty for a skeletal animation. */
        int[] frames = {};
        /** How long each frame is shown, in client ticks. */
        int[] durations = {};
        /** The frames of a second animation that chat heads play at the same time, or null. */
        int[] chatFrames;
        /** What the client's own animation has that is not about frames. Its frames are not set. */
        final Animation settings = new Animation();
    }

    static Sequence sequence(byte[] data) {
        Sequence sequence = new Sequence();
        Animation settings = sequence.settings;
        read(data, (attribute, buffer) -> {
            switch (attribute) {
                case 1 -> {
                    int count = buffer.getShort();
                    sequence.durations = new int[count];
                    for (int i = 0; i < count; i++) sequence.durations[i] = buffer.getShort();
                    sequence.frames = splitIds(buffer, count);
                }
                case 2 -> settings.anInt298 = buffer.getShort();
                case 3 -> {
                    int count = buffer.getByte();
                    settings.anIntArray299 = new int[count + 1];
                    for (int i = 0; i < count; i++) settings.anIntArray299[i] = buffer.getByte();
                    settings.anIntArray299[count] = 0x98967f;
                }
                case 4 -> settings.aBoolean300 = true;
                case 5 -> settings.anInt301 = buffer.getByte();
                case 6 -> settings.anInt302 = buffer.getShort();
                case 7 -> settings.anInt303 = buffer.getShort();
                case 8 -> settings.anInt304 = buffer.getByte();
                case 9 -> settings.anInt305 = buffer.getByte();
                case 10 -> settings.anInt306 = buffer.getByte();
                case 11 -> settings.type = buffer.getByte();
                case 12 -> sequence.chatFrames = splitIds(buffer, buffer.getByte());
                case 13, 15 -> buffer.position += 4;
                case 14 -> skip(buffer, 8 * buffer.getShort());
                case 16 -> buffer.position++;
                case 17 -> skip(buffer, buffer.getByte());
                default -> throw unknown(attribute);
            }
        });
        if (settings.anInt305 == -1) settings.anInt305 = settings.anIntArray299 != null ? 2 : 0;
        if (settings.anInt306 == -1) settings.anInt306 = settings.anIntArray299 != null ? 2 : 0;
        return sequence;
    }

    /** Numbers whose low halves are stored first and their high halves after them. */
    private static int[] splitIds(JagBuffer buffer, int count) {
        int[] ids = new int[count];
        for (int i = 0; i < count; i++) ids[i] = buffer.getShort();
        for (int i = 0; i < count; i++) ids[i] |= buffer.getShort() << 16;
        return ids;
    }

    private static int[] shorts(JagBuffer buffer) {
        int[] values = new int[buffer.getByte()];
        for (int i = 0; i < values.length; i++) values[i] = buffer.getShort();
        return values;
    }

    private static int[] ints(JagBuffer buffer) {
        int[] values = new int[buffer.getByte()];
        for (int i = 0; i < values.length; i++) values[i] = buffer.getInt();
        return values;
    }

    private static int shortOrNone(JagBuffer buffer) {
        int value = buffer.getShort();
        return value == 65535 ? -1 : value;
    }

    /** What to find in the first array and what to put in its place in the second. */
    private static int[][] pairs(JagBuffer buffer) {
        int count = buffer.getByte();
        int[][] pairs = new int[2][count];
        for (int i = 0; i < count; i++) {
            pairs[0][i] = buffer.getShort();
            pairs[1][i] = buffer.getShort();
        }
        return pairs;
    }

    private static void copy(int[][] colours, int[] from, int[] to) {
        int count = Math.min(colours[0].length, from.length);
        System.arraycopy(colours[0], 0, from, 0, count);
        System.arraycopy(colours[1], 0, to, 0, count);
    }

    /** The other shapes something can take, which the client reads from its own definitions. */
    private static void shapes(JagBuffer buffer, boolean withDefault) {
        buffer.position += withDefault ? 6 : 4;
        skip(buffer, 2 * (buffer.getByte() + 1));
    }

    /** Like {@link #shapes}, with 24 bits for each number. */
    private static void wideShapes(JagBuffer buffer, boolean withDefault) {
        buffer.position += withDefault ? 7 : 4;
        skip(buffer, 3 * (buffer.getByte() + 1));
    }

    /** An option that is shown under a condition or in a menu of its own: some numbers and its text. */
    private static void option(JagBuffer buffer, int numbers) {
        buffer.position += numbers;
        string(buffer);
    }

    private static void headIcons(JagBuffer buffer) {
        int present = buffer.getByte();
        for (int icons = present; icons != 0; icons >>= 1) {
            if ((icons & 1) == 0) continue;
            buffer.position += (buffer.buffer[buffer.position] & 0x80) != 0 ? 4 : 2;
            buffer.getSmart();
        }
    }

    private static void parameters(JagBuffer buffer) {
        for (int count = buffer.getByte(); count > 0; count--) {
            boolean text = buffer.getByte() == 1;
            buffer.position += 3;
            if (text) string(buffer);
            else buffer.position += 4;
        }
    }

    /** Skips a length that was read from the buffer itself, which {@code position +=} would do from before the read. */
    private static void skip(JagBuffer buffer, int length) {
        buffer.position += length;
    }

    private static String string(JagBuffer buffer) {
        int start = buffer.position;
        while (buffer.buffer[buffer.position++] != 0) ;
        return new String(buffer.buffer, start, buffer.position - start - 1, StandardCharsets.ISO_8859_1);
    }

    private static IllegalArgumentException unknown(int attribute) {
        return new IllegalArgumentException("unknown attribute " + attribute);
    }
}
