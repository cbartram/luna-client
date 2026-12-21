import java.io.IOException;
import java.util.Map;

import luna.ClientConfiguration;
import luna.TabKeybinds;
import luna.browser.awt.BrowserDisplay;

/**
 * Starts the browser in the selected page layout without changing desktop preferences.
 *
 * @author lare96
 */
public final class ClientSettings {
    public static final int LOGIN_CONTROLS_OFFSET_Y = 0;
    public static final int DEFAULT_WIDTH = 765;
    public static final int DEFAULT_HEIGHT = 503;
    public int clientSize = BrowserDisplay.initialMode();
    public int width;
    public int height;
    /** The page has its own fullscreen button, so the browser keeps the windowed mode and never saves these. */
    public int windowMode = WindowMode.WINDOWED;
    public boolean maximized;
    public boolean coloredGameMessages = ClientConfiguration.get().bool("coloredGameMessages");
    public boolean statusOrbs = ClientConfiguration.get().bool("statusOrbs");
    public boolean transparentChatbox = ClientConfiguration.get().bool("transparentChatbox");
    public boolean modernSprites = ClientConfiguration.get().bool("modernSprites");
    public boolean xpDrops = ClientConfiguration.get().bool("xpDrops");
    public boolean groupXpDrops = ClientConfiguration.get().bool("groupXpDrops");
    public boolean escClosesInterface = ClientConfiguration.get().bool("escClosesInterface");
    public boolean shiftClickDrop = ClientConfiguration.get().bool("shiftClickDrop");
    public TabKeybinds tabKeybinds = ClientConfiguration.get().tabKeybinds();
    public boolean hideRoofs = ClientConfiguration.get().bool("hideRoofs");
    public boolean middleMouseCamera = ClientConfiguration.get().bool("middleMouseCamera");
    public int cameraZoom = ClientConfiguration.get().clampedInteger("cameraZoom", SceneGraph.MIN_CAMERA_ZOOM,
            SceneGraph.MAX_CAMERA_ZOOM, ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE);
    public int minimapZoom = ClientConfiguration.get().clampedInteger("minimapZoom", MinimapZoom.MIN, MinimapZoom.MAX,
            MinimapZoom.DEFAULT);
    public boolean clickThroughChatbox = ClientConfiguration.get().bool("clickThroughChatbox");
    public boolean chatboxShadow = ClientConfiguration.get().bool("chatboxShadow");
    public boolean skillTooltips = ClientConfiguration.get().bool("skillTooltips");
    public boolean transparentSidePanel = ClientConfiguration.get().bool("transparentSidePanel");
    public boolean sidePanelHotkeyCloses = ClientConfiguration.get().bool("sidePanelHotkeyCloses");
    public boolean gpuRenderer = ClientConfiguration.get().bool("gpuRenderer");
    public int antiAliasing = ClientConfiguration.get().antiAliasing();
    public boolean removeColorBanding = ClientConfiguration.get().bool("removeColorBanding");
    public int farDrawDistance = ClientConfiguration.get().farDrawDistance();
    public int skyColour = ClientConfiguration.get().skyColour();
    public int fogDepth = ClientConfiguration.get().fogDepth();
    public int xpDropsPosition = ClientConfiguration.get().integer("xpDropsPosition", 0, 2);
    public int xpDropsSize = ClientConfiguration.get().integer("xpDropsSize", 0, 2);
    public int xpDropsSpeed = ClientConfiguration.get().integer("xpDropsSpeed", 0, 2);
    public int xpDropsColour = ClientConfiguration.get().integer("xpDropsColour", 0,
            ClientConfiguration.XP_DROP_COLOURS - 1);
    public boolean xpDropsIcons = ClientConfiguration.get().bool("xpDropsIcons");
    public int playerAttackOptions = ClientConfiguration.get().integer("playerAttackOptions", 0, 3);
    public int npcAttackOptions = ClientConfiguration.get().integer("npcAttackOptions", 0, 3);

    public ClientSettings() {
        resetResizableSize();
    }

    public static ClientSettings load() {
        return new ClientSettings();
    }

    public void save() {
        try {
            ClientConfiguration.get().savePreferences(Map.ofEntries(
                    Map.entry("clientSize", String.valueOf(clientSize)),
                    Map.entry("width", String.valueOf(width)), Map.entry("height", String.valueOf(height)),
                    Map.entry("coloredGameMessages", Boolean.toString(coloredGameMessages)),
                    Map.entry("statusOrbs", Boolean.toString(statusOrbs)),
                    Map.entry("transparentChatbox", Boolean.toString(transparentChatbox)),
                    Map.entry("modernSprites", Boolean.toString(modernSprites)),
                    Map.entry("xpDrops", Boolean.toString(xpDrops)),
                    Map.entry("groupXpDrops", Boolean.toString(groupXpDrops)),
                    Map.entry("escClosesInterface", Boolean.toString(escClosesInterface)),
                    Map.entry("shiftClickDrop", Boolean.toString(shiftClickDrop)),
                    Map.entry("tabKeybinds", tabKeybinds.toString()),
                    Map.entry("hideRoofs", Boolean.toString(hideRoofs)),
                    Map.entry("middleMouseCamera", Boolean.toString(middleMouseCamera)),
                    Map.entry("cameraZoom", Integer.toString(cameraZoom)),
                    Map.entry("minimapZoom", Integer.toString(minimapZoom)),
                    Map.entry("clickThroughChatbox", Boolean.toString(clickThroughChatbox)),
                    Map.entry("chatboxShadow", Boolean.toString(chatboxShadow)),
                    Map.entry("skillTooltips", Boolean.toString(skillTooltips)),
                    Map.entry("transparentSidePanel", Boolean.toString(transparentSidePanel)),
                    Map.entry("sidePanelHotkeyCloses", Boolean.toString(sidePanelHotkeyCloses)),
                    Map.entry("gpuRenderer", Boolean.toString(gpuRenderer)),
                    Map.entry("antiAliasing", Integer.toString(antiAliasing)),
                    Map.entry("removeColorBanding", Boolean.toString(removeColorBanding)),
                    Map.entry("farDrawDistance", Integer.toString(farDrawDistance)),
                    Map.entry("skyColour", ClientConfiguration.colourName(skyColour)),
                    Map.entry("fogDepth", Integer.toString(fogDepth)),
                    Map.entry("xpDropsPosition", Integer.toString(xpDropsPosition)),
                    Map.entry("xpDropsSize", Integer.toString(xpDropsSize)),
                    Map.entry("xpDropsSpeed", Integer.toString(xpDropsSpeed)),
                    Map.entry("xpDropsColour", Integer.toString(xpDropsColour)),
                    Map.entry("xpDropsIcons", Boolean.toString(xpDropsIcons)),
                    Map.entry("playerAttackOptions", Integer.toString(playerAttackOptions)),
                    Map.entry("npcAttackOptions", Integer.toString(npcAttackOptions))));
        } catch (IOException exception) {
            System.err.println("Unable to save browser client preferences.");
        }
    }

    public void resetResizableSize() {
        width = BrowserDisplay.drawableSize(clampWidth(BrowserDisplay.availableWidth()));
        height = BrowserDisplay.drawableSize(clampHeight(BrowserDisplay.availableHeight()));
    }

    public static int clampWidth(int width) {
        return Math.max(DEFAULT_WIDTH, Math.min(32768, width));
    }

    public static int clampHeight(int height) {
        return Math.max(DEFAULT_HEIGHT, Math.min(32768, height));
    }
}
