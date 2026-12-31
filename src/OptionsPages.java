import luna.ClientConfiguration;
import luna.TabKeybinds;

import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/**
 * The pages of the settings panel and what each row changes.
 * <p>
 * Rows that the server owns (brightness, volumes, mouse buttons, chat effects, split private chat and accept aid) click
 * the same buttons as the options tab interface they replace, and read the varps the server sends back, so the server
 * stays the source of truth. Vial smash works the same way with buttons of its own. Every other row is a client setting saved in {@code client.properties}.
 */
final class OptionsPages {
    /** Varps of the options tab settings, and the button that sets each of their values. */
    static final int BRIGHTNESS_VARP = 166, MUSIC_VARP = 168, EFFECTS_VARP = 169, MOUSE_BUTTONS_VARP = 170,
            CHAT_EFFECTS_VARP = 171, SPLIT_CHAT_VARP = 287, ACCEPT_AID_VARP = 427, VIAL_SMASH_VARP = 717;
    /** Dark, normal, bright and very bright, two button ids apart. */
    static final int FIRST_BRIGHTNESS_BUTTON = 906;
    /** From off (volume value 4) to full (value 0). */
    static final int FIRST_MUSIC_BUTTON = 930, FIRST_EFFECTS_BUTTON = 941;
    static final int ONE_MOUSE_BUTTON = 914, TWO_MOUSE_BUTTONS = 913;
    static final int CHAT_EFFECTS_ON = 915, CHAT_EFFECTS_OFF = 916;
    static final int SPLIT_CHAT_ON = 957, SPLIT_CHAT_OFF = 958;
    static final int ACCEPT_AID_ON = 12464, ACCEPT_AID_OFF = 12465;
    /** Virtual buttons, which the server knows as those of {@code VialSmash}. */
    static final int VIAL_SMASH_OFF = 20070, VIAL_SMASH_ON = 20071;

    static final String[] BRIGHTNESS = {"Dark", "Normal", "Bright", "Very bright"};
    static final String[] VOLUME = {"Off", "Low", "Medium", "High", "Full"};
    static final String[] LAYOUTS = {"Fixed", "Resizable"};
    static final int[] SCALES = {100, 125, 150};
    static final int[] FRAME_LIMITS = {20, 30, 50, 60, 75, 90, 120, 144, 165, 240, 1000};
    /** The original resizable draw distance, which the draw distance setting adds up to 27 tiles to. */
    static final int BASE_DRAW_DISTANCE = 25, MAX_EXTRA_DRAW_DISTANCE = 27;
    /** The tabs that can have a key, in tab order; tab 7 has no icon and is left out. */
    static final int[] KEYBIND_TABS = {0, 1, 2, 3, 4, 5, 6, 8, 9, 10, 11, 12, 13};
    /** The title of the XP drops page, which the XP drops button's Setup option opens. */
    static final String XP_DROPS = "XP drops";
    /** The title of the page of the GPU renderer, which a button on the Display page opens. */
    static final String GPU = "GPU";
    /** The title of the page of the sky and fog behind the far draw distance, which a button on the GPU page opens. */
    static final String SKY = "Sky and fog";
    /** The sky colours to choose from, and their names. The name after the last one stands for any other colour. */
    static final int[] SKY_COLOURS = {0x000000, 0x87b4dc, 0xc8dceb, 0x8c9196, 0xc8825a, 0x141c30};
    static final String[] SKY_NAMES = {"Black", "Day", "Pale", "Overcast", "Dusk", "Night", "Custom"};
    /** The title of the page of the colour of marked NPCs, which a button on the Overlays page opens. */
    static final String NPC_COLOUR = "NPC colour";
    /** The colours to choose from for marked NPCs, and their names, with one more name for any other colour. */
    static final int[] NPC_COLOURS = {0xffff00, 0xff981f, 0xff0000, 0xff00ff, 0x9040ff, 0x0060ff, 0x00ffff, 0x00ff00,
            0xffffff};
    static final String[] NPC_COLOUR_NAMES = {"Yellow", "Orange", "Red", "Pink", "Purple", "Blue", "Cyan", "Green",
            "White", "Custom"};
    /** The steps of a slider for one channel of a colour, as many as a slider can have. */
    static final int CHANNEL_STEPS = OptionsPanel.PARTS;
    /** The values of the XP drops page's choices, in the order of the settings they set. */
    static final String[] XP_DROP_POSITIONS = {"Right", "Centre", "Left"};
    static final String[] XP_DROP_SIZES = {"Small", "Medium", "Large"};
    static final String[] XP_DROP_SPEEDS = {"Slow", "Normal", "Fast"};
    static final String[] MAX_HITSPLATS = {"Off", "10+", "Always"};
    static final String[] XP_COUNTERS = {"Off", "Total", "Session", "Recent"};
    static final String[] XP_DROP_COLOURS = {"White", "Yellow", "Orange", "Red", "Pink", "Purple", "Blue", "Cyan",
            "Green"};

