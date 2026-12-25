import java.util.ArrayList;
import java.util.List;
import java.util.function.IntFunction;

/**
 * Experience drops: each gain of experience drawn as its amount beside the icons of the skills it went to, rising
 * up the top right corner of the game view and disappearing at the top, as in the newer game.
 * <p>
 * A gain is the rise of a skill's total experience from one skill packet to the next, so the drops show whatever the
 * server awarded, at any experience rate. The first total of each skill after a login only sets the baseline, and a
 * total that stays the same or falls (a level change, a boost, a drain) shows nothing.
 * <p>
 * The server sends every skill packet of a game tick before that tick's player update. Gains that arrive before the
 * same player update therefore came from the same tick, and are shown as one drop with several icons when grouped,
 * or as one drop per skill otherwise.
 * <p>
 * Drops move by the time elapsed in client pixels, from the moment their packet was read, so they move smoothly at any
 * frame rate. A drop that would overlap the one above it starts lower instead, and keeps that distance as both rise.
 * While the newest drop still waits below the start line, all drops rise faster in proportion to how far below it is,
 * so drops that arrive faster than they rise (several skills a tick, one drop each) cannot pile up.
 * <p>
 * The player chooses where the drops rise (right, middle or left of the game view), how fast, the colour of the amounts
 * and whether the skill icons are drawn. The constants below are the defaults.
 * <p>
 * The totals also feed the {@link XpCounter} above the drops: the sum of all skills, what they gained since the session
 * began or the count was reset, and the skill trained last. These are kept up to date while drops are hidden.
 */
final class XpDrops {

    /** How far a drop rises before it is gone, in client pixels. */
    static final int TRAVEL = 100;
    /** How fast a drop rises by default, in client pixels a second: one pixel each 20 ms game cycle. */
    static final int SPEED = 50;
    /** The speeds a player can choose: slow, normal and fast. */
    static final int[] SPEEDS = {30, SPEED, 80};
    /** The longest step drops are moved in at once, so a speed that changes as they move is followed closely. */
    static final long STEP_NANOS = 20_000_000L;
    /** After this long without being moved (no drawing, no gains), every drop would be gone, so they are cleared. */
    static final long STALE_NANOS = 10L * 1_000_000_000L;
    /** The height of one drop, which is the height of a skill icon. */
    static final int ROW_HEIGHT = 25;
    /** Space between the icons and the amount, and between two icons. */
    static final int AMOUNT_GAP = 3, ICON_GAP = 1;
    static final int COLOUR = 0xffffff;
    /** The colours a player can choose for the amounts: white, yellow, orange, red, pink, purple, blue, cyan, green. */
    static final int[] COLOURS = {COLOUR, 0xffff00, 0xff981f, 0xff0000, 0xff80c0, 0xb070ff, 0x4f9cff, 0x00ffff, 0x00ff00};
    /** Where the drops rise: the anchor given to {@link #draw} is their right edge, their middle or their left edge. */
    static final int RIGHT = 0, CENTRE = 1, LEFT = 2;
    /** Most drops kept at once; a burst beyond this drops the oldest. */
    static final int MAX_DROPS = 32;
    /**
     * Longest time gains keep joining a drop while no player update arrives, well under one 600 ms tick, so the
     * gains of two ticks are never merged.
     */
    static final long GROUP_WINDOW_NANOS = 300_000_000L;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    /**
     * The skills tab icon of each skill id, as the sheet and frame of the media archive that the skills tab
     * (interface 3917) draws beside that skill's level.
     */
    private static final String[] ICON_SHEETS = {
            "staticons", "staticons", "staticons", "staticons", "staticons", "staticons", "staticons",
            "staticons", "staticons", "staticons", "staticons", "staticons", "staticons", "staticons",
            "staticons", "staticons", "staticons", "staticons", "staticons2", "staticons2", "staticons2",
    };
    private static final int[] ICON_FRAMES = {
            0, 2, 1, 6, 3, 4, 5, 15, 17, 11, 14, 16, 10, 13, 12, 8, 7, 9, 1, 2, 0,
    };

