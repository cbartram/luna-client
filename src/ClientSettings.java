import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Toolkit;
import java.io.IOException;
import java.util.Map;

import luna.ClientConfiguration;
import luna.TabKeybinds;

/**
 * Remembers window and game-message preferences in the selected root configuration.
 *
 * @author lare96
 */
public final class ClientSettings {
    public static final int LOGIN_CONTROLS_OFFSET_Y = -4;
    public static final int DEFAULT_WIDTH = ClientConfiguration.get().integer("defaultWidth", 765, 32768);
    public static final int DEFAULT_HEIGHT = ClientConfiguration.get().integer("defaultHeight", 503, 32768);

    /**
     * Zero selects fixed mode and one selects resizable mode.
     */
    public int clientSize = ClientConfiguration.get().integer("clientSize", 0, 1);
    public int width = clampWidth(ClientConfiguration.get().integer("width", 765, 32768));
    public int height = clampHeight(ClientConfiguration.get().integer("height", 503, 32768));
    /**
     * One of the {@link WindowMode} modes. Width and height stay the windowed size while the window is borderless,
     * fullscreen or maximised.
     */
    public int windowMode = ClientConfiguration.get().integer("windowMode", 0, 2);
    /** Whether the windowed window is maximised. */
    public boolean maximized = ClientConfiguration.get().bool("maximized");
    public boolean coloredGameMessages = ClientConfiguration.get().bool("coloredGameMessages");
    /** Draws the hitpoints, prayer, run energy and special attack orbs beside the minimap. */
    public boolean statusOrbs = ClientConfiguration.get().bool("statusOrbs");
    /** Draws the resizable chatbox without its background while it shows chat messages. */
    public boolean transparentChatbox = ClientConfiguration.get().bool("transparentChatbox");
    /** Draws the interface with the art of the newer cache in modernSpriteCache. */
    public boolean modernSprites = ClientConfiguration.get().bool("modernSprites");
    /** Draws items, NPCs, objects and players with the models of the newer cache in modernSpriteCache. */
    public boolean modernModels = ClientConfiguration.get().bool("modernModels");
    /** Draws the experience gained each tick rising in the top right corner of the game view. */
    public boolean xpDrops = ClientConfiguration.get().bool("xpDrops");
    /** Draws the experience of all skills gained in one tick as one drop, instead of one drop per skill. */
    public boolean groupXpDrops = ClientConfiguration.get().bool("groupXpDrops");
    /** Esc closes the open interface, dialogue or prompt once the chat line is closed. */
    public boolean escClosesInterface = ClientConfiguration.get().bool("escClosesInterface");
    /** Holding Shift makes Drop the left click option of inventory items. */
    public boolean shiftClickDrop = ClientConfiguration.get().bool("shiftClickDrop");
    /** Holding Shift makes Walk here the left click over NPCs, objects and everything else in the game view. */
    public boolean shiftClickWalk = ClientConfiguration.get().bool("shiftClickWalk");
    /** The side tab each F key opens. */
    public TabKeybinds tabKeybinds = ClientConfiguration.get().tabKeybinds();
    /** Always hides the roofs and floors above the player's plane, not only while the player is under a roof. */
    public boolean hideRoofs = ClientConfiguration.get().bool("hideRoofs");
    /** Dragging with the middle mouse button held over the game view turns and tilts the camera. */
    public boolean middleMouseCamera = ClientConfiguration.get().bool("middleMouseCamera");
    /** The camera zoom the mouse wheel last picked, see {@link SceneGraph#setCameraZoom}. */
    public int cameraZoom = cameraZoom(ClientConfiguration.get());
    /** The minimap zoom the mouse wheel last picked, see {@link MinimapZoom}. */
    public int minimapZoom = minimapZoom(ClientConfiguration.get());
    /** Clicks on the chat messages of the transparent chatbox reach the game view behind them. */
    public boolean clickThroughChatbox = ClientConfiguration.get().bool("clickThroughChatbox");
    /** Draws a soft shadow around the resizable chatbox onto the game view. */
    public boolean chatboxShadow = ClientConfiguration.get().bool("chatboxShadow");
    /** Hovering a skill in the skills tab shows its experience and the experience of the next level beside the mouse. */
    public boolean skillTooltips = ClientConfiguration.get().bool("skillTooltips");
    /** Hitsplats of hits between others are drawn faded. */
    public boolean tintedHitsplats = ClientConfiguration.get().bool("tintedHitsplats");
    public boolean targetHealth = ClientConfiguration.get().bool("targetHealth");
    /** Which of the player's max hits get their own hitsplat: none, those of 10 or more, or all. */
    public int maxHitsplats = ClientConfiguration.get().integer("maxHitsplats", 0, 2);
    /** The resizable side panel shows the game view behind its contents instead of its stone background. */
    public boolean transparentSidePanel = ClientConfiguration.get().bool("transparentSidePanel");
    /** A tab's key closes the resizable side panel when that tab is already open. */
    public boolean sidePanelHotkeyCloses = ClientConfiguration.get().bool("sidePanelHotkeyCloses");
    /** Draws the world with OpenGL on the GPU where that is supported. */
    public boolean gpuRenderer = ClientConfiguration.get().bool("gpuRenderer");
    /** The samples per pixel the GPU renderer smooths edges with, see {@link ClientConfiguration#antiAliasing}. */
    public int antiAliasing = ClientConfiguration.get().antiAliasing();
    /** The GPU renderer blends the shades of a face into each other instead of drawing them as visible bands. */
    public boolean removeColorBanding = ClientConfiguration.get().bool("removeColorBanding");
    /** The GPU renderer draws water with waves, foam and a depth instead of its texture, see {@link WaterLook}. */
    public boolean detailedWater = ClientConfiguration.get().bool("detailedWater");
    /** How many tiles the GPU renderer draws in the resizable layout, see {@link ClientConfiguration#farDrawDistance}. */
    public int farDrawDistance = ClientConfiguration.get().farDrawDistance();
    /** The colour behind the world while the far draw distance is on, 0xRRGGBB. */
    public int skyColour = ClientConfiguration.get().skyColour();
    /** The tiles over which the far end of the world fades into the sky colour, 0 for no fog. */
    public int fogDepth = ClientConfiguration.get().fogDepth();
    /** Where the experience drops rise: 0 at the right of the game view, 1 in its middle, 2 at its left. */
    public int xpDropsPosition = ClientConfiguration.get().integer("xpDropsPosition", 0, 2);
    /** The font of the experience drops: 0 small, 1 medium, 2 large. */
    public int xpDropsSize = ClientConfiguration.get().integer("xpDropsSize", 0, 2);
    /** How fast the experience drops rise: 0 slow, 1 normal, 2 fast. */
    public int xpDropsSpeed = ClientConfiguration.get().integer("xpDropsSpeed", 0, 2);
    /** The colour of the experience drop amounts, an index into {@link XpDrops#COLOURS}. */
    public int xpDropsColour = ClientConfiguration.get().integer("xpDropsColour", 0,
            ClientConfiguration.XP_DROP_COLOURS - 1);
    /** Draws the skill icons beside the experience drop amounts. */
    public boolean xpDropsIcons = ClientConfiguration.get().bool("xpDropsIcons");
    /** What the box above the experience drops shows, one of the {@link XpCounter} modes. */
    public int xpCounter = ClientConfiguration.get().integer("xpCounter", 0, 3);
    /** Draws a bar above the experience drops that fills towards the next level of the last trained skill. */
    public boolean xpProgressBar = ClientConfiguration.get().bool("xpProgressBar");
    /** When Attack is the left click on another player, one of the {@link AttackOptions} modes. */
    public int playerAttackOptions = ClientConfiguration.get().integer("playerAttackOptions", 0, 3);
    /** When Attack is the left click on an NPC, one of the {@link AttackOptions} modes. */
    public int npcAttackOptions = ClientConfiguration.get().integer("npcAttackOptions", 0, 3);
    /** Highlights the tile the server has the player on, which the drawn player is still walking to. */
    public boolean trueTile = ClientConfiguration.get().bool("trueTile");
    /** Highlights the tiles marked with Shift and a right click, and offers to mark more, see {@link WorldOverlays}. */
    public boolean tileMarks = ClientConfiguration.get().bool("tileMarks");
    /** Highlights the marked objects, and offers to mark more. */
    public boolean objectMarks = ClientConfiguration.get().bool("objectMarks");
    /** Highlights all tiles that a marked NPC covers for the server. */
    public boolean npcArea = ClientConfiguration.get().bool("npcArea");
    /** Highlights the south west tile of a marked NPC, which its position is. */
    public boolean npcSouthWestTile = ClientConfiguration.get().bool("npcSouthWestTile");
    /** Draws a line around the model of a marked NPC. */
    public boolean npcOutline = ClientConfiguration.get().bool("npcOutline");
    /** The colour of all highlights of marked NPCs, 0xRRGGBB. */
    public int npcColour = ClientConfiguration.get().npcColour();
    /** Names the items on the ground. */
    public boolean groundItemLabels = ClientConfiguration.get().bool("groundItemLabels");
    /** The lowest value of a stack that is named. */
    public int groundItemMinValue = ClientConfiguration.get().integer("groundItemMinValue", 0, Integer.MAX_VALUE);
    /** Writes each stack's value behind its name. */
    public boolean groundItemValues = ClientConfiguration.get().bool("groundItemValues");
    /** An index into {@link GroundItemLabels#COLOUR_MODES}. */
    public int groundItemColours = ClientConfiguration.get().integer("groundItemColours", 0, 3);
    /** The player's own lowest value of each ground item colour, 0 for a colour that is not used. */
    public int[] groundItemTiers = groundItemTiers(ClientConfiguration.get());
    /** Whether the menu of a tile names its items in their ground item colours. */
    public boolean groundItemMenuColours = ClientConfiguration.get().bool("groundItemMenuColours");