    private OptionsPages() {
    }

    static OptionsPanel build(client game) {
        OptionsPanel.Page home = new OptionsPanel.Page("Settings");
        OptionsPanel panel = new OptionsPanel(home);
        OptionsPanel.Page display = new OptionsPanel.Page("Display");
        OptionsPanel.Page interfaces = new OptionsPanel.Page("Interfaces");
        OptionsPanel.Page audio = new OptionsPanel.Page("Audio");
        OptionsPanel.Page chat = new OptionsPanel.Page("Chat");
        OptionsPanel.Page controls = new OptionsPanel.Page("Controls");
        OptionsPanel.Page keybinds = new OptionsPanel.Page("Keybinds");
        OptionsPanel.Page overlays = new OptionsPanel.Page("Overlays");
        OptionsPanel.Page xpDrops = new OptionsPanel.Page(XP_DROPS);
        OptionsPanel.Page gpu = new OptionsPanel.Page(GPU);
        OptionsPanel.Page sky = new OptionsPanel.Page(SKY);
        OptionsPanel.Page groundItems = new OptionsPanel.Page("Ground items");
        OptionsPanel.Page npcColour = new OptionsPanel.Page(NPC_COLOUR);
        OptionsPanel.Page gameplay = new OptionsPanel.Page("Game");

        brightness(home, game);
        musicVolume(home, game);
        effectsVolume(home, game);
        layout(home, game);
        home.buttons(panel.link("Display", display), panel.link("Interfaces", interfaces))
                .buttons(panel.link("Audio", audio), panel.link("Chat", chat))
                .buttons(panel.link("Controls", controls), panel.link("Keybinds", keybinds))
                .buttons(panel.link("Overlays", overlays), panel.link("Game", gameplay));

        layout(display, game);
        if (JagApplet.WINDOW_MODES)
            display.choice("Window mode", WindowMode.NAMES, () -> client.settings.windowMode, game::setWindowMode);
        display.choice("UI scaling", names(SCALES, "%"), () -> indexOf(SCALES, game.resizableScale()),
                        index -> game.setResizableScale(SCALES[index]))
                .buttons(new OptionsPanel.Button("Reset window size", "Reset @gre@window size",
                        game::resetWindowSize));
        brightness(display, game);
        display.toggle("Hide roofs", () -> client.settings.hideRoofs, game::setHideRoofs)
                .slider("Draw distance", drawDistances(), SceneGraph::getResizableDrawDistanceIncrease,
                        game::setDrawDistance)
                .choice("Frame limit", names(FRAME_LIMITS, " FPS"), () -> floorIndex(FRAME_LIMITS, client.frameLimit()),
                        index -> game.setFrameLimit(FRAME_LIMITS[index]))
                .toggle("Show FPS", () -> client.fps, game::setShowFps)
                .choice("Supersampling", supersampling(), () -> SceneSupersampler.factor() - 1,
                        index -> game.setSupersampling(index + 1))
                .choice("Render threads", renderThreads(),
                        () -> client.autoRenderThreads() ? 0 : Math.max(1, ParallelRasterizer.getThreadCount()),
                        index -> game.setRenderThreads(index == 0 ? -1 : index))
                .buttons(panel.link("GPU renderer", gpu));

        gpu.toggle("GPU renderer", () -> client.settings.gpuRenderer, game::setGpuRenderer)
                .choice("Anti aliasing", antiAliasing(),
                        () -> ClientConfiguration.ANTI_ALIASING_SAMPLES.indexOf(client.settings.antiAliasing),
                        index -> game.setAntiAliasing(ClientConfiguration.ANTI_ALIASING_SAMPLES.get(index)))
                .toggle("Remove color banding", () -> client.settings.removeColorBanding,
                        game::setRemoveColorBanding)
                .toggle("Detailed water", () -> client.settings.detailedWater, game::setDetailedWater)
                .slider("Far draw distance", farDrawDistances(), () -> farStep(client.settings.farDrawDistance),
                        step -> game.setFarDrawDistance(farDistance(step)))
                .buttons(panel.link(SKY, sky))
                .text(OptionsPages::gpuStatus)
                .text(() -> "Supersampling and Render threads do not change the world while the GPU renderer is on.")
                .text(() -> "With a far draw distance the classic scene uses 25 tiles, and the Display page's draw "
                        + "distance waits until it is Off.");

        colour(sky, "Sky colour", SKY_COLOURS, SKY_NAMES, () -> client.settings.skyColour, game::setSkyColour);
        sky.slider("Fog depth", fogDepths(), () -> client.settings.fogDepth, game::setFogDepth)
                .text(() -> "The sky shows above ground while the far draw distance is on.");

        interfaces.toggle("Status orbs", () -> client.settings.statusOrbs, game::setStatusOrbs)
                .toggle("Transparent chatbox", () -> client.settings.transparentChatbox, game::setTransparentChatbox)
                .toggle("Click through chatbox", () -> client.settings.clickThroughChatbox,
                        game::setClickThroughChatbox)
                .toggle("Chatbox shadow", () -> client.settings.chatboxShadow, game::setChatboxShadow)
                .toggle("Transparent side panel", () -> client.settings.transparentSidePanel,
                        game::setTransparentSidePanel)
                .toggle("XP drops", () -> client.settings.xpDrops, game::setXpDrops)
                .buttons(panel.link("XP drop setup", xpDrops))
                .toggle("Skill XP tooltips", () -> client.settings.skillTooltips, game::setSkillTooltips)
                .toggle("Tinted hitsplats", () -> client.settings.tintedHitsplats, game::setTintedHitsplats)
                .choice("Max hit splat", MAX_HITSPLATS, () -> client.settings.maxHitsplats, game::setMaxHitsplats)
                .toggle("Newer sprites", () -> client.settings.modernSprites, game::setModernSprites)
                .toggle("Newer models", () -> client.settings.modernModels, game::setModernModels);

        overlays.toggle("True tile", () -> client.settings.trueTile, game::setTrueTile)
                .toggle("Tile marks", () -> client.settings.tileMarks, game::setTileMarks)
                .toggle("Object marks", () -> client.settings.objectMarks, game::setObjectMarks)
                .toggle("NPC area", () -> client.settings.npcArea, game::setNpcArea)
                .toggle("NPC south west tile", () -> client.settings.npcSouthWestTile, game::setNpcSouthWestTile)
                .toggle("NPC outline", () -> client.settings.npcOutline, game::setNpcOutline)
                .toggle("Target health", () -> client.settings.targetHealth, game::setTargetHealth)
                .text(() -> "Hold Shift and right click an NPC, an object or the ground to mark it. The NPC rows are "
                        + "about marked NPCs.")
                .buttons(panel.link(NPC_COLOUR, npcColour), panel.link("Ground items", groundItems));
        groundItemRows(groundItems, game);

        colour(npcColour, "Colour", NPC_COLOURS, NPC_COLOUR_NAMES, () -> client.settings.npcColour, game::setNpcColour);
        npcColour.text(() -> "The colour of the area, the south west tile and the outline of marked NPCs.");

        gameplay.toggle("Vial smash", () -> game.localVarps[VIAL_SMASH_VARP] == 1,
                        on -> game.clickOptionsButton(on ? VIAL_SMASH_ON : VIAL_SMASH_OFF, VIAL_SMASH_VARP, on ? 1 : 0,
                                null))
                .text(() -> "Vial smash leaves no empty vial in your inventory when you finish a potion.");

        xpDrops.toggle("Show XP drops", () -> client.settings.xpDrops, game::setXpDrops)
                .toggle("Group XP drops", () -> client.settings.groupXpDrops, game::setGroupXpDrops)
                .choice("Position", XP_DROP_POSITIONS, () -> client.settings.xpDropsPosition, game::setXpDropsPosition)
                .choice("Text size", XP_DROP_SIZES, () -> client.settings.xpDropsSize, game::setXpDropsSize)
                .choice("Speed", XP_DROP_SPEEDS, () -> client.settings.xpDropsSpeed, game::setXpDropsSpeed)
                .choice("Colour", XP_DROP_COLOURS, () -> client.settings.xpDropsColour, game::setXpDropsColour)
                .toggle("Skill icons", () -> client.settings.xpDropsIcons, game::setXpDropsIcons)
                .choice("XP counter", XP_COUNTERS, () -> client.settings.xpCounter, game::setXpCounter)
                .toggle("Progress bar", () -> client.settings.xpProgressBar, game::setXpProgressBar)
                .buttons(new OptionsPanel.Button("Reset session XP", "Reset @gre@session XP",
                        () -> game.xpDrops.resetSessionCount()))
                .text(() -> "Recent and the progress bar show the skill you trained last. Hiding the XP drops hides "
                        + "both.");

        musicVolume(audio, game);
        effectsVolume(audio, game);
        audio.toggle("Title screen music", game::titleMusic, game::setTitleMusic);

        chat.toggle("Chat effects", () -> game.localVarps[CHAT_EFFECTS_VARP] == 0,
                        on -> game.clickOptionsButton(on ? CHAT_EFFECTS_ON : CHAT_EFFECTS_OFF, CHAT_EFFECTS_VARP,
                                on ? 0 : 1, "chatEffects"))
                .toggle("Split private chat", () -> game.localVarps[SPLIT_CHAT_VARP] == 1,
                        on -> game.clickOptionsButton(on ? SPLIT_CHAT_ON : SPLIT_CHAT_OFF, SPLIT_CHAT_VARP,
                                on ? 1 : 0, "splitPrivateChat"))
                .toggle("Colored messages", () -> client.settings.coloredGameMessages, game::setColoredGameMessages);

        controls.toggle("One mouse button", () -> game.localVarps[MOUSE_BUTTONS_VARP] == 1,
                        on -> game.clickOptionsButton(on ? ONE_MOUSE_BUTTON : TWO_MOUSE_BUTTONS, MOUSE_BUTTONS_VARP,
                                on ? 1 : 0, "mouseButtons"))
                .choice("Player attack", AttackOptions.NAMES, () -> client.settings.playerAttackOptions,
                        game::setPlayerAttackOptions)
                .choice("NPC attack", AttackOptions.NAMES, () -> client.settings.npcAttackOptions,
                        game::setNpcAttackOptions)
                .toggle("Middle mouse camera", () -> client.settings.middleMouseCamera, game::setMiddleMouseCamera)
                .toggle("Shift click drop", () -> client.settings.shiftClickDrop, game::setShiftClickDrop)
                .toggle("Esc closes interfaces", () -> client.settings.escClosesInterface,
                        game::setEscClosesInterface)
                .toggle("Accept aid", () -> game.localVarps[ACCEPT_AID_VARP] == 1,
                        on -> game.clickOptionsButton(on ? ACCEPT_AID_ON : ACCEPT_AID_OFF, ACCEPT_AID_VARP,
                                on ? 1 : 0, null));

        for (int tab : KEYBIND_TABS) {
            keybinds.key(TabKeybinds.tabName(tab), () -> TabKeybinds.keyName(client.settings.tabKeybinds.keyOf(tab)),
                    key -> game.bindTabKey(tab, key));
        }
        keybinds.toggle("Keys close side panel", () -> client.settings.sidePanelHotkeyCloses,
                        game::setSidePanelHotkeyCloses)
                .toggle("Shift click walk here", () -> client.settings.shiftClickWalk, game::setShiftClickWalk)
                .buttons(new OptionsPanel.Button("Restore defaults", "Restore @gre@default keys", game::resetTabKeys));
        return panel;
    }

