import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Adds animations of a newer game cache to the client's own, under numbers after the last 377 one.
 * <p>
 * An animation moves a model through a rig: a list of steps, each of which acts on the vertices with certain labels. A
 * frame names the steps by their place in the list, so it only fits the rig it was made for, and a rig only fits models
 * whose labels mean the same. This is why a newer model needs newer animations.
 */
final class ModernAnimations {

    private static final int FRAMES = 0, RIGS = 1, CONFIGS = 2, SEQUENCES = 12;
    /** How many steps of a 377 rig may move a label that the newer one does not, for its frames to be used on that. */
    private static final int MAX_ODD_STEPS = 2;
    /** No animation, or no rig. */
    static final int NONE = -1;

    private final OsrsCache cache;
    private final Map<Integer, byte[]> definitions;
    /** How many animations the 377 cache has. Those that the server's map importer adds have another number there. */
    private static final int CLASSIC_ANIMATIONS = 3997;
    private int nextAnimation;
    private int nextFrame;
    private final Map<Integer, ModernDefinitions.Sequence> sequences = new HashMap<>();
    private final Map<Integer, Skeleton> rigs = new HashMap<>();
    /** The rig of each newer animation that was asked for. */
    private final Map<Integer, Integer> rigOfSequence = new HashMap<>();
    /** The client's number of each newer frame, by its group and file. */
    private final Map<Integer, Integer> frames = new HashMap<>();
    /** The client's number of each animation that was added, by the newer number or rig and the 377 number. */
    private final Map<Long, Integer> added = new HashMap<>(), adapted = new HashMap<>();

    ModernAnimations(OsrsCache cache) throws IOException {
        this.cache = cache;
        definitions = cache.files(CONFIGS, SEQUENCES, id -> true);
        nextAnimation = Animation.animations.length;
        nextFrame = AnimationFrame.animationFrames.length;
    }

    /** Whether the number is one of the 377 cache. */
    boolean isClassic(int animation) {
        return animation >= 0 && animation < CLASSIC_ANIMATIONS;
    }

    /** The rig a newer animation is made for, or {@link #NONE} if the client cannot play it. */
    int rig(int newer) {
        Integer known = rigOfSequence.get(newer);
        if (known != null) return known;
        int rig = NONE;
        try {
            ModernDefinitions.Sequence sequence = sequence(newer);
            if (sequence != null && sequence.frames.length > 0) {
                int frame = sequence.frames[0];
                byte[] data = cache.files(FRAMES, frame >>> 16, file -> file == (frame & 0xffff)).get(frame & 0xffff);
                if (data != null && data.length > 2) rig = unsignedShort(data);
            }
        } catch (IOException | RuntimeException exception) {
            ModernModels.report("animation", newer, exception);
        }
        rigOfSequence.put(newer, rig);
        return rig;
    }

    private ModernDefinitions.Sequence sequence(int newer) {
        ModernDefinitions.Sequence sequence = sequences.get(newer);
        byte[] data = definitions.get(newer);
        if (sequence == null && data != null) {
            sequence = ModernDefinitions.sequence(data);
            sequences.put(newer, sequence);
        }
        return sequence;
    }

    /**
     * The client's number for a newer animation, which is added if it is not there yet.
     *
     * @param classic the 377 animation it is played in place of, whose priority and other rules it keeps, or {@link #NONE}.
     * @return {@link #NONE} if the client cannot play it.
     */
    int play(int newer, int classic) {
        if (newer < 0) return NONE;
        long key = (long) newer << 32 | classic & 0xffffffffL;
        Integer known = added.get(key);
        if (known != null) return known;
        int number = NONE;
        try {
            Animation animation = rig(newer) == NONE ? null : convert(sequence(newer), classic);
            if (animation != null) number = add(animation);
        } catch (IOException | RuntimeException exception) {
            ModernModels.report("animation", newer, exception);
        }
        added.put(key, number);
        return number;
    }