    /**
     * Restores the configured resizable preset while leaving the selected mode unchanged.
     */
    public void resetResizableSize() {
        width = clampWidth(DEFAULT_WIDTH);
        height = clampHeight(DEFAULT_HEIGHT);
    }

    /**
     * Reads saved preferences independently of the game cache.
     */
    public static ClientSettings load() {
        ClientSettings settings = new ClientSettings();
        ClientConfiguration selected = ClientConfiguration.get();
        ClientConfiguration configuration = java.nio.file.Files.exists(selected.path())
                ? ClientConfiguration.load(selected.path()) : selected;
        settings.clientSize = configuration.integer("clientSize", 0, 1);
        settings.width = clampWidth(configuration.integer("width", 765, 32768));
        settings.height = clampHeight(configuration.integer("height", 503, 32768));
        settings.windowMode = configuration.integer("windowMode", 0, 2);
        settings.maximized = configuration.bool("maximized");
        settings.coloredGameMessages = configuration.bool("coloredGameMessages");
        settings.statusOrbs = configuration.bool("statusOrbs");
        settings.transparentChatbox = configuration.bool("transparentChatbox");
        settings.modernSprites = configuration.bool("modernSprites");
        settings.modernModels = configuration.bool("modernModels");
        settings.xpDrops = configuration.bool("xpDrops");
        settings.groupXpDrops = configuration.bool("groupXpDrops");
        settings.escClosesInterface = configuration.bool("escClosesInterface");
        settings.shiftClickDrop = configuration.bool("shiftClickDrop");
        settings.shiftClickWalk = configuration.bool("shiftClickWalk");
        settings.tabKeybinds = configuration.tabKeybinds();
        settings.hideRoofs = configuration.bool("hideRoofs");
        settings.middleMouseCamera = configuration.bool("middleMouseCamera");
        settings.cameraZoom = cameraZoom(configuration);
        settings.minimapZoom = minimapZoom(configuration);
        settings.clickThroughChatbox = configuration.bool("clickThroughChatbox");
        settings.chatboxShadow = configuration.bool("chatboxShadow");
        settings.skillTooltips = configuration.bool("skillTooltips");
        settings.tintedHitsplats = configuration.bool("tintedHitsplats");
        settings.targetHealth = configuration.bool("targetHealth");
        settings.maxHitsplats = configuration.integer("maxHitsplats", 0, 2);
        settings.transparentSidePanel = configuration.bool("transparentSidePanel");
        settings.sidePanelHotkeyCloses = configuration.bool("sidePanelHotkeyCloses");
        settings.gpuRenderer = configuration.bool("gpuRenderer");
        settings.antiAliasing = configuration.antiAliasing();
        settings.removeColorBanding = configuration.bool("removeColorBanding");
        settings.detailedWater = configuration.bool("detailedWater");
        settings.farDrawDistance = configuration.farDrawDistance();
        settings.skyColour = configuration.skyColour();
        settings.fogDepth = configuration.fogDepth();
        settings.xpDropsPosition = configuration.integer("xpDropsPosition", 0, 2);
        settings.xpDropsSize = configuration.integer("xpDropsSize", 0, 2);
        settings.xpDropsSpeed = configuration.integer("xpDropsSpeed", 0, 2);
        settings.xpDropsColour = configuration.integer("xpDropsColour", 0, ClientConfiguration.XP_DROP_COLOURS - 1);
        settings.xpDropsIcons = configuration.bool("xpDropsIcons");
        settings.xpCounter = configuration.integer("xpCounter", 0, 3);
        settings.xpProgressBar = configuration.bool("xpProgressBar");
        settings.playerAttackOptions = configuration.integer("playerAttackOptions", 0, 3);
        settings.npcAttackOptions = configuration.integer("npcAttackOptions", 0, 3);
        settings.trueTile = configuration.bool("trueTile");
        settings.tileMarks = configuration.bool("tileMarks");
        settings.objectMarks = configuration.bool("objectMarks");
        settings.npcArea = configuration.bool("npcArea");
        settings.npcSouthWestTile = configuration.bool("npcSouthWestTile");
        settings.npcOutline = configuration.bool("npcOutline");
        settings.npcColour = configuration.npcColour();
        settings.groundItemLabels = configuration.bool("groundItemLabels");
        settings.groundItemMinValue = configuration.integer("groundItemMinValue", 0, Integer.MAX_VALUE);
        settings.groundItemValues = configuration.bool("groundItemValues");
        settings.groundItemColours = configuration.integer("groundItemColours", 0, 3);
        settings.groundItemTiers = groundItemTiers(configuration);
        settings.groundItemMenuColours = configuration.bool("groundItemMenuColours");
        return settings;
    }