    /** Brightness varp values run from 1 (dark) to 4 (very bright). */
    private static void brightness(OptionsPanel.Page page, client game) {
        page.slider("Brightness", BRIGHTNESS, () -> brightness(game) - 1,
                step -> game.clickOptionsButton(FIRST_BRIGHTNESS_BUTTON + step * 2, BRIGHTNESS_VARP, step + 1,
                        "brightness"));
    }

    /**
     * The brightness on screen. The server sends a new account's brightness varp as 0, which the client does not apply,
     * so the screen keeps the last brightness it applied, or before any the saved default the client started with.
     */
    static int brightness(client game) {
        int value = game.localVarps[BRIGHTNESS_VARP];
        if (value >= 1 && value <= 4) return value;
        if (game.appliedBrightness >= 1 && game.appliedBrightness <= 4) return game.appliedBrightness;
        return ClientConfiguration.get().integer("brightness", 1, 4);
    }

    /** Volume varp values run from 4 (off) to 0 (full), so the slider runs the other way. */
    private static void musicVolume(OptionsPanel.Page page, client game) {
        page.slider("Music volume", VOLUME, () -> 4 - game.localVarps[MUSIC_VARP],
                step -> game.clickOptionsButton(FIRST_MUSIC_BUTTON + step, MUSIC_VARP, 4 - step, "musicVolume"));
    }