    private Animation convert(ModernDefinitions.Sequence sequence, int classic) throws IOException {
        Animation settings = sequence.settings;
        Animation animation = new Animation();
        int count = sequence.frames.length;
        Set<Integer> all = new HashSet<>();
        for (int frame : sequence.frames) all.add(frame);
        if (sequence.chatFrames != null) for (int frame : sequence.chatFrames) all.add(frame);
        load(all);
        animation.anInt294 = count;
        animation.anIntArray295 = new int[count];
        animation.anIntArray296 = new int[count];
        animation.anIntArray297 = new int[count];
        for (int i = 0; i < count; i++) {
            animation.anIntArray295[i] = frames.getOrDefault(sequence.frames[i], NONE);
            boolean chat = sequence.chatFrames != null && i < sequence.chatFrames.length;
            animation.anIntArray296[i] = chat ? frames.getOrDefault(sequence.chatFrames[i], NONE) : NONE;
            animation.anIntArray297[i] = Math.max(1, sequence.durations[i]);
        }
        animation.anInt298 = settings.anInt298;
        animation.anIntArray299 = settings.anIntArray299;
        animation.aBoolean300 = settings.aBoolean300;
        animation.anInt304 = settings.anInt304;
        Animation rules = classic == NONE ? settings : Animation.animations[classic];
        animation.anInt301 = rules.anInt301;
        animation.anInt302 = heldItem(settings.anInt302, rules.anInt302);
        animation.anInt303 = heldItem(settings.anInt303, rules.anInt303);
        animation.anInt305 = rules.anInt305;
        animation.anInt306 = rules.anInt306;
        animation.type = rules.type;
        return animation;
    }

    /** What an animation puts in a player's hand: a body part from 256, an item from 512, 0 for nothing and -1 for no change. */
    private static int heldItem(int newer, int classic) {
        boolean known = newer <= 0 || newer >= 256 && newer < 256 + IdentityKit.count
                || newer >= 512 && newer < 512 + ItemDefinition.count;
        return known ? newer : classic;
    }

    private int add(Animation animation) {
        int number = nextAnimation++;
        if (number >= Animation.animations.length)
            Animation.animations = Arrays.copyOf(Animation.animations, number + number / 4 + 1);
        Animation.animations[number] = animation;
        return number;
    }

    private int add(AnimationFrame frame) {
        int number = nextFrame++;
        if (number >= AnimationFrame.animationFrames.length)
            AnimationFrame.animationFrames = Arrays.copyOf(AnimationFrame.animationFrames, number + number / 4 + 1);
        AnimationFrame.animationFrames[number] = frame;
        return number;
    }

    /** Adds the frames that are not there yet. All frames of an animation are usually in one group. */
    private void load(Set<Integer> wanted) throws IOException {
        Map<Integer, Set<Integer>> files = new HashMap<>();
        for (int frame : wanted)
            if (!frames.containsKey(frame)) files.computeIfAbsent(frame >>> 16, group -> new HashSet<>()).add(frame & 0xffff);
        for (Map.Entry<Integer, Set<Integer>> group : files.entrySet()) {
            Map<Integer, byte[]> contents = cache.files(FRAMES, group.getKey(), group.getValue()::contains);
            for (Map.Entry<Integer, byte[]> file : contents.entrySet())
                frames.put(group.getKey() << 16 | file.getKey(), add(frame(file.getValue())));
        }
    }

    private AnimationFrame frame(byte[] data) throws IOException {
        Skeleton rig = skeleton(unsignedShort(data));
        int steps = data[2] & 0xff;
        JagBuffer flags = new JagBuffer(data);
        flags.position = 3;
        JagBuffer amounts = new JagBuffer(data);
        amounts.position = 3 + steps;
        // A step that turns or scales can need the pivot step before it, which adds one.
        int[][] out = new int[4][steps * 2];
        int count = 0;
        int last = -1;
        for (int step = 0; step < steps; step++) {
            int flag = flags.getByte();
            if (flag == 0) continue;
            if (rig.opcodes[step] != 0) {
                for (int before = step - 1; before > last; before--) {
                    if (rig.opcodes[before] != 0) continue;
                    out[0][count++] = before;
                    break;
                }
            }
            int unchanged = rig.opcodes[step] == 3 ? 128 : 0;
            out[0][count] = step;
            for (int axis = 0; axis < 3; axis++)
                out[axis + 1][count] = (flag & 1 << axis) != 0 ? amounts.getSignedSmart() : unchanged;
            count++;
            last = step;
        }
        AnimationFrame frame = new AnimationFrame();
        frame.frameDuration = 1;
        frame.skeleton = rig;
        frame.instructionCount = count;
        frame.instructionIndices = Arrays.copyOf(out[0], count);
        frame.transformationX = Arrays.copyOf(out[1], count);
        frame.transformationY = Arrays.copyOf(out[2], count);
        frame.transformationZ = Arrays.copyOf(out[3], count);
        return frame;
    }