    private static int[] groundItemTiers(ClientConfiguration configuration) {
        return new int[] {configuration.integer("groundItemBlue", 0, Integer.MAX_VALUE),
                configuration.integer("groundItemGreen", 0, Integer.MAX_VALUE),
                configuration.integer("groundItemOrange", 0, Integer.MAX_VALUE),
                configuration.integer("groundItemPink", 0, Integer.MAX_VALUE)};
    }

    public void save() {
        try {
            ClientConfiguration.get().savePreferences(Map.ofEntries(
                    Map.entry("clientSize", String.valueOf(clientSize)), Map.entry("width", String.valueOf(width)),
                    Map.entry("height", String.valueOf(height)),
                    Map.entry("windowMode", String.valueOf(windowMode)),
                    Map.entry("maximized", String.valueOf(maximized)),
                    Map.entry("coloredGameMessages", String.valueOf(coloredGameMessages)),
                    Map.entry("statusOrbs", String.valueOf(statusOrbs)),
                    Map.entry("transparentChatbox", String.valueOf(transparentChatbox)),
                    Map.entry("modernSprites", String.valueOf(modernSprites)),
                    Map.entry("modernModels", String.valueOf(modernModels)),
                    Map.entry("xpDrops", String.valueOf(xpDrops)),
                    Map.entry("groupXpDrops", String.valueOf(groupXpDrops)),
                    Map.entry("escClosesInterface", String.valueOf(escClosesInterface)),
                    Map.entry("shiftClickDrop", String.valueOf(shiftClickDrop)),
                    Map.entry("shiftClickWalk", String.valueOf(shiftClickWalk)),
                    Map.entry("tabKeybinds", tabKeybinds.toString()),
                    Map.entry("hideRoofs", String.valueOf(hideRoofs)),
                    Map.entry("middleMouseCamera", String.valueOf(middleMouseCamera)),
                    Map.entry("cameraZoom", String.valueOf(cameraZoom)),
                    Map.entry("minimapZoom", String.valueOf(minimapZoom)),
                    Map.entry("clickThroughChatbox", String.valueOf(clickThroughChatbox)),
                    Map.entry("chatboxShadow", String.valueOf(chatboxShadow)),
                    Map.entry("skillTooltips", String.valueOf(skillTooltips)),
                    Map.entry("tintedHitsplats", String.valueOf(tintedHitsplats)),
                    Map.entry("targetHealth", String.valueOf(targetHealth)),
                    Map.entry("maxHitsplats", String.valueOf(maxHitsplats)),
                    Map.entry("transparentSidePanel", String.valueOf(transparentSidePanel)),
                    Map.entry("sidePanelHotkeyCloses", String.valueOf(sidePanelHotkeyCloses)),
                    Map.entry("gpuRenderer", String.valueOf(gpuRenderer)),
                    Map.entry("antiAliasing", String.valueOf(antiAliasing)),
                    Map.entry("removeColorBanding", String.valueOf(removeColorBanding)),
                    Map.entry("detailedWater", String.valueOf(detailedWater)),
                    Map.entry("farDrawDistance", String.valueOf(farDrawDistance)),
                    Map.entry("skyColour", ClientConfiguration.colourName(skyColour)),
                    Map.entry("fogDepth", String.valueOf(fogDepth)),
                    Map.entry("xpDropsPosition", String.valueOf(xpDropsPosition)),
                    Map.entry("xpDropsSize", String.valueOf(xpDropsSize)),
                    Map.entry("xpDropsSpeed", String.valueOf(xpDropsSpeed)),
                    Map.entry("xpDropsColour", String.valueOf(xpDropsColour)),
                    Map.entry("xpDropsIcons", String.valueOf(xpDropsIcons)),
                    Map.entry("xpCounter", String.valueOf(xpCounter)),
                    Map.entry("xpProgressBar", String.valueOf(xpProgressBar)),
                    Map.entry("playerAttackOptions", String.valueOf(playerAttackOptions)),
                    Map.entry("npcAttackOptions", String.valueOf(npcAttackOptions)),
                    Map.entry("trueTile", String.valueOf(trueTile)),
                    Map.entry("tileMarks", String.valueOf(tileMarks)),
                    Map.entry("objectMarks", String.valueOf(objectMarks)),
                    Map.entry("npcArea", String.valueOf(npcArea)),
                    Map.entry("npcSouthWestTile", String.valueOf(npcSouthWestTile)),
                    Map.entry("npcOutline", String.valueOf(npcOutline)),
                    Map.entry("npcColour", ClientConfiguration.colourName(npcColour)),
                    Map.entry("groundItemLabels", String.valueOf(groundItemLabels)),
                    Map.entry("groundItemMinValue", String.valueOf(groundItemMinValue)),
                    Map.entry("groundItemValues", String.valueOf(groundItemValues)),
                    Map.entry("groundItemColours", String.valueOf(groundItemColours)),
                    Map.entry("groundItemBlue", String.valueOf(groundItemTiers[0])),
                    Map.entry("groundItemGreen", String.valueOf(groundItemTiers[1])),
                    Map.entry("groundItemOrange", String.valueOf(groundItemTiers[2])),
                    Map.entry("groundItemPink", String.valueOf(groundItemTiers[3])),
                    Map.entry("groundItemMenuColours", String.valueOf(groundItemMenuColours))));
        } catch (IOException exception) {
            System.err.println("Unable to save client preferences to " + ClientConfiguration.get().path());
        }
    }

    /** The saved camera zoom, pulled into the range the mouse wheel allows. */
    static int cameraZoom(ClientConfiguration configuration) {
        return configuration.clampedInteger("cameraZoom", SceneGraph.MIN_CAMERA_ZOOM, SceneGraph.MAX_CAMERA_ZOOM,
                ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE);
    }

    /** The saved minimap zoom, pulled into the range the mouse wheel allows. */
    static int minimapZoom(ClientConfiguration configuration) {
        return configuration.clampedInteger("minimapZoom", MinimapZoom.MIN, MinimapZoom.MAX, MinimapZoom.DEFAULT);
    }

    /**
     * Keeps a saved window width between the native minimum and the current screen.
     */
    public static int clampWidth(int width) {
        return Math.max(JagApplet.MIN_CONTENT_WIDTH, Math.min(width, screenSize().width));
    }

    /**
     * Keeps a saved window height between the native minimum and the current screen.
     */
    public static int clampHeight(int height) {
        return Math.max(JagApplet.MIN_CONTENT_HEIGHT, Math.min(height, screenSize().height));
    }

    private static Dimension screenSize() {
        if (GraphicsEnvironment.isHeadless()) return new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE);
        return Toolkit.getDefaultToolkit().getScreenSize();
    }
}