    private static void effectsVolume(OptionsPanel.Page page, client game) {
        page.slider("Sound effects", VOLUME, () -> 4 - game.localVarps[EFFECTS_VARP],
                step -> game.clickOptionsButton(FIRST_EFFECTS_BUTTON + step, EFFECTS_VARP, 4 - step, "soundVolume"));
    }

    private static void layout(OptionsPanel.Page page, client game) {
        page.choice("Layout", LAYOUTS, () -> game.clientSize, game::toggleSize);
    }

    /**
     * The rows of a colour: its presets and a slider for each channel. Picking Custom keeps the colour, and the row then
     * says Custom for as long as that colour stays. Without that the arrows could not step past it, since the colour is
     * still the one of the preset before.
     *
     * @param names the names of the presets, and one more for any other colour
     */
    private static void colour(OptionsPanel.Page page, String label, int[] presets, String[] names, IntSupplier value,
                               IntConsumer change) {
        int[] custom = {-1};
        page.choice(label, names,
                () -> value.getAsInt() == custom[0] ? presets.length : preset(presets, value.getAsInt()),
                index -> {
                    custom[0] = index == presets.length ? value.getAsInt() : -1;
                    if (index != presets.length) change.accept(presets[index]);
                });
        channel(page, "Red", 16, value, change);
        channel(page, "Green", 8, value, change);
        channel(page, "Blue", 0, value, change);
    }

