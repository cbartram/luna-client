import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;

import luna.ClientResources;

/**
 * Draws the client's items, NPCs, objects and players with the models and animations of a newer game cache in a folder the
 * player chooses. Names, options, sizes and everything else about them stay those of the 377 cache.
 * <p>
 * The client asks for a look at the end of each {@code forId}. Items, objects, spot animations and body parts kept their
 * number, so they are matched by number and name. NPCs were numbered anew, so {@code data/newer-models.txt} says which is
 * which, and which of their models to replace. It also lists items and objects that were renamed, and animations that got
 * another number. What has no match, or needs something the client cannot draw, keeps its 377 look.
 * <p>
 * Models get numbers after the last 377 one, and are read when a definition first names them. Only for the game thread.
 */
final class ModernModels {

    private static final int CONFIGS = 2, MODELS = 7;
    private static final int BODY_PARTS = 3, OBJECTS = 6, NPCS = 9, ITEMS = 10, SPOT_ANIMATIONS = 13;
    private static final String TABLE = "data/newer-models.txt";
    /** Objects take the bit above these for a mirrored model. */
    private static final int MODEL_LIMIT = 0xffff;
    /** Objects from here on were added to the cache with new map squares and have no number in a newer cache. */
    private static final int CLASSIC_OBJECTS = 14974;
    /** Spot animations from here on were added to the cache, and a newer cache has others under their numbers. */
    private static final int CLASSIC_SPOTS = 666;
    private static final int NONE = ModernAnimations.NONE;
    /** How a player stands with nothing in hand. Its newer version has the rig of all newer players. */
    private static final int PLAYER_STAND = 808;
    /** The kinds of model an interface shows that have a face to animate. */
    private static final int NPC_HEAD = 2, PLAYER_HEAD = 3;

    /** The newer looks that are drawn now, or null while everything is drawn as in the 377 cache. */
    private static ModernModels active;

    private final OsrsCache cache;
    private final ModernAnimations animations;
    private final Map<Integer, Integer> npcNumbers = new HashMap<>(), renamedItems = new HashMap<>(),
            renamedObjects = new HashMap<>();
    /** The newer model to show, or 0 for none, for a 377 NPC and a model that its newer definition names. */
    private final Map<Long, Integer> npcModels = new HashMap<>();
    /** The newer animation for a newer NPC's stand animation and a 377 animation. */
    private final Map<Long, Integer> npcAnimations = new HashMap<>();
    private final Map<Integer, Map<Integer, byte[]>> definitions = new HashMap<>();
    /** The client's number of each newer model that was read. */
    private final Map<Integer, Integer> models = new HashMap<>();
    private int nextModel = Model.modelHeaders.length;
    /** The looks by 377 number, null for those that keep their own. */
    private final Map<Integer, ItemDefinition> items = new HashMap<>();
    private final Map<Integer, ObjectDefinition> objects = new HashMap<>();
    private final Map<Integer, NpcLook> npcs = new HashMap<>();
    private IdentityKit[] classicKits, kits;
    private SpotAnimation[] classicSpots, spots;

    /**
     * @param definition what replaces the same fields of the 377 NPC.
     * @param stand the newer animation it stands with, which the table names its exceptions by.
     * @param rig the rig its models are made for.
     * @param head whether its chat head is newer too.
     */
    private record NpcLook(NpcDefinition definition, int stand, int rig, boolean head) { }

    private ModernModels(OsrsCache cache) throws IOException {
        this.cache = cache;
        animations = new ModernAnimations(cache);
        readTable();
        Set<Integer> usedNpcs = new HashSet<>(npcNumbers.values());
        // all read at once, so that a damaged cache is noticed before anything is drawn with it
        read(ITEMS, id -> id < ItemDefinition.count);
        read(OBJECTS, id -> id < CLASSIC_OBJECTS);
        read(NPCS, usedNpcs::contains);
        read(BODY_PARTS, id -> id < IdentityKit.count);
        read(SPOT_ANIMATIONS, id -> id < CLASSIC_SPOTS);
        if (animations.rig(PLAYER_STAND) == NONE) throw new IOException("the cache has no player animations");
    }

