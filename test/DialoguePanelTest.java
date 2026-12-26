import luna.ClientConfigurationFixture;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * Checks where dialogues are drawn and clicked in the chatbox: in the middle of the taller parchment of the newer art,
 * and exactly over the chatbox with the 377 art.
 */
public final class DialoguePanelTest {
    private static final int DIALOGUE = 100, TITLE = 101, OPTION = 102, BUTTON_ACTION = 352;
    private static final int TITLE_COLOUR = 0x123456, BACKGROUND = 0x445566, CHAT_BACKGROUND = 0x665544, FRAME = 0x778899;
    /** The rows of the fixed layout that the newer chatbox parchment covers. */
    private static final int PARCHMENT_TOP = 345, PARCHMENT_BOTTOM = 474;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            try {
                centresTheDialogue();
                keepsTheClassicPlace();
                for (boolean resizable : new boolean[] {false, true}) {
                    clicksFollowTheDialogue(resizable, 0);
                    clicksFollowTheDialogue(resizable, ModernSprites.CHAT_SHIFT);
                }
                menusOpenUnderTheMouse();
                drawsAndRestoresTheFrame();
            } finally {
                JagInterface.interfaces = previousInterfaces;
            }
            System.out.println("DialoguePanelTest passed");
        }
    }

    private static void centresTheDialogue() {
        Rectangle dialogue = ClientLayout.create(false, 765, 503, false, ModernSprites.CHAT_SHIFT).dialogue;
        int above = dialogue.y - PARCHMENT_TOP;
        int below = PARCHMENT_BOTTOM - (dialogue.y + ClientLayout.CHATBOX_HEIGHT);
        check(Math.abs(above - below) <= 1, "the space above and below a dialogue is the same: " + above + ", " + below);
        for (boolean resizable : new boolean[] {false, true}) {
            ClientLayout layout = ClientLayout.create(resizable, 1257, 681, false, ModernSprites.CHAT_SHIFT);
            check(layout.dialogue.x == layout.chatbox.x && layout.dialogue.width == layout.chatbox.width
                    && layout.dialogue.y + layout.dialogue.height == layout.chatbox.y + layout.chatbox.height,
                    "the dialogue panel only grows upwards");
            check(layout.chatboxBlock.contains(layout.dialogue), "it stays inside the chatbox block");
        }
        ClientLayout collapsed = ClientLayout.create(true, 1257, 681, false, ModernSprites.CHAT_SHIFT, true);
        check(!collapsed.isInDialogue(collapsed.dialogue.x + 50, collapsed.dialogue.y + 50),
                "a collapsed chat has no dialogue under the mouse");
    }

    private static void keepsTheClassicPlace() {
        for (boolean resizable : new boolean[] {false, true}) {
            ClientLayout layout = ClientLayout.create(resizable, 1257, 681, false);
            check(layout.dialogue.equals(layout.chatbox), "the 377 art draws dialogues over the chatbox itself");
        }
    }

    /** Hovers every row around an option line and expects its action on exactly the rows the line is drawn on. */
    private static void clicksFollowTheDialogue(boolean resizable, int chatShift) throws Exception {
        client game = game(ClientLayout.create(resizable, 1257, 681, false, chatShift));
        JagInterface option = JagInterface.forId(OPTION);
        int top = game.layout.dialogue.y + JagInterface.forId(DIALOGUE).anIntArray276[1];
        for (int y = top - 3; y < top + option.height + 3; y++) {
            game.mouseX = game.layout.dialogue.x + 100;
            game.mouseY = y;
            game.generateContextOptions(-521);
            boolean picked = false;
            for (int row = 0; row < game.anInt1183; row++) {
                picked |= game.anIntArray981[row] == BUTTON_ACTION && game.anIntArray980[row] == OPTION;
            }
            check(picked == (y >= top && y < top + option.height), "row " + (y - top) + " of an option with chat shift "
                    + chatShift + (resizable ? ", resizable" : ", fixed"));
        }
    }

    /** A menu closes once the mouse is 10 pixels outside it, so it has to start at the row that was clicked. */
    private static void menusOpenUnderTheMouse() throws Exception {
        client game = game(ClientLayout.create(false, 765, 503, false, ModernSprites.CHAT_SHIFT));
        game.rightClickOptions[0] = "Cancel";
        game.anInt1183 = 1;
        game.anInt29 = game.layout.dialogue.x + 200;
        game.anInt30 = game.layout.dialogue.y + 3;
        game.method108(811);
        check(game.isContextMenuActive && game.anInt1304 == ClientLayout.AREA_CHATBOX
                && game.layout.chatbox.y + game.anInt1306 == game.anInt30, "a menu on the first rows of a dialogue");

        game.isContextMenuActive = false;
        game.anInt988 = -1;
        game.method108(811);
        check(!game.isContextMenuActive, "without a dialogue those rows are frame, which opens no menu");
    }

    private static void drawsAndRestoresTheFrame() throws Exception {
        client game = game(ClientLayout.create(false, 765, 503, false, ModernSprites.CHAT_SHIFT));
        ClientLayout layout = game.layout;
        BufferedImage screen = new BufferedImage(765, 503, BufferedImage.TYPE_INT_RGB);
        set(game, "graphics", screen.createGraphics());
        game.aClass50_Sub1_Sub1_Sub3_1187 = plain(layout.chatbox, CHAT_BACKGROUND);
        ModernSprites art = new ModernSprites();
        set(art, "active", true);
        set(art, "dialogueBackground", plain(layout.dialogue, BACKGROUND));
        set(game, "modernSprites", art);
        game.chatboxImage_1159 = new JagImageProducer(layout.chatbox.width, layout.chatbox.height, null);
        game.gameViewportImage = new JagImageProducer(512, 334, null);
        game.uiSideChatboxTop = new JagImageProducer(516, layout.chatbox.y - layout.frameChatboxTop.y, null);
        Arrays.fill(game.uiSideChatboxTop.pixels, FRAME);

        game.drawChatbox();
        int x = layout.dialogue.x + 5;
        check(rgb(screen, x, layout.dialogue.y) == TITLE_COLOUR, "the first row of a dialogue is on the first row of its panel");
        check(rgb(screen, x + 200, layout.dialogue.y) == BACKGROUND
                && rgb(screen, x, layout.chatbox.y + layout.chatbox.height - 1) == BACKGROUND,
                "the parchment is drawn around the dialogue down to the last chat row");

        // a prompt is drawn at the place of the chat, also while the dialogue is still open
        game.aBoolean866 = true;
        game.aString937 = "";
        game.userInputString = "";
        game.drawChatbox();
        check(rgb(screen, x, layout.dialogue.y) == FRAME && rgb(screen, x, layout.chatbox.y - 1) == FRAME
                && rgb(screen, x, layout.chatbox.y) == CHAT_BACKGROUND, "the frame comes back above what replaces a dialogue");
    }

    /** A client showing a dialogue with a title on its first row and an option below it. */
    private static client game(ClientLayout layout) throws Exception {
        client game = InterfaceKeysTest.newClient();
        game.layout = layout;
        game.walkableInterfaceId = -1;
        game.anIntArray1081 = new int[15];
        Arrays.fill(game.anIntArray1081, -1);
        game.currentlyHovered1302 = game.anInt1280 = game.anInt1106 = -1;
        game.mouseX = game.mouseY = -1;
        set(game, "modernSprites", new ModernSprites());
        set(game, "loginScreenFont", emptyFont());

        JagInterface dialogue = widget(DIALOGUE, 0, 512, 334);
        dialogue.anIntArray258 = new int[] {TITLE, OPTION};
        dialogue.anIntArray232 = new int[] {0, 0};
        dialogue.anIntArray276 = new int[] {0, 5};
        JagInterface title = widget(TITLE, 3, 20, 4);
        title.visible = true;
        title.anInt240 = TITLE_COLOUR;
        JagInterface option = widget(OPTION, 3, 480, 17);
        option.anInt289 = 1;
        option.tooltip = "Ok";
        option.anInt240 = BACKGROUND;
        game.anInt988 = DIALOGUE;
        return game;
    }

    private static JagInterface widget(int id, int type, int width, int height) {
        JagInterface widget = new JagInterface();
        widget.id = id;
        widget.anInt248 = DIALOGUE;
        widget.type = type;
        widget.width = width;
        widget.height = height;
        widget.anInt254 = -1;
        JagInterface.interfaces[id] = widget;
        return widget;
    }

    /** A sprite of one colour. */
    private static IndexedSprite plain(Rectangle area, int colour) {
        byte[] pixels = new byte[area.width * area.height];
        Arrays.fill(pixels, (byte) 1);
        return new IndexedSprite(area.width, area.height, 0, 0, area.width, area.height, pixels, new int[] {0, colour});
    }

    /** A font that draws nothing, for the texts of menus and prompts. */
    private static JagFont emptyFont() throws Exception {
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        JagFont font = (JagFont) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(JagFont.class);
        font.glyphData = new byte[256][0];
        font.glyphWidth = new int[256];
        font.glyphHeight = new int[256];
        font.glyphAttribute1_1503 = new int[256];
        font.glyphAttribute2_1504 = new int[256];
        font.anIntArray1505 = new int[256];
        return font;
    }

    private static int rgb(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xffffff;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (!field.getName().equals(name)) continue;
                field.setAccessible(true);
                field.set(target, value);
                return;
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
