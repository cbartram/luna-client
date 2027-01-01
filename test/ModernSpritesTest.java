import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import javax.imageio.ImageIO;

/**
 * Checks the newer cache reader, the sprite decoder, the palette reduction, the tab stone hit areas and the orbs
 * drawn with newer artwork, all from synthetic data.
 * <p>
 * With {@code LUNA_MODERN_SPRITE_CACHE} pointing at a newer cache folder it also checks that the cache has every
 * sprite the newer look needs, paints the stone frame and writes it to {@code modern-frame.png} in the working folder.
 */
public final class ModernSpritesTest {

    public static void main(String[] args) throws Exception {
        decodesRowAndColumnFrames();
        decodesEmptyFrames();
        ignoresUnusedAlpha();
        movesTheChat();
        replacesTheSidebarOutline();
        reducesManyColoursToAPalette();
        readsCacheFolders();
        rejectsBrokenSectorChains();
        findsTabStones();
        orbArtworkStaysInItsArea();
        layersTheWorldMapOrb();
        realCache();
        System.out.println("ModernSpritesTest passed");
    }

    private static void decodesRowAndColumnFrames() {
        byte[] data = spriteGroup();
        OsrsSprite sprite = OsrsSprite.decode(data);
        check(sprite.maxWidth == 4 && sprite.maxHeight == 3, "largest frame size");
        check(sprite.frames.length == 2, "two frames");
        OsrsSprite.Frame rows = sprite.frames[0];
        check(rows.offsetX == 1 && rows.offsetY == 0 && rows.width == 2 && rows.height == 2, "first frame placement");
        check(rows.argb[0] == 0xffff0000 && rows.argb[1] == 0 && rows.argb[2] == 0xff000001 && rows.argb[3] == 0xffff0000,
                "row order pixels, with black kept drawable: " + Integer.toHexString(rows.argb[2]));
        OsrsSprite.Frame columns = sprite.frames[1];
        // stored column by column: (0,0), (0,1), (1,0), (1,1)
        check(columns.argb[0] == (0x40 << 24 | 0xff0000), "column order with alpha, first pixel");
        check(columns.argb[2] == (0x80 << 24 | 0x000001), "column order with alpha, second row");
        check(columns.argb[1] == 0, "see-through stays see-through");
        check(columns.argb[3] == (0xff << 24 | 0xff0000), "column order with alpha, last pixel");

        RgbSprite rgb = sprite.toRgbSprite(1);
        check(rgb.pixels_1489[0] == 0 && rgb.pixels_1489[2] == 1 && rgb.pixels_1489[3] == 0xff0000,
                "pixels less than half opaque are left out of client sprites");
        check(rgb.width_1494 == 4 && rgb.height_1495 == 3 && rgb.attrib_492 == 0 && rgb.attrib_1493 == 1,
                "client sprites keep the frame placement");

        boolean rejected = false;
        try {
            OsrsSprite.decode(java.util.Arrays.copyOfRange(data, 3, data.length));
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "a group cut short is rejected");
    }

    private static void movesTheChat() {
        check(ModernSprites.CHAT_SHIFT == 21, "the chat ends where the newer parchment does: " + ModernSprites.CHAT_SHIFT);
        for (boolean resizable : new boolean[] {false, true}) {
            ClientLayout plain = ClientLayout.create(resizable, 1257, 681, true);
            ClientLayout moved = plain.withChatShift(ModernSprites.CHAT_SHIFT);
            check(moved.chatbox.y == plain.chatbox.y + 21 && moved.chatButtons.y == plain.chatButtons.y + 21
                    && moved.frameChatboxLeft.y == plain.frameChatboxLeft.y + 21, "the chat, its left edge and buttons move");
            check(moved.frameChatboxTop.equals(plain.frameChatboxTop) && moved.frameChatboxRight.equals(plain.frameChatboxRight)
                    && moved.chatboxBlock.equals(plain.chatboxBlock) && moved.privateChatY == plain.privateChatY,
                    "the block, the top and right edges and private chat stay");
            check(moved.chatShift == 21 && moved.withChatShift(0).chatbox.equals(plain.chatbox), "the shift can be undone");
        }
        // the moved chat buttons are drawn as a whole 496x50 panel and must still match its size
        ClientLayout moved = ClientLayout.create(false, 765, 503, false, ModernSprites.CHAT_SHIFT);
        check(moved.chatButtons.width == 496 && moved.chatButtons.height == 50, "the chat buttons panel keeps its size");
        check(moved.chatbox.y + moved.chatbox.height == 474, "the last chat row is just above the chatbox border");
    }