    /** Newer rigs store the size of every step's label list before the lists, and 377 rigs in front of each list. */
    private Skeleton skeleton(int id) throws IOException {
        Skeleton known = rigs.get(id);
        if (known != null) return known;
        byte[] data = cache.group(RIGS, id);
        if (data == null) throw new IOException("the cache has no rig " + id);
        int steps = data[0] & 0xff;
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        out.write(data, 0, 1 + steps);
        int labels = 1 + steps * 2;
        for (int step = 0; step < steps; step++) {
            int count = data[1 + steps + step] & 0xff;
            out.write(count);
            out.write(data, labels, count);
            labels += count;
        }
        Skeleton rig = new Skeleton(new JagBuffer(out.toByteArray()), 0);
        rigs.put(id, rig);
        return rig;
    }

    /**
     * The client's number for a 377 animation that plays its own frames on a newer rig. That works for a rig that begins
     * with the steps of the 377 one, as the newer player rig does.
     *
     * @return {@link #NONE} if the newer rig has other steps.
     */
    int adapt(int classic, int rig) {
        long key = (long) rig << 32 | classic;
        Integer known = adapted.get(key);
        if (known != null) return known;
        int number = NONE;
        try {
            Animation from = Animation.animations[classic];
            Skeleton to = rig == NONE ? null : skeleton(rig);
            if (to != null && fits(from.anIntArray295, to) && fits(from.anIntArray296, to)) {
                Animation animation = new Animation();
                animation.anInt294 = from.anInt294;
                animation.anIntArray295 = adaptFrames(from.anIntArray295, to);
                animation.anIntArray296 = adaptFrames(from.anIntArray296, to);
                animation.anIntArray297 = from.anIntArray297.clone();
                animation.anInt298 = from.anInt298;
                animation.anIntArray299 = from.anIntArray299;
                animation.aBoolean300 = from.aBoolean300;
                animation.anInt301 = from.anInt301;
                animation.anInt302 = from.anInt302;
                animation.anInt303 = from.anInt303;
                animation.anInt304 = from.anInt304;
                animation.anInt305 = from.anInt305;
                animation.anInt306 = from.anInt306;
                animation.type = from.type;
                number = add(animation);
            }
        } catch (IOException | RuntimeException exception) {
            ModernModels.report("rig", rig, exception);
        }
        adapted.put(key, number);
        return number;
    }

    private static boolean fits(int[] frameIds, Skeleton rig) {
        for (int id : frameIds) {
            AnimationFrame frame = id == NONE ? null : AnimationFrame.forId(id);
            if (frame != null && !fits(frame.skeleton, rig)) return false;
        }
        return true;
    }

    private static boolean fits(Skeleton classic, Skeleton rig) {
        if (classic.instructionCount > rig.instructionCount) return false;
        int odd = 0;
        for (int step = 0; step < classic.instructionCount; step++) {
            if (classic.opcodes[step] != rig.opcodes[step]) return false;
            Set<Integer> labels = new HashSet<>();
            for (int label : rig.boneGroups[step]) labels.add(label);
            for (int label : classic.boneGroups[step]) {
                if (labels.contains(label)) continue;
                if (++odd > MAX_ODD_STEPS) return false;
                break;
            }
        }
        return true;
    }

    private int[] adaptFrames(int[] frameIds, Skeleton rig) {
        int[] out = new int[frameIds.length];
        for (int i = 0; i < out.length; i++) {
            AnimationFrame from = frameIds[i] == NONE ? null : AnimationFrame.forId(frameIds[i]);
            if (from == null) {
                out[i] = NONE;
                continue;
            }
            AnimationFrame frame = new AnimationFrame();
            frame.frameDuration = from.frameDuration;
            frame.skeleton = rig;
            frame.instructionCount = from.instructionCount;
            frame.instructionIndices = from.instructionIndices;
            frame.transformationX = from.transformationX;
            frame.transformationY = from.transformationY;
            frame.transformationZ = from.transformationZ;
            out[i] = add(frame);
        }
        return out;
    }

    private static int unsignedShort(byte[] data) {
        return (data[0] & 0xff) << 8 | data[1] & 0xff;
    }
}