    private static void groundItemRows(OptionsPanel.Page page, client game) {
        String[] minimums = new String[GroundItemLabels.MINIMUM_VALUES.length];
        for (int index = 0; index < minimums.length; index++) {
            int value = GroundItemLabels.MINIMUM_VALUES[index];
            minimums[index] = value == 0 ? "All" : GroundItemLabels.threshold(value) + " gp";
        }
        page.toggle("Item names", () -> client.settings.groundItemLabels, game::setGroundItemLabels)
                .slider("Lowest value", minimums,
                        () -> floorIndex(GroundItemLabels.MINIMUM_VALUES, client.settings.groundItemMinValue),
                        index -> game.setGroundItemMinValue(GroundItemLabels.MINIMUM_VALUES[index]))
                .toggle("Show values", () -> client.settings.groundItemValues, game::setGroundItemValues)
                .toggle("Colour menu names", () -> client.settings.groundItemMenuColours, game::setGroundItemMenuColours)
                .choice("Value colours", GroundItemLabels.COLOUR_MODES, () -> client.settings.groundItemColours,
                        game::setGroundItemColours);
        for (int index = 0; index < GroundItemLabels.TIER_NAMES.length; index++) {
            int tier = index;
            page.amount(GroundItemLabels.TIER_NAMES[tier] + " from",
                    () -> GroundItemLabels.tierText(client.settings, tier), value -> game.setGroundItemTier(tier, value));
        }
        page.text(() -> GroundItemLabels.EXPLANATION);
    }

    /** The preset with exactly this colour, or the number after the last one. */
    private static int preset(int[] presets, int rgb) {
        for (int index = 0; index < presets.length; index++) {
            if (presets[index] == rgb) return index;
        }
        return presets.length;
    }