    /**
     * The order the newer game goes through the skills in (client script 1004). Of the skills that gain experience in one
     * tick, the first in this order is the one trained last, so a hit with a sword counts as Attack, not Hitpoints.
     */
    private static final int[] SKILL_ORDER = {10, 0, 2, 4, 6, 1, 3, 5, 16, 15, 17, 12, 20, 14, 13, 7, 11, 8, 9, 18, 19};

    /**
     * Reads the skill icons from the media archive.
     *
     * @return the icon of each skill id; skills without one, or whose sprite is missing, are null
     */
    static RgbSprite[] loadIcons(Archive media, int skillCount) {
        RgbSprite[] icons = new RgbSprite[skillCount];
        for (int skill = 0; skill < Math.min(skillCount, ICON_SHEETS.length); skill++) {
            try {
                icons[skill] = new RgbSprite(media, ICON_SHEETS[skill], ICON_FRAMES[skill]);
            } catch (RuntimeException exception) {
                System.err.println("Unable to read the icon of skill " + skill + ": " + exception);
            }
        }
        return icons;
    }

    /** One drop: its amount, the skills it went to and where it is. */
    static final class Drop {
        long amount;
        /** Bit {@code 1 << skill} for each skill in the drop. */
        int skills;
        final long created;
        /** How far below the start line the top of the drop is; negative once it has risen past the line. */
        double offset;
        /** True until the player update of its tick, while more gains of that tick may join it. */
        boolean open = true;

        Drop(int skill, long amount, long created, double offset) {
            this.skills = 1 << skill;
            this.amount = amount;
            this.created = created;
            this.offset = offset;
        }
    }

    /** The box and the progress bar above the drops. */
    final XpCounter counter = new XpCounter(this);
    private final int[] experience;
    private final boolean[] known;
    /** The totals the session count starts from, and the skills that have one. */
    private final int[] sessionStart;
    private final boolean[] counted;
    /** The skill trained last, or -1. */
    private int recentSkill = -1;
    /** True from the first gain of a tick until its player update. */
    private boolean gainedThisTick;
    private final List<Drop> drops = new ArrayList<>();
    /** When the drops were last moved, from {@link System#nanoTime()}. */
    private long movedAt;
    private boolean enabled;
    private boolean grouped;
    private int position = RIGHT;
    private int speed = SPEED;
    private int colour = COLOUR;
    private boolean icons = true;

    XpDrops(int skillCount, boolean enabled, boolean grouped) {
        experience = new int[skillCount];
        known = new boolean[skillCount];
        sessionStart = new int[skillCount];
        counted = new boolean[skillCount];
        this.enabled = enabled;
        this.grouped = grouped;
    }

    /** Forgets every drop and baseline, so the totals sent after a reconnect show no drops. The session goes on. */
    void reset() {
        java.util.Arrays.fill(known, false);
        drops.clear();
    }

    /** Starts over for a login: the totals sent next set new baselines, and the session count starts from them. */
    void startSession() {
        reset();
        java.util.Arrays.fill(experience, 0);
        java.util.Arrays.fill(sessionStart, 0);
        java.util.Arrays.fill(counted, false);
        recentSkill = -1;
        gainedThisTick = false;
    }

    /** Counts the experience of the session from the current totals on. */
    void resetSessionCount() {
        System.arraycopy(experience, 0, sessionStart, 0, experience.length);
    }

    /** The experience of a skill, as last sent. */
    int experience(int skill) {
        return experience[skill];
    }

    /** The experience of all skills together. */
    long total() {
        long total = 0;
        for (int amount : experience) total += amount;
        return total;
    }

    /** How far the totals are above those the session count started from. Negative when more was drained than gained. */
    long sessionGained() {
        long gained = 0;
        for (int skill = 0; skill < experience.length; skill++) gained += (long) experience[skill] - sessionStart[skill];
        return gained;
    }

    /** The skill trained last in this session, or -1 before the first gain. */
    int recentSkill() {
        return recentSkill;
    }