    /**
     * Opens the cache in a folder. The client's own definitions have to be unpacked before.
     *
     * @throws IOException if the folder is not a newer cache, or one that cannot be read.
     */
    static ModernModels open(Path directory) throws IOException {
        OsrsCache cache = OsrsCache.open(directory, 0, 1, CONFIGS, MODELS);
        try {
            return new ModernModels(cache);
        } catch (IOException | RuntimeException exception) {
            cache.close();
            throw exception instanceof IOException io ? io : new IOException("unreadable cache", exception);
        }
    }

    private void readTable() throws IOException {
        try (InputStream in = ClientResources.open(TABLE);
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] words = line.trim().split(" ");
                int first = Integer.parseInt(words[1]), second = Integer.parseInt(words[2]);
                switch (words[0]) {
                    case "npc" -> npcNumbers.put(first, second);
                    case "model" -> npcModels.put(key(first, second), Integer.parseInt(words[3]));
                    case "item" -> renamedItems.put(first, second);
                    case "object" -> renamedObjects.put(first, second);
                    case "animation" -> npcAnimations.put(key(first, second), Integer.parseInt(words[3]));
                    default -> throw new IOException("unknown line in " + TABLE + ": " + line);
                }
            }
        }
    }

    private static long key(int first, int second) {
        return (long) first << 32 | second;
    }

    static boolean active() {
        return active != null;
    }

    /**
     * Draws with these looks from now on, or as in the 377 cache for null. Definitions and models that the client has
     * already made keep the look they were made with, so it has to forget them.
     */
    static void use(ModernModels looks) {
        if (active == looks) return;
        if (active != null) {
            IdentityKit.identityKits = active.classicKits;
            SpotAnimation.spotAnimations = active.classicSpots;
        }
        active = looks;
        if (looks == null) return;
        if (looks.kits == null) {
            looks.classicKits = IdentityKit.identityKits;
            looks.classicSpots = SpotAnimation.spotAnimations;
            looks.kits = looks.bodyParts();
            looks.spots = looks.spotAnimations();
        }
        IdentityKit.identityKits = looks.kits;
        SpotAnimation.spotAnimations = looks.spots;
    }

    /** Says once why something keeps its 377 look although it has a newer one. */
    static void report(String kind, int id, Exception reason) {
        System.err.println("No newer look for " + kind + " " + id + ": "
                + (reason.getMessage() == null ? reason : reason.getMessage()));
    }

    /** Gives an item its newer look, if it has one. */
    static void apply(ItemDefinition item) {
        ItemDefinition look = active == null ? null : active.look(item);
        if (look == null) return;
        item.modelId = look.modelId;
        item.modelScale = look.modelScale;
        item.modelRotationX = look.modelRotationX;
        item.modelRotationY = look.modelRotationY;
        item.anInt339 = look.anInt339;
        item.modelOffsetX = look.modelOffsetX;
        item.modelOffsetY = look.modelOffsetY;
        item.srcColors = look.srcColors;
        item.destColors = look.destColors;
        item.anInt353 = look.anInt353;
        item.anInt331 = look.anInt331;
        item.anInt370 = look.anInt370;
        item.aByte378 = look.aByte378;
        item.anInt326 = look.anInt326;
        item.anInt355 = look.anInt355;
        item.anInt367 = look.anInt367;
        item.aByte330 = look.aByte330;
        item.anInt334 = look.anInt334;
        item.anInt361 = look.anInt361;
        item.anInt375 = look.anInt375;
        item.anInt362 = look.anInt362;
        item.anInt366 = look.anInt366;
        item.anInt357 = look.anInt357;
        item.anInt368 = look.anInt368;
        item.anInt354 = look.anInt354;
        item.anInt358 = look.anInt358;
    }

    private ItemDefinition look(ItemDefinition item) {
        if (items.containsKey(item.id)) return items.get(item.id);
        ItemDefinition look = null;
        try {
            Integer renamed = renamedItems.get(item.id);
            byte[] data = definition(ITEMS, renamed == null ? item.id : renamed);
            look = data == null ? null : ModernDefinitions.item(data);
            if (look != null && (renamed != null || sameName(item.name, look.name)) && sameUses(item, look)) {
                look.modelId = model(look.modelId);
                look.anInt353 = model(look.anInt353);
                look.anInt331 = model(look.anInt331);
                look.anInt370 = model(look.anInt370);
                look.anInt326 = model(look.anInt326);
                look.anInt355 = model(look.anInt355);
                look.anInt367 = model(look.anInt367);
                look.anInt334 = model(look.anInt334);
                look.anInt361 = model(look.anInt361);
                look.anInt375 = model(look.anInt375);
                look.anInt362 = model(look.anInt362);
            } else {
                look = null;
            }
        } catch (IOException | RuntimeException exception) {
            report("item", item.id, exception);
            look = null;
        }
        items.put(item.id, look);
        return look;
    }

    /** Colours are replaced on all models of an item alike, so a newer look has to have every one that is needed. */
    private static boolean sameUses(ItemDefinition item, ItemDefinition look) {
        return look.modelId > 0 && (item.anInt353 == NONE || look.anInt353 != NONE)
                && (item.anInt326 == NONE || look.anInt326 != NONE) && (item.anInt334 == NONE || look.anInt334 != NONE)
                && (item.anInt375 == NONE || look.anInt375 != NONE);
    }

    /** Gives an object its newer look, if it has one. */
    static void apply(ObjectDefinition object) {
        ObjectDefinition look = active == null ? null : active.look(object);
        if (look == null) return;
        object.anIntArray763 = look.anIntArray763;
        object.modifiedModelColors = look.modifiedModelColors;
        object.originalModelColors = look.originalModelColors;
        object.animationId = look.animationId;
        object.aBoolean804 = look.aBoolean804;
        object.aBoolean798 = look.aBoolean798;
        object.aBoolean807 = look.aBoolean807;
        object.anInt780 = look.anInt780;
        object.anInt760 = look.anInt760;
        object.anInt796 = look.anInt796;
        object.anInt761 = look.anInt761;
        object.anInt785 = look.anInt785;
        object.anInt766 = look.anInt766;
        object.aByte784 = look.aByte784;
        object.aByte787 = look.aByte787;
    }

    private ObjectDefinition look(ObjectDefinition object) {
        if (objects.containsKey(object.id)) return objects.get(object.id);
        ObjectDefinition look = null;
        try {
            Integer renamed = renamedObjects.get(object.id);
            byte[] data = object.anIntArray763 == null ? null : definition(OBJECTS, renamed == null ? object.id : renamed);
            look = data == null ? null : ModernDefinitions.object(data);
            if (look != null && (renamed != null || sameName(object.name, look.name)) && takeShapes(object, look)
                    && animate(object, look)) {
                look.anIntArray763 = models(look.anIntArray763);
            } else {
                look = null;
            }
        } catch (IOException | RuntimeException exception) {
            report("object", object.id, exception);
            look = null;
        }
        objects.put(object.id, look);
        return look;
    }

    /**
     * The model an object shows depends on the shape the map asks for, and its place on the map on its size. A newer object
     * can have more shapes, which are left out so that its models are in the order of the 377 shapes.
     *
     * @return false if the size is another one or a shape is missing.
     */
    private static boolean takeShapes(ObjectDefinition object, ObjectDefinition look) {
        if (look.anIntArray763 == null || object.anInt801 != look.anInt801 || object.anInt775 != look.anInt775) return false;
        int[] wanted = object.anIntArray789, shapes = look.anIntArray789;
        if (Arrays.equals(wanted, shapes)) return true;
        if (wanted == null || shapes == null) return false;
        int[] models = new int[wanted.length];
        for (int i = 0; i < wanted.length; i++) {
            int at = 0;
            while (at < shapes.length && shapes[at] != wanted[i]) at++;
            if (at == shapes.length) return false;
            models[i] = look.anIntArray763[at];
        }
        look.anIntArray763 = models;
        look.anIntArray789 = wanted;
        return true;
    }

    /** Whether the object can move as it did. One that stands still in the 377 cache does so with its newer look. */
    private boolean animate(ObjectDefinition object, ObjectDefinition look) {
        look.animationId = object.animationId == NONE ? NONE : animations.play(look.animationId, object.animationId);
        return object.animationId == NONE || look.animationId != NONE;
    }

    /** The animation to play for one that is meant for an object of the 377 cache. */
    static int objectAnimation(int object, int animation) {
        if (active == null || !active.animations.isClassic(animation)) return animation;
        int number = active.isNewer(ObjectDefinition.forId(object)) ? active.animations.play(animation, animation) : NONE;
        return number == NONE ? animation : number;
    }

    /** Whether an object is drawn with a newer model, or whichever of its other shapes it takes is. */
    private boolean isNewer(ObjectDefinition object) {
        if (object.anIntArray805 == null) return look(object) != null;
        for (int shape : object.anIntArray805)
            if (shape != NONE && look(ObjectDefinition.forId(shape)) == null) return false;
        return true;
    }

    /** Gives an NPC its newer look and the animations it stands and walks with, if it has one. */
    static void apply(NpcDefinition npc) {
        NpcLook look = active == null ? null : active.look(npc);
        if (look == null) return;
        NpcDefinition newer = look.definition;
        npc.anInt621 = newer.anInt621;
        npc.anInt645 = newer.anInt645;
        npc.anInt643 = newer.anInt643;
        npc.anInt641 = newer.anInt641;
        npc.anInt633 = newer.anInt633;
        if (npc.anIntArray622 != null) return;
        npc.anIntArray626 = newer.anIntArray626;
        if (look.head) npc.anIntArray625 = newer.anIntArray625;
        npc.anIntArray634 = newer.anIntArray634;
        npc.anIntArray656 = newer.anIntArray656;
        npc.anInt632 = newer.anInt632;
        npc.anInt630 = newer.anInt630;
        npc.anInt663 = newer.anInt663;
        npc.anInt658 = newer.anInt658;
    }

    private NpcLook look(NpcDefinition npc) {
        int number = (int) npc.id;
        if (npcs.containsKey(number)) return npcs.get(number);
        NpcLook look = null;
        try {
            look = npc.anIntArray622 != null ? shapesLook(npc) : ownLook(npc);
        } catch (IOException | RuntimeException exception) {
            report("NPC", number, exception);
        }
        npcs.put(number, look);
        return look;
    }

    private NpcLook ownLook(NpcDefinition npc) throws IOException {
        Integer number = npcNumbers.get((int) npc.id);
        byte[] data = number == null || npc.anIntArray626 == null ? null : definition(NPCS, number);
        NpcDefinition newer = data == null ? null : ModernDefinitions.npc(data);
        if (newer == null || newer.anIntArray626 == null) return null;
        int stand = newer.anInt621;
        int rig = animations.rig(stand);
        boolean head = newer.anIntArray625 != null;
        // The head and the body share their colours, so a 377 head only fits a newer body with the same ones.
        if (rig == NONE || !head && npc.anIntArray625 != null && !sameColours(npc, newer)) return null;
        newer.anIntArray626 = models(replace((int) npc.id, newer.anIntArray626));
        if (head) newer.anIntArray625 = models(replace((int) npc.id, newer.anIntArray625));
        newer.anInt621 = animations.play(stand, NONE);
        newer.anInt645 = animations.play(newer.anInt645, NONE);
        newer.anInt643 = animations.play(newer.anInt643, NONE);
        newer.anInt641 = animations.play(newer.anInt641, NONE);
        newer.anInt633 = animations.play(newer.anInt633, NONE);
        return new NpcLook(newer, stand, rig, head);
    }

    /** The models of a newer NPC with the replacements that the table has for the 377 one. */
    private int[] replace(int npc, int[] newer) {
        return Arrays.stream(newer).map(model -> npcModels.getOrDefault(key(npc, model), model)).filter(model -> model != 0)
                .toArray();
    }

    private static boolean sameColours(NpcDefinition npc, NpcDefinition newer) {
        return Arrays.equals(npc.anIntArray634, newer.anIntArray634) && Arrays.equals(npc.anIntArray656, newer.anIntArray656);
    }

    /**
     * An NPC that takes the shape of others stands and walks with its own animations, whichever shape it has. They can
     * only be newer if all the shapes are, and otherwise no shape is.
     */
    private NpcLook shapesLook(NpcDefinition npc) {
        NpcLook first = null;
        for (int shape : npc.anIntArray622) {
            if (shape == NONE) continue;
            NpcLook look = look(NpcDefinition.forId(shape));
            if (look == null) {
                for (int other : npc.anIntArray622) npcs.put(other, null);
                return null;
            }
            if (first == null) first = look;
        }
        if (first == null) return null;
        NpcDefinition own = new NpcDefinition();
        own.anInt621 = shapeAnimation(first, npc.anInt621, first.definition.anInt621);
        own.anInt645 = shapeAnimation(first, npc.anInt645, first.definition.anInt645);
        own.anInt643 = shapeAnimation(first, npc.anInt643, first.definition.anInt643);
        own.anInt641 = shapeAnimation(first, npc.anInt641, first.definition.anInt641);
        own.anInt633 = shapeAnimation(first, npc.anInt633, first.definition.anInt633);
        return new NpcLook(own, first.stand, first.rig, first.head);
    }

    private int shapeAnimation(NpcLook shape, int animation, int fallback) {
        if (!animations.isClassic(animation)) return NONE;
        int number = animation(shape, animation);
        return number == NONE ? fallback : number;
    }

    /**
     * The animation an NPC plays for one of the 377 cache. A newer NPC can only play what is made for its rig.
     *
     * @return -1 if it has a newer look and nothing to play.
     */
    static int npcAnimation(NpcDefinition npc, int animation) {
        NpcLook look = active == null || npc == null ? null : active.look(npc);
        return look == null || !active.animations.isClassic(animation) ? animation : active.animation(look, animation);
    }

    private int animation(NpcLook look, int animation) {
        Integer exception = npcAnimations.get(key(look.stand, animation));
        if (exception != null) return animations.play(exception, animation);
        return animations.rig(animation) == look.rig ? animations.play(animation, animation)
                : animations.adapt(animation, look.rig);
    }

    /** The animation a player plays for one of the 377 cache. A player who looks like an NPC moves like it. */
    static int playerAnimation(NpcDefinition npc, int animation) {
        if (npc != null) return npcAnimation(npc, animation);
        if (active == null || !active.animations.isClassic(animation)) return animation;
        int rig = active.animations.rig(PLAYER_STAND);
        int number = active.animations.rig(animation) == rig ? active.animations.play(animation, animation)
                : active.animations.adapt(animation, rig);
        return number == NONE ? animation : number;
    }

    /**
     * The animation of a model in an interface. Only chat heads have a newer look there. If the frame the interface was at
     * does not exist in it, because the head or the setting changed, it starts again.
     */
    static int interfaceAnimation(JagInterface widget, boolean second, int animation) {
        int number = active == null ? animation : active.interfaceNumber(widget, second, animation);
        if (widget.anInt235 >= Animation.animations[number].anInt294) widget.anInt235 = 0;
        return number;
    }

    private int interfaceNumber(JagInterface widget, boolean second, int animation) {
        int kind = second ? widget.anInt266 : widget.anInt283;
        boolean newer = kind == PLAYER_HEAD;
        if (kind == NPC_HEAD) {
            NpcLook look = look(NpcDefinition.forId(second ? widget.anInt267 : widget.anInt284));
            newer = look != null && look.head;
        }
        int number = newer ? animations.play(animation, animation) : NONE;
        return number == NONE ? animation : number;
    }

    private IdentityKit[] bodyParts() {
        IdentityKit[] looks = classicKits.clone();
        for (int id = 0; id < looks.length; id++) {
            try {
                byte[] data = definition(BODY_PARTS, id);
                IdentityKit look = data == null ? null : ModernDefinitions.bodyPart(data);
                IdentityKit classic = classicKits[id];
                if (look == null || look.part != classic.part || look.bodyModelIds == null && classic.bodyModelIds != null)
                    continue;
                if (look.bodyModelIds != null) look.bodyModelIds = models(look.bodyModelIds);
                look.headModelIds = models(look.headModelIds);
                look.notSelectable = classic.notSelectable;
                looks[id] = look;
            } catch (IOException | RuntimeException exception) {
                report("body part", id, exception);
            }
        }
        return looks;
    }

    private SpotAnimation[] spotAnimations() {
        SpotAnimation[] looks = classicSpots.clone();
        for (int id = 0; id < Math.min(CLASSIC_SPOTS, looks.length); id++) {
            try {
                byte[] data = definition(SPOT_ANIMATIONS, id);
                SpotAnimation look = data == null ? null : ModernDefinitions.spotAnimation(data);
                SpotAnimation classic = classicSpots[id];
                if (look == null || classic.animId == NONE != (look.animId == NONE)) continue;
                look.id = id;
                look.modelId = model(look.modelId);
                if (classic.animId != NONE) {
                    look.animId = animations.play(look.animId, classic.animId);
                    if (look.animId == NONE) continue;
                    look.animation = Animation.animations[look.animId];
                }
                looks[id] = look;
            } catch (IOException | RuntimeException exception) {
                report("spot animation", id, exception);
            }
        }
        return looks;
    }

    private void read(int kind, IntPredicate needed) throws IOException {
        Map<Integer, byte[]> files = cache.files(CONFIGS, kind, needed);
        if (files.isEmpty()) throw new IOException("the cache has no definitions of kind " + kind);
        definitions.put(kind, files);
    }

    private byte[] definition(int kind, int id) {
        return definitions.get(kind).get(id);
    }

    private static boolean sameName(String classic, String newer) {
        return (classic == null ? "null" : classic).equalsIgnoreCase(newer == null ? "null" : newer);
    }

    private int[] models(int[] newer) throws IOException {
        int[] numbers = new int[newer.length];
        for (int i = 0; i < numbers.length; i++) numbers[i] = model(newer[i]);
        return numbers;
    }

    /**
     * The client's number for a newer model, which is read and added if it is not there yet.
     *
     * @param newer {@link #NONE} stays what it is.
     */
    private int model(int newer) throws IOException {
        if (newer == NONE) return NONE;
        Integer known = models.get(newer);
        if (known != null) return known;
        byte[] data = cache.group(MODELS, newer);
        if (data == null) throw new IOException("the cache has no model " + newer);
        byte[] converted = ModernModelConverter.convert(data);
        if (nextModel >= MODEL_LIMIT) throw new IOException("too many models");
        int number = nextModel++;
        if (number >= Model.modelHeaders.length)
            Model.modelHeaders = Arrays.copyOf(Model.modelHeaders, Math.min(MODEL_LIMIT, number + number / 8 + 1));
        Model.unpackModelHeader(converted, number, (byte) 7);
        models.put(newer, number);
        return number;
    }
}
