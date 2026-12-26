import luna.ClientConfigurationFixture;

import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * Checks which skill packets make experience drops, how gains of one tick are grouped, how drops rise, stack and
 * disappear, how a drop is drawn and clipped, where the drops sit in both layouts, and that every skill has an icon.
 */
public final class XpDropsTest {
    private static final long MILLIS = 1_000_000L;
    private static final long T0 = 5_000 * MILLIS;
    private static final int ATTACK = 0, STRENGTH = 2, HITPOINTS = 3, MAGIC = 6;
    private static final int BACKGROUND = 0x123456, TEXT = XpDrops.COLOUR, ATTACK_ICON = 0x00ff00,
            HITPOINTS_ICON = 0xff0000;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            settings(configurationFixture);
            baselines();
            groupedTick();
            sessionCount();
            separateSkillsTick();
            groupWindow();
            motionAndStacking();
            backlog();
            hiddenDrops();
            formatting();
            drawing();
            clipping();
            scaledDrawing();
            positions();
            speedColourAndIcons();
            placement();
            cacheIcons();
            System.out.println("XpDropsTest passed");
        }
    }

    private static void baselines() {
        XpDrops drops = new XpDrops(25, true, true);
        drops.experienceChanged(ATTACK, 1_000, T0);
        check(drops.drops(T0).isEmpty(), "the first total after a login only sets the baseline");
        drops.experienceChanged(ATTACK, 1_040, T0);
        check(drops.drops(T0).size() == 1 && drops.drops(T0).get(0).amount == 40,
                "a rise of the total is one drop of the difference");
        drops.tickEnded();
        drops.experienceChanged(ATTACK, 1_040, T0 + 600 * MILLIS);
        check(drops.drops(T0 + 600 * MILLIS).size() == 1, "a level or boost packet with the same total shows nothing");
        drops.experienceChanged(ATTACK, 900, T0 + 600 * MILLIS);
        check(drops.drops(T0 + 600 * MILLIS).size() == 1, "a falling total shows nothing");
        drops.experienceChanged(ATTACK, 950, T0 + 1_200 * MILLIS);
        List<XpDrops.Drop> shown = drops.drops(T0 + 1_200 * MILLIS);
        check(shown.size() == 2 && shown.get(1).amount == 50, "a fall moves the baseline, so the next rise counts from it");
        drops.experienceChanged(-1, 10, T0);
        drops.experienceChanged(25, 10, T0);

        drops.reset();
        check(drops.drops(T0).isEmpty(), "a reset clears the drops");
        drops.experienceChanged(ATTACK, 50_000, T0);
        check(drops.drops(T0).isEmpty(), "after a reset the next total only sets the baseline again");
    }

    private static void groupedTick() {
        XpDrops drops = withBaselines(true);
        // one melee hit: Attack, then Hitpoints, in the same tick
        drops.experienceChanged(ATTACK, 1_040, T0);
        drops.experienceChanged(HITPOINTS, 1_013, T0);
        List<XpDrops.Drop> shown = drops.drops(T0);
        check(shown.size() == 1 && shown.get(0).amount == 53, "the gains of one tick are summed into one drop");
        check(shown.get(0).skills == (1 << ATTACK | 1 << HITPOINTS), "a grouped drop has the icons of both skills");
        check(drops.sessionGained() == 53, "the session counts every skill of the tick");
        check(drops.recentSkill() == ATTACK, "a hit counts as training Attack, though Hitpoints came last");
        drops.tickEnded();
        drops.experienceChanged(ATTACK, 1_080, T0 + 20 * MILLIS);
        check(drops.drops(T0 + 20 * MILLIS).size() == 2, "a gain after the player update starts a new drop");
    }

    /** The session count, the total and the skill trained last. */
    private static void sessionCount() {
        XpDrops drops = new XpDrops(25, true, true);
        check(drops.total() == 0 && drops.sessionGained() == 0 && drops.recentSkill() == -1, "nothing counted at first");
        for (int skill = 0; skill < 21; skill++) drops.experienceChanged(skill, 200_000_000, T0);
        check(drops.total() == 4_200_000_000L, "the total of all skills is larger than an int: " + drops.total());
        check(drops.sessionGained() == 0 && drops.recentSkill() == -1, "the totals sent at a login count as nothing");

        drops = new XpDrops(25, true, true);
        drops.experienceChanged(ATTACK, 1_000, T0);
        drops.experienceChanged(HITPOINTS, 1_154, T0);
        drops.tickEnded();
        drops.experienceChanged(HITPOINTS, 1_160, T0);
        check(drops.recentSkill() == HITPOINTS, "Hitpoints alone is the skill trained last");
        drops.experienceChanged(ATTACK, 1_020, T0);
        check(drops.recentSkill() == ATTACK, "Attack goes before Hitpoints in the same tick, in either order");
        drops.tickEnded();
        drops.experienceChanged(MAGIC, 0, T0);
        drops.experienceChanged(MAGIC, 7, T0);
        check(drops.recentSkill() == MAGIC, "a later tick replaces the skill, whatever its place in the order");
        check(drops.sessionGained() == 33 && drops.total() == 2_187, "gains add up: " + drops.sessionGained());

        drops.setEnabled(false);
        drops.experienceChanged(ATTACK, 1_120, T0);
        check(drops.sessionGained() == 133, "gains count while the drops are hidden");
        drops.setEnabled(true);

        drops.reset();
        for (int[] total : new int[][] {{ATTACK, 1_120}, {HITPOINTS, 1_160}, {MAGIC, 7}}) {
            drops.experienceChanged(total[0], total[1], T0);
        }
        check(drops.sessionGained() == 133 && drops.recentSkill() != -1, "a reconnect keeps the session count");
        check(drops.drops(T0).isEmpty(), "a reconnect shows no drops");

        drops.resetSessionCount();
        check(drops.sessionGained() == 0 && drops.total() == 2_287, "a reset starts the count from zero, not the total");
        drops.experienceChanged(ATTACK, 1_130, T0);
        check(drops.sessionGained() == 10, "gains after a reset count from it");
        drops.experienceChanged(ATTACK, 1_100, T0);
        check(drops.sessionGained() == -20, "a drained skill counts against the session");

        drops.startSession();
        check(drops.sessionGained() == 0 && drops.total() == 0 && drops.recentSkill() == -1, "a login starts over");
        drops.experienceChanged(ATTACK, 5_000_000, T0);
        check(drops.sessionGained() == 0 && drops.recentSkill() == -1 && drops.drops(T0).isEmpty(),
                "the totals of the next account count as nothing");
    }

    private static void separateSkillsTick() {
        XpDrops drops = withBaselines(false);
        drops.experienceChanged(ATTACK, 1_040, T0);
        drops.experienceChanged(HITPOINTS, 1_013, T0);
        drops.experienceChanged(ATTACK, 1_050, T0);
        List<XpDrops.Drop> shown = drops.drops(T0);
        check(shown.size() == 2, "without grouping each skill of a tick gets its own drop");
        check(shown.get(0).skills == 1 << ATTACK && shown.get(0).amount == 50,
                "a second gain of the same skill in a tick joins that skill's drop");
        check(shown.get(1).skills == 1 << HITPOINTS && shown.get(1).amount == 13, "the hitpoints drop keeps its own amount");
        check(shown.get(1).offset == XpDrops.ROW_HEIGHT, "the second drop of a tick starts one row lower");
    }

    private static void groupWindow() {
        XpDrops drops = withBaselines(true);
        drops.experienceChanged(MAGIC, 1_030, T0);
        // no player update arrived, but the next gain is from another tick
        drops.experienceChanged(MAGIC, 1_060, T0 + 400 * MILLIS);
        check(drops.drops(T0 + 400 * MILLIS).size() == 2, "gains far apart are not merged without a player update");
    }

    private static void motionAndStacking() {
        XpDrops lone = withBaselines(true);
        lone.experienceChanged(STRENGTH, 1_040, T0);
        XpDrops.Drop drop = lone.drops(T0).get(0);
        check(drop.offset == 0, "a drop starts on the start line");
        lone.drops(T0 + 1_000 * MILLIS);
        check(near(drop.offset, -XpDrops.SPEED), "a drop rises " + XpDrops.SPEED + " pixels a second: " + drop.offset);
        long gone = (XpDrops.TRAVEL + XpDrops.ROW_HEIGHT) * 1_000L / XpDrops.SPEED * MILLIS;
        check(lone.drops(T0 + gone - MILLIS).size() == 1, "a drop is kept until it has risen out of sight");
        check(lone.drops(T0 + gone + MILLIS).isEmpty(), "a drop that has risen out of sight is removed");

        XpDrops drops = withBaselines(true);
        drops.experienceChanged(STRENGTH, 1_040, T0);
        drops.tickEnded();
        XpDrops.Drop first = drops.drops(T0 + 100 * MILLIS).get(0);
        check(near(first.offset, -5), "a lone drop rises at the normal speed: " + first.offset);
        // the next tick's drop arrives while the first is still within a row of the start line
        drops.experienceChanged(STRENGTH, 1_080, T0 + 100 * MILLIS);
        drops.tickEnded();
        XpDrops.Drop second = drops.drops(T0 + 100 * MILLIS).get(1);
        check(near(second.offset - first.offset, XpDrops.ROW_HEIGHT), "a drop that would overlap starts one row below");
        drops.drops(T0 + 300 * MILLIS);
        check(near(second.offset - first.offset, XpDrops.ROW_HEIGHT), "stacked drops keep their distance as they rise");
        check(first.offset < -5 - 10 - 1, "drops rise faster while the newest waits below the start line: " + first.offset);
        drops.drops(T0 + 1_000 * MILLIS);
        check(second.offset < 0 && near(second.offset - first.offset, XpDrops.ROW_HEIGHT),
                "the waiting drop reaches the start line, still one row below the first");

        // a later drop starts on the start line once the one above has moved a full row up
        drops.experienceChanged(STRENGTH, 1_120, T0 + 2_000 * MILLIS);
        drops.tickEnded();
        check(drops.drops(T0 + 2_000 * MILLIS).get(2).offset == 0, "with room above, a drop starts on the line");
        check(drops.drops(T0 + 2_300 * MILLIS).size() == 3 && drops.drops(T0 + 2_600 * MILLIS).size() == 2,
                "the first drop is removed after rising out of sight");
        check(drops.drops(T0 + 2_600 * MILLIS + XpDrops.STALE_NANOS + 1).isEmpty(),
                "drops not moved for a long time are cleared");
    }

    /** One drop per skill for four skills every tick, faster than drops rise, must not pile up. */
    private static void backlog() {
        XpDrops drops = withBaselines(false);
        int[] skills = {ATTACK, 1, STRENGTH, HITPOINTS};
        double deepest = 0;
        int most = 0;
        for (int tick = 0; tick < 60; tick++) {
            long now = T0 + tick * 600 * MILLIS;
            for (int skill : skills) drops.experienceChanged(skill, 1_000 + 10 * (tick + 1), now);
            drops.tickEnded();
            List<XpDrops.Drop> shown = drops.drops(now);
            deepest = Math.max(deepest, shown.get(shown.size() - 1).offset);
            most = Math.max(most, shown.size());
        }
        check(deepest < 5 * XpDrops.ROW_HEIGHT, "the newest drop never waits more than five rows down: " + deepest);
        check(most < XpDrops.MAX_DROPS, "a sustained stream never reaches the drop limit: " + most);

        XpDrops burst = withBaselines(false);
        int total = 1_000;
        for (int gain = 1; gain <= XpDrops.MAX_DROPS + 8; gain++) {
            total += gain;
            burst.experienceChanged(ATTACK, total, T0);
            burst.tickEnded();
        }
        List<XpDrops.Drop> kept = burst.drops(T0);
        check(kept.size() == XpDrops.MAX_DROPS, "a burst keeps " + XpDrops.MAX_DROPS + " drops: " + kept.size());
        check(kept.get(0).amount == 9 && kept.get(kept.size() - 1).amount == XpDrops.MAX_DROPS + 8,
                "a burst beyond the limit drops the oldest");
    }

    private static void hiddenDrops() {
        XpDrops drops = new XpDrops(25, false, true);
        drops.experienceChanged(ATTACK, 1_000, T0);
        drops.experienceChanged(ATTACK, 5_000, T0);
        check(drops.drops(T0).isEmpty(), "hidden drops make no drop");
        drops.tickEnded();
        drops.setEnabled(true);
        drops.experienceChanged(ATTACK, 5_010, T0 + 600 * MILLIS);
        List<XpDrops.Drop> shown = drops.drops(T0 + 600 * MILLIS);
        check(shown.size() == 1 && shown.get(0).amount == 10,
                "totals are tracked while hidden, so turning drops on shows only new gains");
        drops.setEnabled(false);
        check(drops.drops(T0 + 600 * MILLIS).isEmpty(), "hiding drops clears those shown");
    }

    private static void formatting() {
        check(XpDrops.format(0).equals("0"), "zero");
        check(XpDrops.format(999).equals("999"), "three digits have no comma");
        check(XpDrops.format(1_000).equals("1,000"), "thousands get a comma");
        check(XpDrops.format(1_234_567).equals("1,234,567"), "millions get two commas");
        check(XpDrops.format(4_200_000_000L).equals("4,200,000,000"), "sums beyond an int are formatted");
    }

    private static void drawing() throws Exception {
        XpDrops drops = withBaselines(true);
        drops.experienceChanged(ATTACK, 1_040, T0);
        drops.experienceChanged(HITPOINTS, 1_013, T0);
        int[] pixels = canvas();
        JagFont font = blockFont();
        int right = 190, top = 10;
        drops.draw(font, XpDropsTest::icon, right, top, T0);
        int rowTop = top + XpDrops.TRAVEL;

        int[] text = bounds(pixels, TEXT);
        check(text[2] < right && text[2] >= right - 3, "the amount ends at the right edge: " + Arrays.toString(text));
        check(text[1] == rowTop + 8 && text[3] == rowTop + 14, "the digits are centred in the row: " + Arrays.toString(text));
        int[] hitpoints = bounds(pixels, HITPOINTS_ICON);
        int[] attack = bounds(pixels, ATTACK_ICON);
        check(hitpoints[2] == text[0] - XpDrops.AMOUNT_GAP - 1, "the last icon sits just left of the amount");
        check(attack[2] == hitpoints[0] - XpDrops.ICON_GAP - 1, "icons are in skill order, left to right");
        check(attack[1] == rowTop + (XpDrops.ROW_HEIGHT - 18) / 2 && attack[3] == attack[1] + 17,
                "an icon's visible pixels are centred in the row whatever its offsets in its box");
        check(attack[2] - attack[0] == 19, "an icon is drawn at its own size");
        for (int y = 0; y < top; y++)
            for (int x = 0; x < 200; x++)
                check(pixels[y * 200 + x] == BACKGROUND, "nothing is drawn above the area");

        drops.setEnabled(false);
        pixels = canvas();
        drops.draw(font, XpDropsTest::icon, right, top, T0);
        check(bounds(pixels, TEXT) == null, "hidden drops draw nothing");
    }

    private static void clipping() throws Exception {
        XpDrops drops = withBaselines(true);
        drops.experienceChanged(ATTACK, 1_040, T0);
        JagFont font = blockFont();
        int top = 30;
        // risen 110 pixels: 10 past the top, so its upper part is hidden
        long now = T0 + 110 * 1_000L / XpDrops.SPEED * MILLIS;
        int[] pixels = canvas();
        Drawable.startY = 5;
        drops.draw(font, XpDropsTest::icon, 190, top, now);
        check(Drawable.startY == 5, "the clip is put back after drawing");
        int[] attack = bounds(pixels, ATTACK_ICON);
        check(attack != null && attack[1] == top, "a drop slides out of sight at the top: " + Arrays.toString(attack));
        for (int y = 0; y < top; y++)
            for (int x = 0; x < 200; x++)
                check(pixels[y * 200 + x] == BACKGROUND, "a rising drop is cut at the top of its area");

        pixels = canvas();
        long gone = (XpDrops.TRAVEL + XpDrops.ROW_HEIGHT) * 1_000L / XpDrops.SPEED * MILLIS;
        drops.draw(font, XpDropsTest::icon, 190, top, T0 + gone);
        check(bounds(pixels, TEXT) == null && bounds(pixels, ATTACK_ICON) == null, "a finished drop draws nothing");
    }

    /** Through the interface raster of a scaled resizable client, drops are scaled and still clipped at the top. */
    private static void scaledDrawing() throws Exception {
        GameCanvasSize size = new GameCanvasSize(300, 300, 200, 200);
        InterfaceRaster raster = new InterfaceRaster(size);
        JagFont font = blockFont();
        int right = 190, top = 10;
        for (int risen : new int[] {0, 110}) {
            XpDrops drops = withBaselines(true);
            drops.experienceChanged(ATTACK, 1_040, T0);
            int[] pixels = new int[300 * 300];
            Arrays.fill(pixels, BACKGROUND);
            raster.bind(pixels);
            int clipTop = Drawable.startY;
            drops.draw(font, XpDropsTest::icon, right, top, T0 + risen * 1_000L / XpDrops.SPEED * MILLIS);
            check(Drawable.startY == clipTop, "the clip is put back after a scaled draw");
            int rowTop = top + XpDrops.TRAVEL - risen;
            int changed = 0;
            for (int y = 0; y < 300; y++) {
                for (int x = 0; x < 300; x++) {
                    if (pixels[y * 300 + x] == BACKGROUND) continue;
                    changed++;
                    check(y >= size.displayY(top), "nothing scaled is drawn above the area, row " + y);
                    check(y >= size.displayY(rowTop) - 1 && y <= size.displayY(rowTop + XpDrops.ROW_HEIGHT) + 1,
                            "a scaled drop stays in its scaled row, row " + y);
                    check(x <= size.displayX(right) + 1, "a scaled drop ends at the scaled right edge, column " + x);
                }
            }
            check(changed > 0, "a scaled drop is drawn after rising " + risen + " pixels");
        }
        Drawable.putPixels(1, 1, new int[1]);
    }

    private static void settings(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings defaults = ClientSettings.load();
        check(defaults.xpDrops && defaults.groupXpDrops, "drops are on and grouped when the file has no setting");
        defaults.xpDrops = false;
        defaults.groupXpDrops = false;
        defaults.save();
        java.util.Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("false".equals(saved.getProperty("xpDrops")) && "false".equals(saved.getProperty("groupXpDrops")),
                "both settings are written to client.properties");
        ClientSettings loaded = ClientSettings.load();
        check(!loaded.xpDrops && !loaded.groupXpDrops, "both settings are read back");
        loaded.xpDrops = true;
        loaded.groupXpDrops = true;
        loaded.save();

        check(defaults.xpDropsPosition == XpDrops.RIGHT && defaults.xpDropsSize == 1 && defaults.xpDropsSpeed == 1
                        && defaults.xpDropsColour == 0 && defaults.xpDropsIcons,
                "the setup defaults are right, medium, normal speed, white and with icons");
        XpDrops original = client.newXpDrops(defaults);
        check(original.position() == XpDrops.RIGHT && original.speed() == XpDrops.SPEED
                        && original.colour() == XpDrops.COLOUR && original.icons(),
                "the default setup draws the drops as before the setup existed");
        check(XpDrops.SPEEDS.length == OptionsPages.XP_DROP_SPEEDS.length
                        && XpDrops.COLOURS.length == OptionsPages.XP_DROP_COLOURS.length
                        && XpDrops.COLOURS.length == luna.ClientConfiguration.XP_DROP_COLOURS,
                "every speed and colour has a name and a valid saved index");
        check(XpDrops.speed(-1) == XpDrops.SPEEDS[0] && XpDrops.speed(9) == XpDrops.SPEEDS[2]
                && XpDrops.colour(99) == XpDrops.COLOUR, "out of range choices fall back");

        loaded.xpDropsPosition = XpDrops.LEFT;
        loaded.xpDropsSize = 2;
        loaded.xpDropsSpeed = 0;
        loaded.xpDropsColour = 3;
        loaded.xpDropsIcons = false;
        loaded.save();
        saved = ClientConfigurationFixture.read(fixture.path());
        check("2".equals(saved.getProperty("xpDropsPosition")) && "2".equals(saved.getProperty("xpDropsSize"))
                        && "0".equals(saved.getProperty("xpDropsSpeed")) && "3".equals(saved.getProperty("xpDropsColour"))
                        && "false".equals(saved.getProperty("xpDropsIcons")),
                "the setup is written to client.properties");
        ClientSettings reloaded = ClientSettings.load();
        XpDrops chosen = client.newXpDrops(reloaded);
        check(chosen.position() == XpDrops.LEFT && chosen.speed() == XpDrops.SPEEDS[0]
                        && chosen.colour() == XpDrops.COLOURS[3] && !chosen.icons() && reloaded.xpDropsSize == 2,
                "the setup is read back and applied");
        reloaded.xpDropsPosition = XpDrops.RIGHT;
        reloaded.xpDropsSize = 1;
        reloaded.xpDropsSpeed = 1;
        reloaded.xpDropsColour = 0;
        reloaded.xpDropsIcons = true;
        reloaded.save();
    }

    /** Centred drops are centred on the anchor and left drops start at it, icons included. */
    private static void positions() throws Exception {
        JagFont font = blockFont();
        int anchor = 100, top = 10;
        for (int position : new int[] {XpDrops.CENTRE, XpDrops.LEFT}) {
            XpDrops drops = withBaselines(true);
            drops.setPosition(position);
            drops.experienceChanged(ATTACK, 1_040, T0);
            drops.experienceChanged(HITPOINTS, 1_013, T0);
            int[] pixels = canvas();
            drops.draw(font, XpDropsTest::icon, anchor, top, T0);
            int[] text = bounds(pixels, TEXT), attack = bounds(pixels, ATTACK_ICON);
            int width = drops.width(font, XpDropsTest::icon, drops.drops(T0).get(0));
            // the block digits leave one empty column after the last digit
            int left = attack[0], right = text[2] + 1;
            check(right - left + 1 == width, "a drop is as wide as its amount and icons: " + width);
            if (position == XpDrops.LEFT) {
                check(left == anchor, "left drops start at the anchor: " + left);
            } else {
                check(Math.abs((left + right + 1) / 2.0 - anchor) <= 1, "centred drops sit on the anchor: " + left + "-" + right);
            }
        }
        XpDrops drops = withBaselines(true);
        drops.setPosition(7);
        check(drops.position() == XpDrops.RIGHT, "an unknown position draws on the right");
    }

    private static void speedColourAndIcons() throws Exception {
        XpDrops drops = withBaselines(true);
        drops.setSpeed(XpDrops.SPEEDS[2]);
        drops.experienceChanged(ATTACK, 1_040, T0);
        XpDrops.Drop drop = drops.drops(T0 + 1_000 * MILLIS).get(0);
        check(near(drop.offset, -XpDrops.SPEEDS[2]), "a fast drop rises " + XpDrops.SPEEDS[2] + " pixels a second");

        drops = withBaselines(true);
        drops.setColour(XpDrops.COLOURS[1]);
        drops.setIcons(false);
        drops.experienceChanged(ATTACK, 1_040, T0);
        int[] pixels = canvas();
        drops.draw(blockFont(), XpDropsTest::icon, 190, 10, T0);
        check(bounds(pixels, TEXT) == null, "a coloured drop has no white text");
        int[] text = bounds(pixels, XpDrops.COLOURS[1]);
        check(text != null && text[2] < 190 && text[2] >= 187, "a coloured drop still ends at the right edge");
        check(bounds(pixels, ATTACK_ICON) == null, "without icons only the amount is drawn");
        check(drops.width(blockFont(), XpDropsTest::icon, drops.drops(T0).get(0)) == text[2] - text[0] + 2,
                "without icons a drop is as wide as its amount");
    }

    private static void placement() throws Exception {
        client game = allocateClient();
        game.layout = ClientLayout.create(false, 765, 503, true);
        int right = game.xpDropsRight();
        check(right == game.layout.viewport.width - 8, "fixed drops end 8 pixels inside the game view: " + right);
        int lowest = 4 + XpDrops.TRAVEL + 4 * XpDrops.ROW_HEIGHT;
        check(lowest < game.layout.viewport.height, "four stacked fixed drops stay in the game view");

        for (boolean orbs : new boolean[] {false, true}) {
            for (int[] size : new int[][] {{765, 503}, {1257, 681}, {1920, 1080}}) {
                ClientLayout layout = ClientLayout.create(true, size[0], size[1], orbs);
                game.layout = layout;
                int edge = game.xpDropsRight();
                check(edge < layout.minimap.x, "resizable drops stay left of the minimap");
                check(edge + 8 <= layout.xpButton.x, "resizable drops stay left of the XP drops button");
                check(edge == layout.orbs.x - 8, "resizable drops sit right beside the orbs or the button: " + edge);
                if (orbs) {
                    check(edge == layout.minimap.x + StatusOrbs.BOUNDS.x - 8,
                            "with the orbs shown the drops sit where they did before the button existed");
                }
                check(4 + XpDrops.TRAVEL + XpDrops.ROW_HEIGHT < layout.inventoryBlock.y,
                        "a new resizable drop starts above the inventory");
            }
        }

        Field drops = client.class.getDeclaredField("xpDrops");
        drops.setAccessible(true);
        XpDrops positioned = new XpDrops(25, true, true);
        drops.set(game, positioned);
        for (boolean resizable : new boolean[] {false, true}) {
            game.layout = ClientLayout.create(resizable, resizable ? 1257 : 765, resizable ? 681 : 503, false);
            check(game.xpDropsAnchor() == game.xpDropsRight(), "right drops line up beside the minimap");
            positioned.setPosition(XpDrops.CENTRE);
            check(game.xpDropsAnchor() == game.layout.viewport.width / 2, "centred drops line up in the game view");
            positioned.setPosition(XpDrops.LEFT);
            check(game.xpDropsAnchor() == 8, "left drops start 8 pixels inside the game view");
            positioned.setPosition(XpDrops.RIGHT);
        }

        JagFont small = blockFont(), medium = blockFont(), large = blockFont();
        game.font_p11_full = small;
        game.loginScreenFont = medium;
        game.font_q9_full = large;
        ClientSettings previous = client.settings;
        try {
            client.settings = new ClientSettings();
            check(game.xpDropsFont() == medium, "drops keep the bold font by default");
            client.settings.xpDropsSize = 0;
            check(game.xpDropsFont() == small, "small drops use the small font");
            client.settings.xpDropsSize = 2;
            check(game.xpDropsFont() == large, "large drops use the large font");
        } finally {
            client.settings = previous;
        }
    }

    /** With the bootstrap cache present, every skill id the server uses has a 25x25 icon from the media archive. */
    private static void cacheIcons() throws Exception {
        // fixtures run in build/client-test-work, two folders below the repository
        Path cache = Path.of("..", "..", "data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.dat"))) cache = Path.of("data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.dat"))) {
            System.out.println("XpDropsTest: no data/bootstrap cache, skipped the cache icon check");
            return;
        }
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            Archive media = new Archive(store.get(4));
            RgbSprite[] icons = XpDrops.loadIcons(media, 25);
            for (int skill = 0; skill <= 20; skill++) {
                check(icons[skill] != null, "skill " + skill + " has an icon");
                check(icons[skill].width_1494 == 25 && icons[skill].height_1495 == 25, "skill icons are 25x25 boxes");
                check(icons[skill].width_1490 > 0 && icons[skill].height_1491 > 0, "skill icons have pixels");
                for (int other = 0; other < skill; other++)
                    check(!Arrays.equals(icons[skill].pixels_1489, icons[other].pixels_1489),
                            "skills " + other + " and " + skill + " have different icons");
            }
            for (int skill = 21; skill < 25; skill++) check(icons[skill] == null, "unused skill " + skill + " has no icon");

            // the skills tab draws each icon just left of the level text whose script reads that skill
            JagInterface.unpack(-845, new JagFont[4], new Archive(store.get(3)), media);
            List<int[]> sprites = new java.util.ArrayList<>();
            List<int[]> levels = new java.util.ArrayList<>();
            List<RgbSprite> spriteImages = new java.util.ArrayList<>();
            collectSkillsTab(JagInterface.forId(3917), 0, 0, sprites, spriteImages, levels);
            boolean[] matched = new boolean[21];
            for (int[] level : levels) {
                int best = -1;
                for (int candidate = 0; candidate < sprites.size(); candidate++) {
                    int[] sprite = sprites.get(candidate);
                    if (Math.abs(sprite[1] - level[1]) <= 8 && sprite[0] < level[0]
                            && (best == -1 || sprite[0] > sprites.get(best)[0])) best = candidate;
                }
                int skill = level[2];
                check(best != -1, "the skills tab has an icon left of skill " + skill);
                check(Arrays.equals(spriteImages.get(best).pixels_1489, icons[skill].pixels_1489),
                        "skill " + skill + " uses the icon the skills tab shows for it");
                matched[skill] = true;
            }
            for (int skill = 0; skill <= 20; skill++) check(matched[skill], "the skills tab shows skill " + skill);
        }
    }

    /** Sprite children (x, y) and level texts (x, y, skill) of the skills tab, in tab coordinates. */
    private static void collectSkillsTab(JagInterface parent, int x, int y, List<int[]> sprites,
                                         List<RgbSprite> spriteImages, List<int[]> levels) {
        if (parent.type == 5 && parent.aClass50_Sub1_Sub1_Sub1_212 != null
                && parent.aClass50_Sub1_Sub1_Sub1_212.archiveName.startsWith("staticons")) {
            sprites.add(new int[] {x, y});
            spriteImages.add(parent.aClass50_Sub1_Sub1_Sub1_212);
        }
        if (parent.type == 4 && parent.anIntArrayArray234 != null && parent.anIntArrayArray234[0].length > 1
                && parent.anIntArrayArray234[0][0] == 1) {
            levels.add(new int[] {x, y, parent.anIntArrayArray234[0][1]});
        }
        if (parent.type == 0 && parent.anIntArray258 != null) {
            for (int child = 0; child < parent.anIntArray258.length; child++) {
                collectSkillsTab(JagInterface.forId(parent.anIntArray258[child]), x + parent.anIntArray232[child],
                        y + parent.anIntArray276[child], sprites, spriteImages, levels);
            }
        }
    }

    private static boolean near(double value, double expected) {
        return Math.abs(value - expected) < 1e-6;
    }

    private static XpDrops withBaselines(boolean grouped) {
        XpDrops drops = new XpDrops(25, true, grouped);
        for (int skill = 0; skill < 25; skill++) drops.experienceChanged(skill, 1_000, T0 - 1_000 * MILLIS);
        return drops;
    }

    private static int[] canvas() {
        int[] pixels = new int[200 * 200];
        Arrays.fill(pixels, BACKGROUND);
        Drawable.putPixels(200, 200, pixels);
        return pixels;
    }

    /** The smallest rectangle (left, top, right, bottom, inclusive) holding a colour, or null when none is drawn. */
    private static int[] bounds(int[] pixels, int colour) {
        int[] bounds = null;
        for (int y = 0; y < 200; y++) {
            for (int x = 0; x < 200; x++) {
                if (pixels[y * 200 + x] != colour) continue;
                if (bounds == null) bounds = new int[] {x, y, x, y};
                bounds[0] = Math.min(bounds[0], x);
                bounds[1] = Math.min(bounds[1], y);
                bounds[2] = Math.max(bounds[2], x);
                bounds[3] = Math.max(bounds[3], y);
            }
        }
        return bounds;
    }

    /** A 20x18 icon offset by (2, 3) inside a 25x25 box, like the 377 skill icons. */
    private static RgbSprite icon(int skill) {
        if (skill != ATTACK && skill != HITPOINTS) return null;
        RgbSprite sprite = new RgbSprite(20, 18);
        Arrays.fill(sprite.pixels_1489, skill == ATTACK ? ATTACK_ICON : HITPOINTS_ICON);
        sprite.width_1494 = sprite.height_1495 = 25;
        sprite.attrib_492 = 2;
        sprite.attrib_1493 = 3;
        return sprite;
    }

    /** A font whose digits are solid 4x7 blocks three rows below the top of a ten row cell. */
    private static JagFont blockFont() throws Exception {
        JagFont font = (JagFont) unsafe().allocateInstance(JagFont.class);
        font.glyphData = new byte[256][];
        font.glyphWidth = new int[256];
        font.glyphHeight = new int[256];
        font.glyphAttribute1_1503 = new int[256];
        font.glyphAttribute2_1504 = new int[256];
        font.anIntArray1505 = new int[256];
        for (int c = 0; c < 256; c++) {
            boolean digit = c >= '0' && c <= '9';
            int width = digit ? 4 : c == ',' ? 1 : 0, height = digit ? 7 : c == ',' ? 2 : 0;
            font.glyphWidth[c] = width;
            font.glyphHeight[c] = height;
            font.glyphAttribute2_1504[c] = c == ',' ? 9 : 3;
            font.glyphData[c] = new byte[width * height];
            Arrays.fill(font.glyphData[c], (byte) 1);
            font.anIntArray1505[c] = width + 1;
        }
        font.anInt1506 = 10;
        return font;
    }

    private static client allocateClient() throws Exception {
        return (client) unsafe().allocateInstance(client.class);
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