    private static void replacesTheSidebarOutline() {
        check(ResizableSidebar.contains(30, 100) && !ResizableSidebar.contains(5, 100), "the native outline by default");
        int[][] rows = new int[343][];
        for (int y = 10; y < 20; y++) rows[y] = new int[] {2, 5, 8, 9};
        try {
            ResizableSidebar.useRows(rows);
            check(ResizableSidebar.contains(2, 10) && ResizableSidebar.contains(4, 19) && ResizableSidebar.contains(8, 15),
                    "points in a replacement run are inside");
            check(!ResizableSidebar.contains(5, 15) && !ResizableSidebar.contains(30, 100) && !ResizableSidebar.contains(3, 20),
                    "points outside the replacement runs are outside");
            java.awt.Rectangle bounds = ResizableSidebar.outline().getBounds();
            check(bounds.equals(new java.awt.Rectangle(2, 10, 7, 10)), "the replacement outline covers the runs: " + bounds);
        } finally {
            ResizableSidebar.useRows(null);
        }
        check(ResizableSidebar.contains(30, 100), "the native outline comes back");

        ClientLayout layout = ClientLayout.create(true, 1257, 681, false);
        java.awt.Point corner = new java.awt.Point(layout.chatboxBlock.x + 1, layout.chatboxBlock.y + 1);
        try {
            ResizableUi.useSquareChatbox(true);
            check(cornerAlpha(new ResizableUi(layout, 1257, 681), layout, corner) != 0, "a square chatbox keeps its corners");
        } finally {
            ResizableUi.useSquareChatbox(false);
        }
        check(cornerAlpha(new ResizableUi(layout, 1257, 681), layout, corner) == 0, "the native chatbox rounds its corners");
    }