    /** A slider for the eight bits of a colour at {@code shift}, which leaves the other two channels alone. */
    private static void channel(OptionsPanel.Page page, String label, int shift, IntSupplier value, IntConsumer change) {
        String[] names = new String[CHANNEL_STEPS];
        for (int step = 0; step < names.length; step++) names[step] = String.valueOf(channelValue(step));
        page.slider(label, names, () -> channelStep(value.getAsInt() >> shift & 0xff),
                step -> change.accept(value.getAsInt() & ~(0xff << shift) | channelValue(step) << shift));
    }

    /** The channel value of a slider step, from 0 at the first to 255 at the last. */
    static int channelValue(int step) {
        return Math.round(step * 255f / (CHANNEL_STEPS - 1));
    }

    /** The slider step whose value is nearest to a channel value. */
    static int channelStep(int value) {
        return Math.round(value * (CHANNEL_STEPS - 1) / 255f);
    }

    /** The distance in tiles of a step of the far draw distance slider, 0 at the first one. */
    static int farDistance(int step) {
        return step == 0 ? 0 : ClientConfiguration.MIN_FAR_DRAW_DISTANCE
                + (step - 1) * ClientConfiguration.FAR_DRAW_DISTANCE_STEP;
    }

    private static int farStep(int distance) {
        return distance == 0 ? 0 : 1 + (distance - ClientConfiguration.MIN_FAR_DRAW_DISTANCE)
                / ClientConfiguration.FAR_DRAW_DISTANCE_STEP;
    }

    private static String[] farDrawDistances() {
        String[] names = new String[farStep(ClientConfiguration.MAX_FAR_DRAW_DISTANCE) + 1];
        names[0] = "Off";
        for (int step = 1; step < names.length; step++) names[step] = farDistance(step) + " tiles";
        return names;
    }

    private static String[] fogDepths() {
        String[] names = new String[ClientConfiguration.MAX_FOG_DEPTH + 1];
        for (int tiles = 0; tiles < names.length; tiles++)
            names[tiles] = tiles == 0 ? "Off" : tiles == 1 ? "1 tile" : tiles + " tiles";
        return names;
    }

    private static String[] names(int[] values, String suffix) {
        String[] names = new String[values.length];
        for (int index = 0; index < values.length; index++) names[index] = values[index] + suffix;
        return names;
    }

    private static String[] drawDistances() {
        String[] names = new String[MAX_EXTRA_DRAW_DISTANCE + 1];
        for (int extra = 0; extra < names.length; extra++) names[extra] = (BASE_DRAW_DISTANCE + extra) + " tiles";
        return names;
    }

    private static String[] supersampling() {
        String[] names = new String[SceneSupersampler.MAX_FACTOR];
        for (int factor = 1; factor <= names.length; factor++) names[factor - 1] = factor == 1 ? "Off" : factor + "x";
        return names;
    }

    private static String[] antiAliasing() {
        return ClientConfiguration.ANTI_ALIASING_SAMPLES.stream()
                .map(samples -> samples == 0 ? "Off" : samples + "x").toArray(String[]::new);
    }

    /**
     * The GPU, its OpenGL version and the samples per pixel of the last picture, which can be fewer than the chosen ones,
     * or why the world is not drawn on the GPU.
     */
    static String gpuStatus() {
        String status = GpuRenderer.status();
        if (!GpuRenderer.available())
            return client.GPU_RENDERER ? "Off until the client is started again: " + status : status;
        // any other state than a GPU in use is a plain sentence
        if (!status.contains(", OpenGL ")) return status;
        int samples = GpuRenderer.samplesInUse();
        return status + (samples == 0 ? ", no anti aliasing" : ", " + samples + "x");
    }

    private static String[] renderThreads() {
        String[] names = new String[ParallelRasterizer.MAX_THREADS + 1];
        names[0] = "Auto";
        for (int threads = 1; threads < names.length; threads++) names[threads] = String.valueOf(threads);
        return names;
    }

    static int indexOf(int[] values, int value) {
        for (int index = 0; index < values.length; index++) {
            if (values[index] == value) return index;
        }
        return 0;
    }

    /** The last value that is not above the given one, so a saved value between two choices shows the lower one. */
    static int floorIndex(int[] values, int value) {
        int found = 0;
        for (int index = 0; index < values.length; index++) {
            if (values[index] <= value) found = index;
        }
        return found;
    }
}
