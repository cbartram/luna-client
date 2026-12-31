import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import luna.ClientConfigurationFixture;
import luna.ClientResources;

/**
 * Checks that models, definitions and animations of a newer cache come out as the client's own. With
 * {@code LUNA_MODERN_SPRITE_CACHE} set to the folder of a real newer cache it also draws on every look in it.
 */
public final class ModernModelsTest {

    /** What the sorting of faces in {@link Model} has room for. */
    private static final int MOST_VERTICES = 4096, MOST_FACES = 4096;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            convertsWeightedModels();
            convertsSeparateTextures();
            keepsClassicModels();
            refusesWhatTheClientCannotDraw();
            splitsGroups();
            readsDefinitions();
            tableIsSound();
            realCache();
        }
        System.out.println("ModernModelsTest passed");
    }

    /** Four vertices and three faces, written in any of the layouts. */
    private static final class Shape {
        int[][] vertices = {{0, 0, 0}, {40, -10, 5}, {40, 30, -20}, {-60, 30, 7}};
        int[] vertexLabels = {3, 0, 255, 9};
        int[] colours = {960, 5000, 65000};
        int[] kinds = {0, 1, 0};
        int[] priorities = {2, 11, 0};
        int[] transparency = {0, 128, 255};
        int[] faceLabels = {1, 2, 3};
        /** The texture of each face plus one, 0 for none, and the texture triangle of each textured face plus one. */
        int[] textures = {0, 0, 0}, textureFaces = {};
        int[][] triangles = {};
        int[] triangleKinds = {};

        byte[] write(String layout) {
            boolean separate = layout.equals("FD") || layout.equals("FF"), weights = layout.equals("FE") || layout.equals("FD");
            ByteArrayOutputStream x = new ByteArrayOutputStream(), y = new ByteArrayOutputStream(),
                    z = new ByteArrayOutputStream(), labels = bytes(vertexLabels), indices = new ByteArrayOutputStream();
            // one weight for each vertex behind its label
            if (weights) for (int i = 0; i < vertices.length; i++) labels.writeBytes(new byte[] {1, 7, (byte) 255});
            int[] last = new int[3];
            for (int[] vertex : vertices) {
                smart(x, vertex[0] - last[0]);
                smart(y, vertex[1] - last[1]);
                smart(z, vertex[2] - last[2]);
                last = vertex;
            }
            // the faces 0 1 2, 0 2 3 and, with the first two corners swapped, 2 0 1
            for (int difference : new int[] {0, 1, 1, 1, -2}) smart(indices, difference);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (separate) out.writeBytes(bytes(triangleKinds).toByteArray());
            out.writeBytes(new byte[] {7, 7, 7, 7});
            if (separate) out.writeBytes(bytes(kinds).toByteArray());
            out.writeBytes(new byte[] {1, 2, 4});
            out.writeBytes(bytes(priorities).toByteArray());
            out.writeBytes(bytes(faceLabels).toByteArray());
            if (!separate) out.writeBytes(bytes(kinds).toByteArray());
            out.writeBytes(labels.toByteArray());
            out.writeBytes(bytes(transparency).toByteArray());
            out.writeBytes(indices.toByteArray());
            if (separate) {
                for (int texture : textures) writeShort(out, texture);
                out.writeBytes(bytes(textureFaces).toByteArray());
            }
            for (int colour : colours) writeShort(out, colour);
            if (!separate) for (int[] triangle : triangles) for (int vertex : triangle) writeShort(out, vertex);
            out.writeBytes(x.toByteArray());
            out.writeBytes(y.toByteArray());
            out.writeBytes(z.toByteArray());
            if (separate) for (int[] triangle : triangles) for (int vertex : triangle) writeShort(out, vertex);
            writeShort(out, vertices.length);
            writeShort(out, colours.length);
            out.write(separate ? triangleKinds.length : triangles.length);
            out.writeBytes(new byte[] {1, (byte) 255, 1, 1});
            if (separate) out.write(1);
            out.write(1);
            if (weights) out.write(1);
            writeShort(out, x.size());
            writeShort(out, y.size());
            writeShort(out, z.size());
            writeShort(out, indices.size());
            if (separate) writeShort(out, textureFaces.length);
            if (weights) writeShort(out, labels.size());
            if (!layout.isEmpty()) out.writeBytes(new byte[] {(byte) 0xff, (byte) Integer.parseInt(layout, 16)});
            return out.toByteArray();
        }
    }

    private static Model load(byte[] converted) {
        Model.init(1, new ModelProvider());
        Model.unpackModelHeader(converted, 0, (byte) 7);
        return Model.forId(0);
    }

    private static void checkShape(String layout, Shape shape, Model model) {
        check(model.verticesCount == 4 && model.faceCount == 3, layout + " has all vertices and faces");
        for (int i = 0; i < 4; i++) {
            check(model.verticesX[i] == shape.vertices[i][0] && model.verticesY[i] == shape.vertices[i][1]
                    && model.verticesZ[i] == shape.vertices[i][2], layout + " vertex " + i + " is in its place");
        }
        checkEquals(new int[] {0, 0, 2}, model.faceIndicesX, layout + " first corners");
        checkEquals(new int[] {1, 2, 0}, model.faceIndicesY, layout + " second corners");
        checkEquals(new int[] {2, 3, 1}, model.faceIndicesZ, layout + " third corners");
        checkEquals(shape.vertexLabels, model.vertexBoneIds, layout + " vertex labels");
        checkEquals(shape.faceLabels, model.faceBoneIds, layout + " face labels");
        checkEquals(shape.priorities, model.facePriorities, layout + " priorities");
    }

    private static void convertsWeightedModels() {
        Shape shape = new Shape();
        shape.kinds = new int[] {0, 1, 2};
        shape.colours = new int[] {960, 5000, 49};
        shape.triangles = new int[][] {{1, 2, 3}};
        Model model = load(ModernModelConverter.convert(shape.write("FE")));
        checkShape("FF FE", shape, model);
        checkEquals(shape.colours, model.colors, "FF FE colours");
        checkEquals(shape.kinds, model.faceRenderTypes, "FF FE kinds of face");
        checkEquals(shape.transparency, model.faceTransparency, "FF FE transparency");
        check(model.textureVertexCount == 1 && model.textureVertexIndicesA[0] == 1 && model.textureVertexIndicesB[0] == 2
                && model.textureVertexIndicesC[0] == 3, "FF FE texture triangle");
    }

    private static void convertsSeparateTextures() {
        for (String layout : new String[] {"FD", "FF"}) {
            Shape shape = new Shape();
            shape.kinds = new int[] {0, 1, 0};
            shape.textures = new int[] {12, 0, 50};
            // the first textured face has no triangle, the second one the second triangle, which is the first plain one
            shape.textureFaces = new int[] {0, 2};
            shape.triangleKinds = new int[] {1, 0};
            shape.triangles = new int[][] {{3, 2, 1}};
            Model model = load(ModernModelConverter.convert(shape.write(layout)));
            checkShape("FF " + layout, shape, model);
            checkEquals(new int[] {11, 5000, 49}, model.colors, layout + " textures take the place of colours");
            checkEquals(new int[] {2, 1, 1 << 2 | 2}, model.faceRenderTypes, layout + " textured faces name their triangle");
            checkEquals(shape.transparency, model.faceTransparency, layout + " transparency");
            check(model.textureVertexCount == 2, layout + " has a triangle for each textured face");
            checkEquals(new int[] {0, 3}, model.textureVertexIndicesA, layout + " triangle, first corners");
            checkEquals(new int[] {1, 2}, model.textureVertexIndicesB, layout + " triangle, second corners");
            checkEquals(new int[] {2, 1}, model.textureVertexIndicesC, layout + " triangle, third corners");

            shape = new Shape();
            shape.kinds = new int[] {2, 3, 0};
            model = load(ModernModelConverter.convert(shape.write(layout)));
            checkEquals(new int[] {0, 1, 0}, model.faceRenderTypes, layout + " hidden and black faces are no textures");
            checkEquals(new int[] {255, 128, 255}, model.faceTransparency, layout + " hidden faces are transparent");
            checkEquals(new int[] {960, 0, 65000}, model.colors, layout + " black faces are black");
        }
    }

    private static void keepsClassicModels() {
        Shape shape = new Shape();
        byte[] classic = shape.write("");
        check(ModernModelConverter.convert(classic) == classic, "a model in the 377 layout is not touched");
        checkShape("377", shape, load(classic));
    }

    private static void refusesWhatTheClientCannotDraw() {
        Shape texture = new Shape();
        texture.textures = new int[] {51, 0, 0};
        texture.textureFaces = new int[] {0};
        checkRefused(texture.write("FD"), "texture 50");
        Shape classicTexture = new Shape();
        classicTexture.kinds = new int[] {2, 0, 0};
        classicTexture.colours = new int[] {50, 0, 0};
        checkRefused(classicTexture.write("FE"), "texture 50 in the place of a colour");
        Shape priority = new Shape();
        priority.priorities = new int[] {0, 12, 0};
        checkRefused(priority.write("FE"), "priority 12");
        byte[] whole = new Shape().write("FD");
        checkRefused(Arrays.copyOfRange(whole, whole.length - 30, whole.length), "a model that is cut short");
    }

    private static void checkRefused(byte[] model, String what) {
        try {
            ModernModelConverter.convert(model);
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(what + " is refused");
    }

    private static void splitsGroups() throws IOException {
        ByteArrayOutputStream group = new ByteArrayOutputStream();
        // the first chunk has 2 and 1 bytes of the files, the second 1 and 3
        group.writeBytes(new byte[] {1, 2, 11, 3, 12, 13, 14});
        for (int difference : new int[] {2, -1, 1, 2}) writeInt(group, difference);
        group.write(2);
        Map<Integer, byte[]> files = OsrsCache.split(group.toByteArray(), new int[] {4, 9}, id -> true);
        check(Arrays.equals(files.get(4), new byte[] {1, 2, 3}), "the chunks of the first file are joined");
        check(Arrays.equals(files.get(9), new byte[] {11, 12, 13, 14}), "the chunks of the second file are joined");
        files = OsrsCache.split(group.toByteArray(), new int[] {4, 9}, id -> id == 9);
        check(files.size() == 1 && files.get(9).length == 4, "only the wanted files are copied");
        check(OsrsCache.split(new byte[] {5, 6}, new int[] {3}, id -> true).get(3).length == 2, "a single file is the group");
        try {
            OsrsCache.split(new byte[] {1, 2, 3}, new int[] {0, 1}, id -> true);
            throw new AssertionError("a group without room for its sizes is refused");
        } catch (IOException expected) {
            // as it should be
        }
    }

    private static void readsDefinitions() {
        ByteArrayOutputStream item = new ByteArrayOutputStream();
        attribute(item, 1, 0x1234);
        item.write(2);
        item.writeBytes("Raw shark\0".getBytes(StandardCharsets.ISO_8859_1));
        attribute(item, 7, 0xfffe);
        item.write(23);
        writeShort(item, 700);
        item.write(-8);
        item.writeBytes(new byte[] {40, 1, 0, 5, 0, 6});
        item.writeBytes(new byte[] {(byte) 249, 2, 0, 0, 0, 1, 0, 0, 0, 9, 1, 0, 0, 2, 'a', 0});
        item.write(0);
        ItemDefinition read = ModernDefinitions.item(item.toByteArray());
        check(read.modelId == 0x1234 && read.name.equals("Raw shark") && read.modelOffsetX == -2 && read.anInt353 == 700
                && read.aByte378 == -8 && read.srcColors[0] == 5 && read.destColors[0] == 6, "an item is read");

        // the same in the attributes for 32 bit numbers, with flags and a list that are skipped
        item.reset();
        item.writeBytes(new byte[] {(byte) 160, 15, (byte) 251, 44, 0, 1, 2, 3, 45, 0, 1, 0, 0, -8, 48, 0, 1, 0, 1, 4});
        item.writeBytes(new byte[] {46, 0, 1, 0, 2, 49, 0, 1, 0, 3, 47, 0, 1, 0, 4, 50, 0, 1, 0, 5});
        item.writeBytes(new byte[] {51, 0, 1, 0, 6, 52, 0, 1, 0, 7, 53, 0, 1, 0, 8, 54, 0, 1, 0, 9});
        item.writeBytes(new byte[] {(byte) 161, 0, 2, 59, 14, 59, 15, 0});
        read = ModernDefinitions.item(item.toByteArray());
        checkEquals(new int[] {0x10203, 0x10000, -8, 0x10001, 4}, new int[] {read.modelId, read.anInt353, read.aByte378,
                read.anInt326, read.aByte330}, "the models of an item with 32 bit numbers");
        checkEquals(new int[] {0x10002, 0x10003, 0x10004, 0x10005, 0x10006, 0x10007, 0x10008, 0x10009}, new int[] {
                read.anInt331, read.anInt355, read.anInt370, read.anInt367, read.anInt334, read.anInt361, read.anInt375,
                read.anInt362}, "the other worn models of an item with 32 bit numbers");
        NpcDefinition npc = ModernDefinitions.npc(new byte[] {61, 2, 0, 1, 0, 0, 0, 0, 0, 7, 62, 1, 0, 1, 0, 1,
                (byte) 251, 0, 1, 'a', 0, (byte) 252, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 'b', 0, 0});
        checkEquals(new int[] {0x10000, 7}, npc.anIntArray626, "the models of an NPC with 32 bit numbers");
        checkEquals(new int[] {0x10001}, npc.anIntArray625, "the head of an NPC with 32 bit numbers");
        ObjectDefinition wide = ModernDefinitions.object(new byte[] {6, 1, 0, 1, 0, 0, 10, 95, 1, 96, 1,
                98, 0, 1, 0, 2, 0, 0, 3, 1, 0, 0, 4, 0, 0, 5, 100, 0, 1, 'a', 0, 0});
        check(wide.anIntArray763[0] == 0x10000 && wide.anIntArray789[0] == 10, "an object with 32 bit numbers is read");
        checkEquals(new int[] {0x10000}, ModernDefinitions.object(new byte[] {7, 1, 0, 1, 0, 0, 0}).anIntArray763,
                "the models of an object without shapes");
        IdentityKit kit = ModernDefinitions.bodyPart(new byte[] {1, 4, 5, 1, 0, 1, 0, 0, 71, 0, 1, 0, 1, 0});
        check(kit.part == 4 && kit.bodyModelIds[0] == 0x10000 && kit.headModelIds[1] == 0x10001, "a body part is read");
        SpotAnimation spot = ModernDefinitions.spotAnimation(new byte[] {3, 0, 1, 0, 0, 2, 0, 9, 10, 0});
        check(spot.modelId == 0x10000 && spot.animId == 9, "a spot animation is read");

        // an ambient sound with and without the byte that newer caches add
        for (int extra = 0; extra < 2; extra++) {
            ByteArrayOutputStream object = new ByteArrayOutputStream();
            object.writeBytes(new byte[] {79, 0, 1, 0, 2, 3});
            if (extra == 1) object.write(4);
            object.writeBytes(new byte[] {2, 0, 7, 0, 8});
            object.writeBytes(new byte[] {1, 1, 0, 77, 10, 14, 2, 24, -1, -1, 0});
            ObjectDefinition definition = ModernDefinitions.object(object.toByteArray());
            check(definition.anIntArray763[0] == 77 && definition.anIntArray789[0] == 10 && definition.anInt801 == 2
                    && definition.animationId == -1, "an object is read with " + extra + " extra sound bytes");
        }
        check(ModernDefinitions.npc(new byte[] {1, 1, 0, 9, 41, 1, 0, 1, 0, 2, 0}) == null, "new textures are not drawn");
        try {
            ModernDefinitions.npc(new byte[] {(byte) 250, 0});
            throw new AssertionError("an unknown attribute is refused");
        } catch (IllegalArgumentException expected) {
            // as it should be
        }

        ByteArrayOutputStream sequence = new ByteArrayOutputStream();
        sequence.writeBytes(new byte[] {14, 0, 1, 1, 2, 3, 4, 5, 6, 7, 8, 1, 0, 2, 0, 4, 0, 5, 0, 1, 0, 2, 0, 3, 0, 4, 5, 9, 0});
        ModernDefinitions.Sequence frames = ModernDefinitions.sequence(sequence.toByteArray());
        checkEquals(new int[] {4, 5}, frames.durations, "the durations of an animation");
        checkEquals(new int[] {3 << 16 | 1, 4 << 16 | 2}, frames.frames, "the frames of an animation");
        check(frames.settings.anInt301 == 9, "the priority of an animation");
    }

    private static void attribute(ByteArrayOutputStream out, int attribute, int value) {
        out.write(attribute);
        writeShort(out, value);
    }

    /** The table is made by hand in part, so a line that is there twice would hide a mistake. */
    private static void tableIsSound() throws IOException {
        Set<String> seen = new HashSet<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(ClientResources.openBundled("data/newer-models.txt"), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.startsWith("#")) continue;
                check(line.matches("(npc|item|object) \\d+ \\d+|(animation|model) \\d+ \\d+ \\d+"), "the table has a line it should not: " + line);
                check(seen.add(line.substring(0, line.lastIndexOf(' '))), "the table says something else twice: " + line);
            }
        }
        check(seen.size() > 2000, "the table is bundled");
    }

    /** The two leaves of a double door have the same newer model, one of them mirrored, both closed and open. */
    private static void doubleDoors() {
        int[][] leaves = {{1506, 1508}, {1507, 1511}, {1516, 1519}, {1517, 1520}, {1542, 1544}, {1543, 1545},
                {1557, 1558}, {1560, 1561}};
        for (int[] pair : leaves) {
            ObjectDefinition left = ObjectDefinition.forId(pair[0]);
            int[] models = left.anIntArray763;
            boolean mirrored = left.aBoolean798;
            ObjectDefinition right = ObjectDefinition.forId(pair[1]);
            check(Arrays.equals(models, right.anIntArray763) && mirrored != right.aBoolean798,
                    "the leaves " + Arrays.toString(pair) + " do not match: " + Arrays.toString(models) + " " + mirrored
                            + ", " + Arrays.toString(right.anIntArray763) + " " + right.aBoolean798);
        }
    }

    private static void realCache() throws Exception {
        String configured = System.getenv("LUNA_MODERN_SPRITE_CACHE");
        if (configured == null || configured.isBlank() || !FarSceneCache.exists()) {
            System.out.println("ModernModelsTest: set LUNA_MODERN_SPRITE_CACHE to also check a real newer cache");
            return;
        }
        try (FarSceneCache cache = FarSceneCache.open()) {
            Archive config = new Archive(cache.stores[0].get(2));
            ItemDefinition.unpack(config);
            NpcDefinition.unpack(config);
            IdentityKit.unpack(config);
            AnimationFrame.initFrames(cache.fetcher.method343(553));
            for (int file = 0; file < cache.fetcher.method340(1); file++) {
                byte[] frames = cache.stores[2].get(file);
                if (frames != null) AnimationFrame.unpackFrames(WorldMap.unzip(frames), true);
            }
            SpotAnimation.unpack(config);
            for (int model = 0; model < Model.modelHeaders.length; model++) {
                byte[] file = cache.stores[1].get(model);
                byte[] data = file == null ? null : WorldMap.unzip(file);
                if (data != null && data.length >= 18) Model.unpackModelHeader(data, model, (byte) 7);
            }
            // some flat decorations of the 377 cache have no room either, if they are seen exactly from the side
            Set<Integer> tooLarge = new HashSet<>();
            for (int id = 0; id < ObjectDefinition.count; id++)
                if (objectProblem(ObjectDefinition.forId(id)) != null) tooLarge.add(id);
            int classicModels = Model.modelHeaders.length, classicAnimations = Animation.animations.length;
            ItemDefinition shark = ItemDefinition.forId(383);
            int classicShark = shark.modelId;
            IdentityKit[] classicKits = IdentityKit.identityKits;

            damagedCache(Path.of(configured));
            ModernModels looks = ModernModels.open(Path.of(configured));
            ModernModels.use(looks);
            forgetItems();
            ObjectDefinition.forgetDefinitions();
            check(ItemDefinition.forId(383).modelId >= classicModels, "a raw shark has a newer icon");
            doubleDoors();
            check(ItemDefinition.forId(1201).anInt353 >= classicModels, "a rune kiteshield is worn with its newer model");
            check(ObjectDefinition.forId(1).anIntArray763[0] >= classicModels, "a crate has its newer model");
            for (int npc : new int[] {41, 81, 55, 83, 50}) {
                NpcDefinition definition = NpcDefinition.forId(npc);
                check(definition.anIntArray626[0] >= classicModels && definition.anInt621 >= classicAnimations
                        && definition.anInt645 >= classicAnimations, definition.name + " is newer and moves like it");
            }
            check(NpcDefinition.forId(547).anIntArray626.length == 9, "Baraek does not wear the hat of the Christmas event");
            check(ObjectDefinition.forId(652).anIntArray763.length == 1 && ObjectDefinition.forId(652).anIntArray763[0]
                    >= classicModels, "an object with more shapes in the newer cache keeps its own ones");
            // the attack, defence and death that the server sends for these
            int[][] fights = {{41, 55, 56, 57}, {81, 59, 60, 62}, {55, 80, 89, 92}, {83, 64, 65, 67}, {50, 80, 89, 92}};
            for (int[] fight : fights)
                for (int i = 1; i < fight.length; i++)
                    check(ModernModels.npcAnimation(NpcDefinition.forId(fight[0]), fight[i]) >= classicAnimations,
                            "NPC " + fight[0] + " has a newer animation " + fight[i]);

            int items = 0, npcs = 0, objects = 0;
            for (int id = 0; id < ItemDefinition.count; id++) {
                ItemDefinition item = ItemDefinition.forId(id);
                if (item.modelId < classicModels) continue;
                items++;
                checkRoom("item " + id, item.getUncachedModel(1));
                for (int gender = 0; gender < 2; gender++) {
                    checkRoom("worn item " + id, item.method213(gender));
                    checkRoom("item on a chat head " + id, item.getGenderModel(gender));
                }
            }
            for (int id = 0; id < NpcDefinition.length; id++) {
                NpcDefinition npc = NpcDefinition.forId(id);
                if (npc.anIntArray626 == null || npc.anIntArray626[0] < classicModels) continue;
                npcs++;
                check(npc.anInt621 >= classicAnimations, "NPC " + id + " stands with a newer animation");
                for (int animation : new int[] {npc.anInt621, npc.anInt645}) {
                    if (animation == -1) continue;
                    for (int frame : Animation.animations[animation].anIntArray295)
                        checkRoom("NPC " + id, npc.method362(frame, -1, 0, null));
                }
            }
            for (int id = 0; id < ObjectDefinition.count; id++) {
                ObjectDefinition object = ObjectDefinition.forId(id);
                if (object.anIntArray763 == null || object.anIntArray763[0] < classicModels) continue;
                objects++;
                String problem = objectProblem(object);
                check(problem == null || tooLarge.contains(id), "object " + id + " " + problem);
            }
            check(items > 6000 && npcs > 1800 && objects > 10000, "most things have a newer look, but only " + items
                    + " items, " + npcs + " NPCs and " + objects + " objects do");
            for (SpotAnimation spot : SpotAnimation.spotAnimations) checkRoom("spot animation " + spot.id, spot.getModel());
            for (int id = 0; id < NpcDefinition.length; id++) {
                NpcDefinition npc = NpcDefinition.forId(id);
                if (npc.anIntArray622 == null) continue;
                boolean newer = npc.anInt621 >= classicAnimations;
                for (int shape : npc.anIntArray622) {
                    NpcDefinition look = shape == -1 ? null : NpcDefinition.forId(shape);
                    if (look == null || look.anIntArray626 == null || npc.anInt621 == -1) continue;
                    check(look.anIntArray626[0] >= classicModels == newer, "NPC " + id + " moves like its shape " + shape);
                }
            }
            check(ModernModels.playerAnimation(null, 819) >= classicAnimations, "a player walks with a newer animation");
            for (int imported = 3997; imported < classicAnimations; imported++) {
                check(ModernModels.playerAnimation(null, imported) == imported, "a player plays the imported animation " + imported);
                check(ModernModels.objectAnimation(0, imported) == imported, "an object plays the imported animation " + imported);
            }
            JagInterface head = new JagInterface();
            head.anInt283 = 3;
            head.anInt235 = 5000;
            check(ModernModels.interfaceAnimation(head, false, 591) >= classicAnimations && head.anInt235 == 0,
                    "a chat head talks with a newer animation and starts again after a frame it does not have");
            check(ModernModels.playerAnimation(null, 451) >= classicAnimations, "a 377 slash plays on the newer player rig");

            ModernModels.use(null);
            forgetItems();
            ObjectDefinition.forgetDefinitions();
            check(ItemDefinition.forId(383).modelId == classicShark && ObjectDefinition.forId(1).anIntArray763[0] < classicModels
                    && NpcDefinition.forId(81).anInt621 < classicAnimations && IdentityKit.identityKits == classicKits
                    && ModernModels.playerAnimation(null, 819) == 819, "switched off everything is as in the 377 cache");
            System.out.println("ModernModelsTest: " + items + " items, " + npcs + " NPCs and " + objects
                    + " objects with newer looks");
        } finally {
            ModernModels.use(null);
        }
    }

    /** The client then says so and stays with its own models, so opening has to fail and not some later use. */
    private static void damagedCache(Path real) throws IOException {
        Path folder = Files.createTempDirectory("luna-damaged-cache");
        try {
            for (int index : new int[] {0, 1, 2, 7, 255}) {
                String name = "main_file_cache.idx" + index;
                Files.copy(real.resolve(name), folder.resolve(name));
            }
            for (boolean data : new boolean[] {false, true}) {
                if (data) Files.write(folder.resolve("main_file_cache.dat2"), new byte[520 * 100]);
                try {
                    ModernModels.open(folder);
                } catch (IOException expected) {
                    continue;
                }
                throw new AssertionError("a cache " + (data ? "with damaged" : "without") + " data is refused");
            }
        } finally {
            try (var files = Files.list(folder)) {
                for (Path file : files.toList()) Files.delete(file);
            }
            Files.delete(folder);
        }
    }

    private static void forgetItems() {
        for (ItemDefinition item : ItemDefinition.cache) item.id = -1;
        for (NpcDefinition npc : NpcDefinition.npcDefinitions_655) npc.id = -1L;
    }

    private static String objectProblem(ObjectDefinition object) {
        if (object.anIntArray763 == null) return null;
        for (int type : object.anIntArray789 == null ? new int[] {10} : object.anIntArray789) {
            String problem = problem(object.method427(0, -1, 0, type));
            if (problem != null) return problem;
        }
        return null;
    }

    private static void checkRoom(String what, Model model) {
        String problem = problem(model);
        check(problem == null, what + " " + problem);
    }

    /** Why a model does not fit what sorts its faces, seen from any side, or null if it does. No model needs no room. */
    private static String problem(Model model) {
        if (model == null) return null;
        model.calculateRadius();
        if (model.verticesCount > MOST_VERTICES || model.faceCount > MOST_FACES)
            return "has " + model.verticesCount + " vertices and " + model.faceCount + " faces";
        if (model.totalDepthSortingRange >= Model.faceDepthBins.length)
            return "is " + model.totalDepthSortingRange + " deep";
        int[] atDepth = new int[Model.faceDepthBins.length];
        for (int turn = 0; turn < 2048 && model.faceCount > Model.faceDepthBins[0].length; turn += 256) {
            Arrays.fill(atDepth, 0);
            int sine = Model.sineTable[turn], cosine = Model.cosineTable[turn];
            for (int face = 0; face < model.faceCount; face++) {
                int depth = 0;
                for (int vertex : new int[] {model.faceIndicesX[face], model.faceIndicesY[face], model.faceIndicesZ[face]})
                    depth += model.verticesZ[vertex] * cosine - model.verticesX[vertex] * sine >> 16;
                if (++atDepth[depth / 3 + model.modelBoundingSphere] > Model.faceDepthBins[0].length)
                    return "has too many faces at one depth";
            }
        }
        if (model.facePriorities == null) return null;
        int[] atPriority = new int[Model.priorityBins.length];
        for (int face = 0; face < model.faceCount; face++)
            if (++atPriority[model.facePriorities[face]] > Model.priorityBins[0].length) return "has too many faces of a priority";
        return null;
    }

    private static ByteArrayOutputStream bytes(int[] values) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int value : values) out.write(value);
        return out;
    }

    private static void smart(ByteArrayOutputStream out, int value) {
        if (value >= -64 && value < 64) out.write(value + 64);
        else writeShort(out, value + 49152);
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write(value >> 8);
        out.write(value);
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        writeShort(out, value >> 16);
        writeShort(out, value);
    }

    private static void checkEquals(int[] expected, int[] actual, String what) {
        check(Arrays.equals(expected, actual), what + " are " + Arrays.toString(actual) + " instead of "
                + Arrays.toString(expected));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