    /** Draws the chatbox block opaque and reads back how much of one point is shown. */
    private static int cornerAlpha(ResizableUi ui, ClientLayout layout, java.awt.Point point) {
        ui.beginFrame();
        java.awt.Graphics2D graphics = ui.graphicsFor(ClientLayout.AREA_CHATBOX, ClientLayout.OPAQUE);
        graphics.setColor(java.awt.Color.RED);
        graphics.fillRect(layout.chatboxBlock.x, layout.chatboxBlock.y, layout.chatboxBlock.width, layout.chatboxBlock.height);
        graphics.dispose();
        BufferedImage image = new BufferedImage(1257, 681, BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D target = image.createGraphics();
        ui.present(target);
        target.dispose();
        return image.getRGB(point.x, point.y) >>> 24;
    }

    /** An empty frame still has its flags byte, so the frame after it starts one byte later. */
    private static void decodesEmptyFrames() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {0, 1});
        out.write(0);
        out.writeBytes(new byte[] {0, 2});
        out.writeBytes(new byte[] {(byte) 0xff, 0, 0, 0, 0, (byte) 0xff});
        writeShort(out, 1);
        writeShort(out, 1);
        out.write(2);
        for (int i = 0; i < 6; i++) writeShort(out, 0);
        for (int size : new int[] {1, 0, 1, 1, 0, 1}) writeShort(out, size);
        writeShort(out, 3);
        OsrsSprite sprite = OsrsSprite.decode(out.toByteArray());
        check(sprite.frames[1].width == 0 && sprite.frames[1].argb.length == 0, "an empty frame has no pixels");
        check(sprite.frames[0].argb[0] == 0xffff0000 && sprite.frames[2].argb[0] == 0xff0000ff,
                "the frame after an empty one is read from the right place: " + Integer.toHexString(sprite.frames[2].argb[0]));
    }

    /** A frame whose alpha bytes are all 0 is opaque, and the frame after it starts behind those bytes. */
    private static void ignoresUnusedAlpha() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {2, 1, 0, 0, 0});
        out.writeBytes(new byte[] {2, 1, 1, 0, 0x40});
        out.writeBytes(new byte[] {(byte) 0xff, 0, 0});
        writeShort(out, 2);
        writeShort(out, 1);
        out.write(1);
        for (int i = 0; i < 4; i++) writeShort(out, 0);
        for (int size : new int[] {2, 2, 1, 1}) writeShort(out, size);
        writeShort(out, 2);
        OsrsSprite sprite = OsrsSprite.decode(out.toByteArray());
        check(sprite.frames[0].argb[0] == 0xffff0000 && sprite.frames[0].argb[1] == 0,
                "only palette index 0 is see-through when no alpha byte is set");
        check(sprite.frames[1].argb[0] == 0x00ff0000 && sprite.frames[1].argb[1] == 0x40ff0000,
                "a frame with some alpha keeps all of it");
    }

    /**
     * Two frames: 2x2 by rows at (1, 0) using palette colours 1 (red) and 2 (black), and 2x2 by columns with alpha
     * at (0, 1). The largest frame size is 4x3.
     */
    private static byte[] spriteGroup() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0);
        out.writeBytes(new byte[] {1, 0, 2, 1});
        out.write(3);
        out.writeBytes(new byte[] {1, 2, 0, 1});
        out.writeBytes(new byte[] {0x40, (byte) 0x80, 0x10, (byte) 0xff});
        out.writeBytes(new byte[] {(byte) 0xff, 0, 0, 0, 0, 0});
        writeShort(out, 4);
        writeShort(out, 3);
        out.write(2);
        writeShort(out, 1);
        writeShort(out, 0);
        writeShort(out, 0);
        writeShort(out, 1);
        writeShort(out, 2);
        writeShort(out, 2);
        writeShort(out, 2);
        writeShort(out, 2);
        writeShort(out, 2);
        return out.toByteArray();
    }

    private static void reducesManyColoursToAPalette() {
        int width = 40, height = 20;
        int[] argb = new int[width * height];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = i % 13 == 0 ? 0 : 0xff000000 | (i * 37 % 256) << 16 | (i * 11 % 256) << 8 | i % 256;
        }
        IndexedSprite sprite = OsrsSprite.Palette.indexed(argb, width, height, width, height, 0, 0);
        check(sprite.pixelColours_1517.length <= 256, "at most 255 colours and see-through");
        int worst = 0;
        for (int i = 0; i < argb.length; i++) {
            int index = sprite.pixels_1516[i] & 0xff;
            if (argb[i] == 0) {
                check(index == 0, "see-through pixels use index 0");
                continue;
            }
            check(index != 0, "drawn pixels never use index 0");
            int colour = sprite.pixelColours_1517[index];
            for (int shift = 0; shift <= 16; shift += 8) {
                worst = Math.max(worst, Math.abs((colour >> shift & 0xff) - (argb[i] >> shift & 0xff)));
            }
        }
        check(worst <= 48, "reduced colours stay close to the originals, worst channel error " + worst);

        int[] few = {0, 0xff102030, 0xff102030, 0x7f405060};
        IndexedSprite exact = OsrsSprite.Palette.indexed(few, 2, 2, 5, 6, 1, 2);
        check(exact.pixelColours_1517.length == 2 && exact.pixelColours_1517[1] == 0x102030,
                "few colours are kept exactly and half see-through pixels are left out");
        check(exact.width_1522 == 5 && exact.height_1523 == 6 && exact.offsetX_1520 == 1 && exact.offsetY_1521 == 2,
                "indexed sprites keep their box and offset");
    }

    private static void readsCacheFolders() throws IOException {
        Path folder = Files.createTempDirectory("luna-newer-cache");
        try {
            byte[] sprite = spriteGroup();
            byte[] large = new byte[1500];
            for (int i = 0; i < large.length; i++) large[i] = (byte) i;
            byte[] table = referenceTable(7, Map.of(0, "compass", 3, "magicon,0", 70000, "orb_frame,1"));
            writeCache(folder, Map.of(0, gzip(sprite), 3, stored(sprite), 4, stored(large), 70000, gzip(sprite)),
                    gzip(table));

            try (OsrsSpriteCache cache = OsrsSpriteCache.open(folder)) {
                check(cache.contains("compass") && cache.contains("MAGICON,0") && !cache.contains("magicon"),
                        "groups are found by their name, ignoring case");
                check(cache.sprite("compass").frames.length == 2, "gzip groups are unpacked and decoded");
                check(cache.sprite("magicon,0").maxWidth == 4, "stored groups are decoded");
                check(cache.sprite("orb_frame,1").frames.length == 2, "groups past 65535 use the wide sector header");
                check(cache.sprite("missing") == null, "an unknown name has no sprite");
            }
            try (RandomAccessFile data = new RandomAccessFile(folder.resolve("main_file_cache.dat2").toFile(), "r");
                 RandomAccessFile index = new RandomAccessFile(folder.resolve("main_file_cache.idx8").toFile(), "r")) {
                byte[] read = OsrsCache.unpack(OsrsCache.read(data, index, 8, 4));
                check(java.util.Arrays.equals(read, large), "a group spread over several sectors is read whole");
                check(OsrsCache.read(data, index, 8, 2) == null, "an empty index entry has no group");
            }

            byte[] protocol6 = referenceTable(6, Map.of(5, "mapback"));
            check(OsrsCache.readTable(protocol6).names().get("mapback".hashCode()) == 5,
                    "older reference tables with short group ids are read");

            boolean missing = false;
            try {
                OsrsSpriteCache.open(folder.resolve("nothing"));
            } catch (IOException expected) {
                missing = true;
            }
            check(missing, "a folder without a cache is reported");
        } finally {
            delete(folder);
        }
    }

    private static void rejectsBrokenSectorChains() throws IOException {
        Path folder = Files.createTempDirectory("luna-broken-cache");
        try {
            byte[] table = referenceTable(7, Map.of(0, "compass"));
            writeCache(folder, Map.of(0, gzip(spriteGroup())), gzip(table));
            // point the sprite's sector at the reference table's sector, which belongs to index 255
            try (RandomAccessFile index = new RandomAccessFile(folder.resolve("main_file_cache.idx8").toFile(), "rw");
                 RandomAccessFile reference = new RandomAccessFile(folder.resolve("main_file_cache.idx255").toFile(), "r")) {
                byte[] entry = new byte[6];
                reference.seek(8 * 6);
                reference.readFully(entry);
                index.seek(3);
                index.write(entry, 3, 3);
            }
            try (OsrsSpriteCache cache = OsrsSpriteCache.open(folder)) {
                boolean rejected = false;
                try {
                    cache.sprite("compass");
                } catch (IOException expected) {
                    rejected = true;
                }
                check(rejected, "a sector of another group is not read as this one");
            }
        } finally {
            delete(folder);
        }
    }

    private static void findsTabStones() {
        check(ModernSprites.tabAt(522, 168) == 0 && ModernSprites.tabAt(559, 203) == 0, "the first top stone");
        check(ModernSprites.tabAt(560, 168) == 1 && ModernSprites.tabAt(762, 190) == 6, "the next and the last top stones");
        check(ModernSprites.tabAt(522, 466) == 7 && ModernSprites.tabAt(700, 501) == 12 && ModernSprites.tabAt(762, 480) == 13,
                "the bottom stones");
        check(ModernSprites.tabAt(521, 180) == -1 && ModernSprites.tabAt(763, 180) == -1
                && ModernSprites.tabAt(600, 167) == -1 && ModernSprites.tabAt(600, 205) == -1
                && ModernSprites.tabAt(600, 204) == 2 && ModernSprites.tabAt(600, 502) == 9
                && ModernSprites.tabAt(600, 465) == -1 && ModernSprites.tabAt(600, 300) == -1,
                "points beside the stones pick no tab");

        ModernSprites sprites = new ModernSprites();
        check(sprites.tabStoneX(0) == 6 && sprites.tabY(0) == 8, "the top stones sit in the top tab panel");
        check(sprites.tabIconX(8) == 64 && sprites.tabY(8) == 0, "the bottom icons sit in the bottom tab panel");
        int backgroundRows = ModernSprites.CHAT_BUTTONS_BACKGROUND_ROWS;
        check(backgroundRows == 6, "the moved chat buttons panel starts with six rows of chatbox border");
        boolean[] background = ModernSprites.chatButtonsBackground(496, 50);
        check(background[495 + (backgroundRows - 1) * 496] && !background[backgroundRows * 496],
                "only the rows above the stone strip are background");
        check(ModernSprites.CHAT_CORNER_BACKGROUND_ROWS == 14, "the chatbox corner shows chatbox border above the stone strip");
        RgbSprite plain = new RgbSprite(2, 2);
        check(sprites.interfaceSprite(plain) == plain, "the 377 art is drawn while the newer art is off");
    }

    private static void orbArtworkStaysInItsArea() {
        StatusOrbs.Artwork artwork = new StatusOrbs.Artwork();
        artwork.frame = solid(57, 34, 0x303030);
        artwork.empty = solid(26, 26, 0x101010);
        for (int orb = 0; orb < StatusOrbs.COUNT; orb++) {
            artwork.filler[orb] = solid(26, 26, 0xc00000 + orb);
            artwork.icon[orb] = solid(10, 10, 0xffffff);
            artwork.icon[orb].attrib_492 = artwork.icon[orb].attrib_1493 = 8;
        }
        check(artwork.complete(), "a full set of orb sprites is complete");
        StatusOrbs.Artwork partial = new StatusOrbs.Artwork();
        partial.frame = artwork.frame;
        check(!partial.complete(), "a set without fillers is not used");

        Rectangle bounds = StatusOrbs.BOUNDS;
        StatusOrbs.useArtworkLayout(true);
        try {
            for (boolean spacious : new boolean[] {false, true}) {
                Rectangle area = StatusOrbs.bounds(spacious);
                int[] hits = new int[StatusOrbs.COUNT];
                for (int y = area.y - 5; y < area.y + area.height + 5; y++) {
                    for (int x = area.x - 5; x < area.x + area.width + 5; x++) {
                        int orb = StatusOrbs.orbAt(x, y, spacious);
                        if (orb == -1) continue;
                        hits[orb]++;
                        check(area.contains(x, y), "every newer orb point is inside the orb bounds");
                    }
                }
                for (int orb = 0; orb < StatusOrbs.COUNT; orb++) {
                    check(hits[orb] > 500, "newer orb " + orb + " has a usable hit area");
                }
                check(StatusOrbs.orbAt(98, 80, spacious) == -1, "the middle of the minimap is not an orb");
            }

            ClientLayout fixed = ClientLayout.create(false, 765, 503, true);
            check(!fixed.orbs.intersects(fixed.tabIconsTop) && !fixed.orbs.intersects(fixed.viewport),
                    "newer orbs stay clear of the tabs and the game view");

            StatusOrbs orbs = new StatusOrbs();
            orbs.setArtwork(artwork);
            orbs.update(StatusOrbs.HITPOINTS, 99, 99, false, true);
            orbs.update(StatusOrbs.PRAYER, 0, 99, false, true);
            orbs.update(StatusOrbs.SPECIAL, 50, 100, false, false);
            int width = bounds.width, height = bounds.height, originX = -bounds.x, originY = -bounds.y;
            int[] pixels = new int[width * height];
            java.util.Arrays.fill(pixels, ResizableUi.TRANSPARENT_PIXEL);
            orbs.drawArtwork(pixels, width, height, originX, originY, -1, null, false);
            int drawn = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    if (pixels[x + y * width] != ResizableUi.TRANSPARENT_PIXEL) drawn++;
                }
            }
            check(drawn > 4 * 1500, "every newer orb frame is drawn: " + drawn);
            // low in the filler, clear of the icon: hitpoints full shows its filler, prayer empty shows the empty sprite
            int hitpoints = pixels[originX + 11 - 10 + (originY + 49 + 11) * width];
            int prayer = pixels[originX + 11 - 10 + (originY + 79 - 11) * width];
            check(hitpoints == 0xc00000, "a full orb shows its filler: " + Integer.toHexString(hitpoints));
            check(prayer == 0x101010, "an empty orb shows the empty sprite: " + Integer.toHexString(prayer));
            int special = pixels[originX + 43 - 10 + (originY + 139 + 11) * width];
            check((special >> 16 & 0xff) == (special & 0xff), "an orb that cannot be used is grey: " + Integer.toHexString(special));

            orbs.setPoisoned(true);
            java.util.Arrays.fill(pixels, ResizableUi.TRANSPARENT_PIXEL);
            orbs.drawArtwork(pixels, width, height, originX, originY, -1, null, false);
            check(pixels[originX + 11 - 10 + (originY + 49 + 11) * width] == 0xc00000,
                    "without a poisoned filler a poisoned orb keeps the plain one");
            artwork.poisonedFiller = solid(26, 26, 0x00a000);
            orbs.drawArtwork(pixels, width, height, originX, originY, -1, null, false);
            check(pixels[originX + 11 - 10 + (originY + 49 + 11) * width] == 0x00a000,
                    "a poisoned hitpoints orb shows the poisoned filler");
            check(pixels[originX + 11 - 10 + (originY + 79 - 11) * width] == 0x101010, "poison leaves the prayer orb alone");
            orbs.setVenomed(true);
            orbs.drawArtwork(pixels, width, height, originX, originY, -1, null, false);
            check(pixels[originX + 11 - 10 + (originY + 49 + 11) * width] == 0x00a000,
                    "without a venom filler an orb with venom shows the poisoned one");
            artwork.venomedFiller = solid(26, 26, 0x005030);
            orbs.drawArtwork(pixels, width, height, originX, originY, -1, null, false);
            check(pixels[originX + 11 - 10 + (originY + 49 + 11) * width] == 0x005030,
                    "a hitpoints orb with venom shows the venom filler");
            orbs.setVenomed(false);
            orbs.setPoisoned(false);
            orbs.drawArtwork(pixels, width, height, originX, originY, -1, null, false);
            check(pixels[originX + 11 - 10 + (originY + 49 + 11) * width] == 0xc00000, "a cured orb shows its filler");

            Rectangle wide = StatusOrbs.SPACIOUS_BOUNDS;
            int[] spread = new int[wide.width * wide.height];
            java.util.Arrays.fill(spread, ResizableUi.TRANSPARENT_PIXEL);
            orbs.drawArtwork(spread, wide.width, wide.height, -wide.x, -wide.y, -1, null, true);
            for (int orb = 0; orb < StatusOrbs.COUNT; orb++) {
                // low in the filler, where every newer orb draws a filler or the empty sprite
                int x = -wide.x + StatusOrbs.centreX(orb, true) - 10, y = -wide.y + StatusOrbs.centreY(orb, true) + 11;
                check(StatusOrbs.orbAt(x + wide.x, y + wide.y, true) == orb
                                && spread[x + y * wide.width] != ResizableUi.TRANSPARENT_PIXEL,
                        "spacious newer orb " + orb + " is drawn where it is hit");
            }
        } finally {
            StatusOrbs.useArtworkLayout(false);
        }
    }

    /** True when a sprite's drawn pixels are on average more green than red or blue. */
    private static boolean greenest(RgbSprite sprite) {
        long red = 0, green = 0, blue = 0;
        for (int pixel : sprite.pixels_1489) {
            if (pixel == 0) continue;
            red += pixel >> 16 & 0xff;
            green += pixel >> 8 & 0xff;
            blue += pixel & 0xff;
        }
        return green > red && green > blue;
    }

    /** True when a sprite's drawn pixels are on average more than twice as red as green or blue. */
    private static boolean reddest(RgbSprite sprite) {
        long red = 0, green = 0, blue = 0;
        for (int pixel : sprite.pixels_1489) {
            red += pixel >> 16 & 0xff;
            green += pixel >> 8 & 0xff;
            blue += pixel & 0xff;
        }
        return red > 2 * green && red > 2 * blue;
    }

    /** Checks a real newer cache when one is given, and saves the painted frame for a look. */
    /**
     * The world map orb is the newer game's ring with its globe drawn over the middle: the globe's see-through pixels
     * keep the ring, and the button draws the result inside its own box.
     */
    private static void layersTheWorldMapOrb() {
        RgbSprite ring = new RgbSprite(30, 30), globe = new RgbSprite(22, 22);
        java.util.Arrays.fill(ring.pixels_1489, 0x111111);
        ring.pixels_1489[0] = 0;
        java.util.Arrays.fill(globe.pixels_1489, 0x2266aa);
        globe.pixels_1489[0] = 0;
        RgbSprite orb = ModernSprites.layered(ring, globe);
        check(orb.width_1490 == 30 && orb.height_1491 == 30 && orb.width_1494 == 30, "the orb keeps the ring's size");
        check(orb.pixels_1489[0] == 0 && orb.pixels_1489[3 + 3 * 30] == 0x111111, "the ring shows outside the globe");
        check(orb.pixels_1489[4 + 4 * 30] == 0x111111, "a see-through globe pixel keeps the ring under it");
        check(orb.pixels_1489[5 + 4 * 30] == 0x2266aa && orb.pixels_1489[25 + 25 * 30] == 0x2266aa
                        && orb.pixels_1489[26 + 26 * 30] == 0x111111,
                "the globe sits 4 pixels in from each side");
        check(ring.pixels_1489[15 + 15 * 30] == 0x111111, "the ring itself is left alone");

        MinimapButton button = MinimapButton.WORLD_MAP;
        int width = ClientLayout.MINIMAP_WIDTH, height = ClientLayout.MINIMAP_HEIGHT;
        int[] pixels = new int[width * height];
        button.draw(pixels, width, height, 0, 0, false, false, new RgbSprite[] {orb, orb, orb, orb});
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean inBox = x >= button.left && y >= button.top && x < button.left + button.size
                        && y < button.top + button.size;
                check(inBox || pixels[x + y * width] == 0, "the orb draws only inside its box, at " + x + "," + y);
            }
        }
        check(pixels[button.left + 15 + (button.top + 15) * width] == 0x2266aa
                        && pixels[width - 1 + (height - 1) * width] == 0x111111,
                "the orb fills the minimap panel's bottom right corner");
    }

    private static void realCache() throws IOException {
        String configured = System.getenv("LUNA_MODERN_SPRITE_CACHE");
        if (configured == null || configured.isBlank()) {
            System.out.println("ModernSpritesTest: set LUNA_MODERN_SPRITE_CACHE to also check a real newer cache");
            return;
        }
        try (OsrsSpriteCache cache = OsrsSpriteCache.open(Path.of(configured))) {
            int[] frame = ModernSprites.paintFrame(cache);
            ClientLayout fixed = ClientLayout.create(false, 765, 503, false);
            for (Rectangle panel : new Rectangle[] {fixed.inventory, fixed.chatbox, fixed.chatButtons, fixed.tabIconsTop,
                    fixed.tabIconsBottom}) {
                for (int y = panel.y; y < panel.y + panel.height; y++) {
                    for (int x = panel.x; x < panel.x + panel.width; x++) {
                        check(OsrsSprite.opaque(frame[x + y * 765]), "the newer frame covers " + panel + " at " + x + "," + y);
                    }
                }
            }
            check(!OsrsSprite.opaque(frame[fixed.minimap.x + 90 + (fixed.minimap.y + 80) * 765]),
                    "the middle of the minimap cover is see-through");
            StatusOrbs.Artwork orbs = ModernSprites.readOrbs(cache);
            check(orbs != null, "the cache has every orb sprite");
            check(orbs.poisonedFiller != null && greenest(orbs.poisonedFiller), "the poisoned filler is green");
            check(!greenest(orbs.filler[StatusOrbs.HITPOINTS]), "the plain hitpoints filler is not");
            RgbSprite[] xpButton = ModernSprites.readXpButton(cache);
            check(xpButton != null && xpButton.length == 4, "the cache has the XP drops button");
            for (int state = 0; state < xpButton.length; state++) {
                RgbSprite sprite = xpButton[state];
                check(sprite != null && sprite.width_1494 == MinimapButton.SIZE && sprite.height_1495 == MinimapButton.SIZE
                                && sprite.attrib_492 >= 0 && sprite.attrib_1493 >= 0
                                && sprite.attrib_492 + sprite.width_1490 <= MinimapButton.SIZE
                                && sprite.attrib_1493 + sprite.height_1491 <= MinimapButton.SIZE,
                        "XP drops button sprite " + state + " fills the button's box and stays inside it");
                for (int other = 0; other < state; other++) {
                    check(!java.util.Arrays.equals(sprite.pixels_1489, xpButton[other].pixels_1489),
                            "XP drops button sprites " + other + " and " + state + " differ");
                }
            }
            RgbSprite[] xpCounter = ModernSprites.readXpCounter(cache);
            check(xpCounter != null && xpCounter.length == XpCounter.ART_COUNT, "the cache has the XP counter's sprites");
            RgbSprite counterStone = xpCounter[XpCounter.STONE], totalIcon = xpCounter[XpCounter.TOTAL_ICON];
            check(counterStone.width_1490 == 88 && counterStone.height_1491 == 60 && counterStone.attrib_492 == 0
                            && counterStone.attrib_1493 == 0,
                    "the stone is a whole 88 by 60 tile");
            for (int colour : counterStone.pixels_1489) check(colour != 0, "the stone has no holes");
            check(totalIcon.width_1494 == 25 && totalIcon.height_1495 == 25, "the total icon has the size of a skill icon");
            RgbSprite[] worldMap = ModernSprites.readWorldMapButton(cache);
            check(worldMap != null && worldMap.length == 4, "the cache has the world map orb");
            int size = MinimapButton.WORLD_MAP_SIZE, middle = size / 2;
            for (int state = 0; state < worldMap.length; state++) {
                RgbSprite sprite = worldMap[state];
                check(sprite.width_1490 == size && sprite.height_1491 == size && sprite.attrib_492 == 0
                                && sprite.attrib_1493 == 0,
                        "world map orb sprite " + state + " fills the button's 30 pixel box");
                check(sprite.pixels_1489[0] == 0 && sprite.pixels_1489[size * size - 1] == 0,
                        "the orb's corners are see-through");
                check(sprite.pixels_1489[middle + middle * size] != 0 && sprite.pixels_1489[middle] != 0,
                        "the globe fills the middle and the ring the edge");
            }
            check(!java.util.Arrays.equals(worldMap[MinimapButton.PLAIN].pixels_1489,
                            worldMap[MinimapButton.HOVERED].pixels_1489),
                    "the hovered globe differs from the plain one");
            check(worldMap[MinimapButton.ACTIVE] == worldMap[MinimapButton.PLAIN]
                            && worldMap[MinimapButton.ACTIVE_HOVERED] == worldMap[MinimapButton.HOVERED],
                    "the orb looks the same with the pop out open");
            RgbSprite[] equipment = ModernSprites.readEquipmentButtons(cache);
            check(equipment != null && equipment.length == EquipmentButtons.ART_COUNT,
                    "the cache has the equipment tab buttons");
            for (int art = 0; art < equipment.length; art++) {
                RgbSprite sprite = equipment[art];
                int box = art < EquipmentButtons.ART_ICONS ? 9 : 32;
                check(sprite.width_1494 == box && sprite.height_1495 == box && sprite.attrib_492 >= 0
                                && sprite.attrib_1493 >= 0 && sprite.attrib_492 + sprite.width_1490 <= box
                                && sprite.attrib_1493 + sprite.height_1491 <= box,
                        "equipment tab button sprite " + art + " fills a " + box + " pixel box and stays inside it");
            }
            for (int piece = 0; piece < EquipmentButtons.BORDER_PIECES; piece++) {
                check(!java.util.Arrays.equals(equipment[EquipmentButtons.ART_BORDER + piece].pixels_1489,
                                equipment[EquipmentButtons.ART_HOVERED_BORDER + piece].pixels_1489),
                        "the hovered border piece " + piece + " differs");
            }
            RgbSprite[] retaliate = ModernSprites.readAutoRetaliate(cache);
            check(retaliate != null && retaliate.length == 2, "the cache has the auto retaliate icons");
            for (RgbSprite sprite : retaliate) {
                check(sprite.width_1494 == 26 && sprite.height_1495 == 39, "an auto retaliate icon is 26 by 39 pixels");
            }
            for (int tab = 0; tab < ModernSprites.TABS; tab++) {
                check(tab == 7 || cache.contains("side_icons," + tab), "the cache has the icon of tab " + tab);
            }
            check(cache.contains("side_icons,19"), "the cache has the magic icon of the ancient spellbook");
            for (int stone = 0; stone < 5; stone++) {
                OsrsSprite highlight = cache.sprite("side_stone_highlights," + stone);
                check(highlight != null && reddest(highlight.toRgbSprite(0)), "tab stone highlight " + stone + " is red");
            }
            int[] resizable = ModernSprites.paintResizableSidebar(cache, frame);
            Rectangle block = fixed.inventoryBlock;
            int[][] rows = ModernSprites.outlineRows(resizable, block);
            for (int y = 0; y < 8; y++) check(rows[y] == null, "nothing is drawn above the resizable tab rows");
            for (int y = 45; y < 306; y++) {
                for (int x = fixed.inventory.x - block.x; x < fixed.inventory.x - block.x + fixed.inventory.width; x++) {
                    check(OsrsSprite.opaque(resizable[block.x + x + (block.y + y) * 765]), "the resizable inventory is covered");
                }
            }
            for (int tab = 0; tab < ModernSprites.TABS; tab++) {
                int x = ModernSprites.tabStoneCentreX(tab) - block.x, y = (tab < 7 ? 186 : 484) - block.y;
                check(OsrsSprite.opaque(resizable[block.x + x + (block.y + y) * 765]), "tab stone " + tab + " is drawn");
            }
            check(!OsrsSprite.opaque(resizable[block.x + 2 + (block.y + 30) * 765]), "left of the top row is see-through");
            BufferedImage sidebar = new BufferedImage(block.width, block.height, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < block.height; y++) {
                for (int x = 0; x < block.width; x++) sidebar.setRGB(x, y, resizable[block.x + x + (block.y + y) * 765]);
            }
            ImageIO.write(sidebar, "png", Path.of("modern-sidebar.png").toFile());
            BufferedImage image = new BufferedImage(765, 503, BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, 765, 503, frame, 0, 765);
            ImageIO.write(image, "png", Path.of("modern-frame.png").toFile());
            System.out.println("ModernSpritesTest: painted the newer frame to " + Path.of("modern-frame.png").toAbsolutePath());
        }
    }

    private static RgbSprite solid(int width, int height, int colour) {
        RgbSprite sprite = new RgbSprite(width, height);
        java.util.Arrays.fill(sprite.pixels_1489, colour);
        return sprite;
    }

    private static byte[] referenceTable(int protocol, Map<Integer, String> names) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(protocol);
        if (protocol >= 6) writeInt(out, 1);
        out.write(1);
        Integer[] groups = names.keySet().stream().sorted().toArray(Integer[]::new);
        writeSmart(out, protocol, groups.length);
        int previous = 0;
        for (int group : groups) {
            writeSmart(out, protocol, group - previous);
            previous = group;
        }
        for (int group : groups) writeInt(out, names.get(group).hashCode());
        for (int ignored : groups) writeInt(out, 0);
        for (int ignored : groups) writeInt(out, 0);
        // one file with id 0 in every group
        for (int ignored : groups) writeSmart(out, protocol, 1);
        for (int ignored : groups) writeSmart(out, protocol, 0);
        return out.toByteArray();
    }

    private static void writeSmart(ByteArrayOutputStream out, int protocol, int value) {
        if (protocol >= 7 && value >= 0x8000) writeInt(out, value | 0x80000000);
        else writeShort(out, value);
    }

    /** Writes a cache folder: the sprite groups in index 8, and its reference table in index 255. */
    private static void writeCache(Path folder, Map<Integer, byte[]> groups, byte[] table) throws IOException {
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        data.write(new byte[520], 0, 520);
        int largest = groups.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);
        byte[] spriteIndex = new byte[(largest + 1) * 6];
        for (Map.Entry<Integer, byte[]> group : groups.entrySet()) {
            writeEntry(spriteIndex, group.getKey(), group.getValue().length, data.size() / 520);
            writeSectors(data, 8, group.getKey(), group.getValue());
        }
        byte[] referenceIndex = new byte[9 * 6];
        writeEntry(referenceIndex, 8, table.length, data.size() / 520);
        writeSectors(data, 255, 8, table);
        Files.write(folder.resolve("main_file_cache.dat2"), data.toByteArray());
        Files.write(folder.resolve("main_file_cache.idx8"), spriteIndex);
        Files.write(folder.resolve("main_file_cache.idx255"), referenceIndex);
    }

    private static void writeEntry(byte[] index, int group, int size, int sector) {
        int at = group * 6;
        index[at] = (byte) (size >> 16);
        index[at + 1] = (byte) (size >> 8);
        index[at + 2] = (byte) size;
        index[at + 3] = (byte) (sector >> 16);
        index[at + 4] = (byte) (sector >> 8);
        index[at + 5] = (byte) sector;
    }

    private static void writeSectors(ByteArrayOutputStream data, int indexId, int group, byte[] bytes) {
        boolean wide = group > 0xffff;
        int header = wide ? 10 : 8, capacity = 520 - header;
        int sectors = (bytes.length + capacity - 1) / capacity;
        int first = data.size() / 520;
        for (int part = 0; part < sectors; part++) {
            int next = part == sectors - 1 ? 0 : first + part + 1;
            if (wide) writeInt(data, group);
            else writeShort(data, group);
            writeShort(data, part);
            data.write(next >> 16);
            data.write(next >> 8);
            data.write(next);
            data.write(indexId);
            int length = Math.min(capacity, bytes.length - part * capacity);
            data.write(bytes, part * capacity, length);
            data.write(new byte[capacity - length], 0, capacity - length);
        }
    }

    private static byte[] gzip(byte[] bytes) throws IOException {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(compressed)) {
            out.write(bytes);
        }
        ByteArrayOutputStream container = new ByteArrayOutputStream();
        container.write(2);
        writeInt(container, compressed.size());
        writeInt(container, bytes.length);
        container.writeBytes(compressed.toByteArray());
        writeShort(container, 1);
        return container.toByteArray();
    }

    private static byte[] stored(byte[] bytes) {
        ByteArrayOutputStream container = new ByteArrayOutputStream();
        container.write(0);
        writeInt(container, bytes.length);
        container.writeBytes(bytes);
        return container.toByteArray();
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write(value >> 8);
        out.write(value);
    }

    private static void writeInt(ByteArrayOutputStream out, int value) {
        out.write(value >> 24);
        out.write(value >> 16);
        out.write(value >> 8);
        out.write(value);
    }

    private static void delete(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