    /**
     * Shows or hides drops. Totals are still tracked while they are hidden, so turning them on never shows a gain
     * made in the meantime.
     */
    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) drops.clear();
    }

    boolean enabled() {
        return enabled;
    }

    /** Chooses one drop for all skills of a tick, or one drop per skill. */
    void setGrouped(boolean grouped) {
        this.grouped = grouped;
    }

    boolean grouped() {
        return grouped;
    }

    /** The speed of a choice in {@link #SPEEDS}; a choice out of range gets the nearest speed. */
    static int speed(int choice) {
        return SPEEDS[Math.max(0, Math.min(SPEEDS.length - 1, choice))];
    }

    /** The colour of a choice in {@link #COLOURS}; a choice out of range gets white. */
    static int colour(int choice) {
        return choice >= 0 && choice < COLOURS.length ? COLOURS[choice] : COLOUR;
    }

    /** Chooses where the drops rise, one of {@link #RIGHT}, {@link #CENTRE} and {@link #LEFT}. */
    void setPosition(int position) {
        this.position = position == CENTRE || position == LEFT ? position : RIGHT;
    }

    int position() {
        return position;
    }

    /** Sets how fast the drops rise, in client pixels a second. */
    void setSpeed(int speed) {
        this.speed = Math.max(1, speed);
    }

    int speed() {
        return speed;
    }

    /** Sets the colour of the amounts. */
    void setColour(int colour) {
        this.colour = colour;
    }

    int colour() {
        return colour;
    }

    /** Draws the skill icons beside the amounts, or the amounts alone. */
    void setIcons(boolean icons) {
        this.icons = icons;
    }

    boolean icons() {
        return icons;
    }

    /**
     * Takes a skill's total experience from a skill packet and starts or extends a drop when it rose.
     *
     * @param now the time the packet was read, from {@link System#nanoTime()}
     */
    void experienceChanged(int skill, int total, long now) {
        if (skill < 0 || skill >= experience.length) return;
        boolean hadTotal = known[skill];
        int previous = experience[skill];
        experience[skill] = total;
        known[skill] = true;
        if (!counted[skill]) {
            counted[skill] = true;
            sessionStart[skill] = total;
        }
        if (!hadTotal || total <= previous) return;
        if (!gainedThisTick || order(skill) < order(recentSkill)) recentSkill = skill;
        gainedThisTick = true;
        if (!enabled) return;
        add(skill, (long) total - previous, now);
    }

    /** Called for each player update: the gains of its tick are complete, so later gains start a new drop. */
    void tickEnded() {
        for (Drop drop : drops) drop.open = false;
        gainedThisTick = false;
    }

    /** The place of a skill in {@link #SKILL_ORDER}, after all others for a skill that is not in it. */
    private static int order(int skill) {
        for (int index = 0; index < SKILL_ORDER.length; index++) {
            if (SKILL_ORDER[index] == skill) return index;
        }
        return SKILL_ORDER.length;
    }

    private void add(int skill, long amount, long now) {
        int bit = 1 << skill;
        for (int index = drops.size() - 1; index >= 0; index--) {
            Drop drop = drops.get(index);
            if (!drop.open || now - drop.created > GROUP_WINDOW_NANOS) break;
            if (grouped || drop.skills == bit) {
                drop.amount += amount;
                drop.skills |= bit;
                return;
            }
        }
        move(now);
        double startOffset = 0;
        if (!drops.isEmpty()) {
            startOffset = Math.max(0, drops.get(drops.size() - 1).offset + ROW_HEIGHT);
        }
        if (drops.size() == MAX_DROPS) drops.remove(0);
        drops.add(new Drop(skill, amount, now, startOffset));
    }

    /**
     * Moves the drops up to a time and removes those that have risen out of sight. All drops move together, at the
     * chosen speed plus that speed again for each row the newest drop still waits below the start line, so their
     * spacing never changes. Times earlier than the last move are ignored.
     */
    private void move(long now) {
        long elapsed = now - movedAt;
        if (drops.isEmpty() || elapsed > STALE_NANOS) {
            drops.clear();
            movedAt = now;
            return;
        }
        if (elapsed <= 0) return;
        movedAt = now;
        while (elapsed > 0) {
            long step = Math.min(elapsed, STEP_NANOS);
            elapsed -= step;
            double backlog = Math.max(0, drops.get(drops.size() - 1).offset) / ROW_HEIGHT;
            double distance = speed * (1 + backlog) * step / NANOS_PER_SECOND;
            for (Drop drop : drops) drop.offset -= distance;
        }
        drops.removeIf(drop -> drop.offset + TRAVEL + ROW_HEIGHT <= 0);
    }

    /** The drops still shown at a time, oldest first, moved up to that time. */
    List<Drop> drops(long now) {
        move(now);
        return drops;
    }

    /**
     * Draws the drops into the current {@link Drawable} target, clipped at the top of their area.
     *
     * @param icons  the icon of a skill, or null for a skill without one
     * @param anchor where the drops line up: their right edge, their middle or their left edge, as the position says
     * @param top    the top of the area; drops start {@link #TRAVEL} pixels below it and vanish at it
     */
    void draw(JagFont font, IntFunction<RgbSprite> icons, int anchor, int top, long now) {
        if (!enabled) return;
        List<Drop> shown = drops(now);
        if (shown.isEmpty()) return;
        int clipTop = Drawable.startY;
        Drawable.startY = Math.max(clipTop, top);
        try {
            for (Drop drop : shown) {
                int rowTop = top + TRAVEL + (int) Math.floor(drop.offset);
                if (rowTop + ROW_HEIGHT <= Drawable.startY || rowTop >= Drawable.endY) continue;
                drawDrop(font, icons, drop, right(font, icons, drop, anchor), rowTop);
            }
        } finally {
            Drawable.startY = clipTop;
        }
    }

    /** The right edge of a drop lined up at an anchor in the chosen position. */
    private int right(JagFont font, IntFunction<RgbSprite> icons, Drop drop, int anchor) {
        if (position == RIGHT) return anchor;
        int width = width(font, icons, drop);
        return position == LEFT ? anchor + width : anchor + (width + 1) / 2;
    }

    /** The width of a drop: its amount, and its icons with the gaps between them when icons are drawn. */
    int width(JagFont font, IntFunction<RgbSprite> icons, Drop drop) {
        int width = font.method473(format(drop.amount), (byte) -53);
        if (!this.icons) return width;
        boolean first = true;
        for (int skill = 31; skill >= 0; skill--) {
            if ((drop.skills & 1 << skill) == 0) continue;
            RgbSprite icon = icons.apply(skill);
            if (icon == null) continue;
            width += (first ? AMOUNT_GAP : ICON_GAP) + icon.width_1490;
            first = false;
        }
        return width;
    }

    private void drawDrop(JagFont font, IntFunction<RgbSprite> icons, Drop drop, int right, int rowTop) {
        String text = format(drop.amount);
        int textX = right - font.method473(text, (byte) -53);
        font.drawString(text, colour, textX, baseline(font, rowTop), true);
        if (!this.icons) return;
        int iconRight = textX - AMOUNT_GAP;
        for (int skill = 31; skill >= 0; skill--) {
            if ((drop.skills & 1 << skill) == 0) continue;
            RgbSprite icon = icons.apply(skill);
            if (icon == null) continue;
            int x = iconRight - icon.width_1490;
            int y = rowTop + (ROW_HEIGHT - icon.height_1491) / 2;
            // the sprite adds its own offsets inside its box, so take them off to place its visible pixels
            icon.method461(y - icon.attrib_1493, x - icon.attrib_492, -488);
            iconRight = x - ICON_GAP;
        }
    }

    /** The baseline that centres the digits of a font in a row. */
    static int baseline(JagFont font, int rowTop) {
        int inkTop = Integer.MAX_VALUE, inkBottom = Integer.MIN_VALUE;
        for (char c = '0'; c <= '9'; c++) {
            inkTop = Math.min(inkTop, font.glyphAttribute2_1504[c]);
            inkBottom = Math.max(inkBottom, font.glyphAttribute2_1504[c] + font.glyphHeight[c]);
        }
        // a glyph's top is drawn at baseline - anInt1506 + its offset, and the shadow adds one row below
        return rowTop + (ROW_HEIGHT - (inkBottom - inkTop) - 1) / 2 - inkTop + font.anInt1506;
    }

    /** An amount with a comma between each group of three digits, such as 1,234,567. */
    static String format(long amount) {
        String digits = Long.toString(amount);
        StringBuilder text = new StringBuilder(digits.length() + digits.length() / 3);
        for (int index = 0; index < digits.length(); index++) {
            if (index > 0 && (digits.length() - index) % 3 == 0) text.append(',');
            text.append(digits.charAt(index));
        }
        return text.toString();
    }
}
