import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The tiles, objects and NPCs a player marked to have them highlighted, see {@link WorldOverlays}.
 * <p>
 * Tiles, objects and the names of NPCs are saved in a text file with one mark a line, written on every change. A single
 * NPC is marked by the number the server gave it, which means nothing in another session, so those marks are not saved.
 */
final class WorldMarks {
    /** The file of the marks, in the folder of {@code client.properties}. */
    static final String FILE = "world-marks.txt";
    private static final String TILE = "tile", OBJECT = "object", NPC = "npc";
    private static final String HEADER = "# What is marked in the game world: tile <plane> <x> <y>, "
            + "object <plane> <x> <y> <id> or npc <name>.";

    /** A tile by its place in the whole world. */
    record TileMark(int plane, int x, int y) {
    }

    /** An object by its number and the place of its south west tile in the whole world. */
    record ObjectMark(int plane, int x, int y, int id) {
    }

    private final Path file;
    private final Set<TileMark> tiles = new LinkedHashSet<>();
    private final Set<ObjectMark> objects = new LinkedHashSet<>();
    private final Set<String> npcNames = new LinkedHashSet<>();
    /** The name of each NPC that is marked by its number. */
    private final Map<Integer, String> npcs = new HashMap<>();
    /** The lines of the file that make no sense, which are kept so that a slip while editing it loses nothing. */
    private final List<String> unknown = new ArrayList<>();
    /** Whether the file can be written: one that exists but could not be read is left alone. */
    private boolean writable = true;

    /** Reads the marks of a file. One that does not exist has none. */
    WorldMarks(Path file) {
        this.file = file;
        if (!Files.exists(file)) return;
        try {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            (text.startsWith("\uFEFF") ? text.substring(1) : text).lines().forEach(line -> read(line.trim()));
        } catch (IOException exception) {
            writable = false;
            System.err.println("Unable to read the marks in " + file + ", so new ones are not saved: " + exception);
        }
    }

    private void read(String line) {
        if (line.isEmpty() || line.startsWith("#")) return;
        String[] parts = line.split("\\s+", 2);
        String values = parts.length == 2 ? parts[1] : "";
        try {
            switch (parts[0]) {
                case TILE -> {
                    int[] numbers = numbers(values, 3);
                    tiles.add(new TileMark(numbers[0], numbers[1], numbers[2]));
                }
                case OBJECT -> {
                    int[] numbers = numbers(values, 4);
                    objects.add(new ObjectMark(numbers[0], numbers[1], numbers[2], numbers[3]));
                }
                case NPC -> {
                    if (values.isEmpty()) throw new IllegalArgumentException("no name");
                    npcNames.add(values);
                }
                default -> throw new IllegalArgumentException("no such mark");
            }
        } catch (IllegalArgumentException exception) {
            unknown.add(line);
            System.err.println("A line of " + file + " makes no sense: " + line);
        }
    }

    private static int[] numbers(String text, int count) {
        String[] parts = text.split("\\s+");
        if (parts.length != count) throw new IllegalArgumentException("needs " + count + " numbers");
        int[] numbers = new int[count];
        for (int index = 0; index < count; index++) numbers[index] = Integer.parseInt(parts[index]);
        if (numbers[0] < 0 || numbers[0] > 3) throw new IllegalArgumentException("no such plane");
        return numbers;
    }

    Set<TileMark> tiles() {
        return Collections.unmodifiableSet(tiles);
    }

    Set<ObjectMark> objects() {
        return Collections.unmodifiableSet(objects);
    }

    boolean anyNpcs() {
        return !npcNames.isEmpty() || !npcs.isEmpty();
    }

    /** Whether every NPC with this name is marked. */
    boolean namedNpc(String name) {
        return npcNames.contains(name);
    }

    /**
     * Whether this one NPC is marked by its number. The server gives the numbers of NPCs that are gone to others, so the
     * name has to be the same too.
     */
    boolean singleNpc(int index, String name) {
        return name.equals(npcs.get(index));
    }

    /** Marks a tile, or takes its mark away. */
    void toggle(TileMark tile) {
        if (!tiles.remove(tile)) tiles.add(tile);
        save();
    }

    /** Marks an object, or takes its mark away. */
    void toggle(ObjectMark object) {
        if (!objects.remove(object)) objects.add(object);
        save();
    }

    /** Marks one NPC until the session ends, or takes its mark away. */
    void toggleNpc(int index, String name) {
        if (!npcs.remove(index, name)) npcs.put(index, name);
    }

    /** Marks every NPC with a name, or takes the marks of all of them away, also of those marked one by one. */
    void toggleNpcs(String name) {
        if (!npcNames.remove(name)) npcNames.add(name);
        npcs.values().removeIf(name::equals);
        save();
    }

    /** Forgets the NPCs marked by number, when a session begins in which the numbers mean others. */
    void forgetSingleNpcs() {
        npcs.clear();
    }

    private void save() {
        if (!writable) return;
        List<String> lines = new ArrayList<>();
        lines.add(HEADER);
        for (TileMark tile : tiles) lines.add(TILE + " " + tile.plane + " " + tile.x + " " + tile.y);
        for (ObjectMark object : objects)
            lines.add(OBJECT + " " + object.plane + " " + object.x + " " + object.y + " " + object.id);
        for (String name : npcNames) lines.add(NPC + " " + name);
        lines.addAll(unknown);
        try {
            Path temporary = Files.createTempFile(file.getParent(), ".world-marks-", ".txt");
            try {
                Files.write(temporary, lines, StandardCharsets.UTF_8);
                try {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException exception) {
                    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException exception) {
            System.err.println("Unable to save the marks to " + file + ": " + exception);
        }
    }
}
