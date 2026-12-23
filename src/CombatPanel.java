import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * The combat options, laid out as the newer game has them: the weapon's name and the player's combat level centred at
 * the top, the attack styles in a grid of two columns, the auto retaliate button, and the special attack bar.
 * <p>
 * The server still shows one of the 377 attack style tabs, a different interface for each kind of weapon. The panel
 * reads the styles, their icons and their widget ids from that interface and is drawn in its place, so a click sends
 * the same button as before. Any interface with buttons that choose the attack style counts as such a tab, and other
 * interfaces on the combat tab, such as the autocast spell lists, are drawn as they are.
 * <p>
 * A staff has its three styles in one column and two more buttons beside them: autocast on or off, and the spell.
 * <p>
 * Positions are relative to the top left corner of the side panel and come from the newer game's combat interface.
 */
final class CombatPanel {

    /** The side tab of the combat options. */
    static final int TAB = 0;

    /** What can be clicked. The first four are the attack styles in the order of their varp values. */
    static final int NONE = -1, AUTO_RETALIATE = 4, SPECIAL_ATTACK = 5, AUTOCAST = 6, CHOOSE_SPELL = 7, COUNT = 8;
    static final int MAX_STYLES = 4;

    /** The varp that holds the chosen attack style, and the one whose first bit is on while autocasting. */
    static final int STYLE_VARP = 43, AUTOCAST_VARP = 108;
    /** The varp of the auto retaliate setting: 0 is on and 1 is off. */
    static final int AUTO_RETALIATE_VARP = 172;
    /** The buttons of the player controls tab that turn auto retaliate on and off, which the panel's button clicks. */
    static final int AUTO_RETALIATE_ON_BUTTON = 150, AUTO_RETALIATE_OFF_BUTTON = 151;
    /** From this value of the autocast varp on, a spell is chosen. */
    private static final int AUTOCAST_SPELL_CHOSEN = 2;

    /** Interface script ops: the value of a varp, and one bit of a varp. */
    private static final int VARP_OP = 5, VARP_BIT_OP = 13;

    private static final int WIDTH = 190, CENTRE = WIDTH / 2;
    private static final int NAME_HEIGHT = 30, NAME_WIDTH = 180, LEVEL_TOP = 26;
    private static final int LEFT_COLUMN = 20, RIGHT_COLUMN = 99, STYLES_TOP = 45, STYLE_WIDTH = 71;
    private static final int STYLE_HEIGHT = 47, STYLE_GAP = 7;
    private static final int STAFF_STYLE_HEIGHT = 32, STAFF_STYLE_GAP = 4;
    /** The spell buttons fill the height of a staff's three styles. */
    private static final int SPELL_HEIGHT = 50, SPELL_GAP = 4;
    private static final Rectangle AUTO_RETALIATE_BOUNDS = new Rectangle(LEFT_COLUMN, 153, 150, 44);
    private static final Rectangle SPECIAL_BOUNDS = new Rectangle(LEFT_COLUMN, 204, 150, 28);
    /** The energy bar inside the special attack button: its margin, and its height without the outline. */
    private static final int BAR_MARGIN = 2, BAR_HEIGHT = 12;

    /** How far icons and labels are from the middle of a button, for the tall buttons and for a staff's styles. */
    private static final int ICON_SHIFT = -6, LABEL_SHIFT = 7, STAFF_ICON_SHIFT = -1, STAFF_LABEL_SHIFT = 3;
    /** Where the auto retaliate icon is in its button, and the middle of the text beside it. */
    private static final int RETALIATE_ICON_X = 7, RETALIATE_ICON_Y = 3, RETALIATE_ICON_WIDTH = 26,
            RETALIATE_ICON_HEIGHT = 39, RETALIATE_TEXT_CENTRE = 92;

    static final int TEXT = 0xff981f;
    static final int BAR_EMPTY = 0x730606, BAR_FILLED = 0x397d3b, BAR_OUTLINE = 0x2c2a23;
    static final int SPECIAL_TEXT = 0x10, SPECIAL_ACTIVE_TEXT = 0xffff00;

    /** The pixels at each end of a button face that keep their place when the face is drawn at another size. */
    private static final int FACE_CORNER = 6;
    /** How deep the search of a tab follows nested layers. */
    private static final int MAX_DEPTH = 4;
    /** The rows at the top of a tab that hold the weapon's name, to the right of the label in front of it. */
    private static final int NAME_ROWS = 20;
    /** The text of the name line until the server sends one. */
    private static final String NO_NAME = "%1";

    /** An attack style: the button that chooses it, the varp value it stands for, and what the tab says about it. */
    record Style(int button, int value, String name, List<String> details, RgbSprite icon) { }

    /** A widget of the tab with its place in the tab. */
    private record Placed(JagInterface widget, int x, int y) {
        boolean covers(Placed other) {
            int middleX = other.x + other.widget.width / 2, middleY = other.y + other.widget.height / 2;
            return middleX >= x && middleY >= y && middleX < x + widget.width && middleY < y + widget.height;
        }
    }

    /** What the panel shows that changes in play. */
    static final class State {
        int combatLevel;
        /** The value of {@link #STYLE_VARP}. */
        int style;
        boolean autoRetaliate;
        boolean autocast;
        /** The icon of the chosen autocast spell, or null when none is chosen or its icon is unknown. */
        RgbSprite spellIcon;
        /** Special attack energy from 0 to 100, and whether the next attack is a special one. */
        int specialEnergy;
        boolean specialActive;
    }

    /** The fonts and icons the panel is drawn with, and how a 377 sprite is swapped for its newer version. */
    static final class Look {
        JagFont small, medium, title;
        UnaryOperator<RgbSprite> art = UnaryOperator.identity();
        /** The auto retaliate icon of the newer art while it is off and on, or null to draw the combat icon. */
        RgbSprite[] retaliateIcons;
        IndexedSprite combatIcon, spellbookIcon;
    }

    private record FaceKey(RgbSprite face, int width, int height) { }

    /** Button faces at the sizes of the panel. Sprites compare by identity, so each look has its own. */
    private static final Map<FaceKey, RgbSprite> FACES = new HashMap<>();

    /** The interface read last and its panel, so an interface is only searched again when it was parsed again. */
    private static JagInterface cachedRoot;
    private static CombatPanel cachedPanel;

    private final List<Style> styles;
    private final RgbSprite face, selectedFace, autocastIcon;
    private final int nameLine;
    private final int specialBar, specialButton;
    private final int autocastButton, chooseSpellButton, spellLine;

    private CombatPanel(List<Style> styles, RgbSprite face, RgbSprite selectedFace, RgbSprite autocastIcon,
                        int nameLine, int specialBar, int specialButton, int autocastButton, int chooseSpellButton,
                        int spellLine) {
        this.styles = styles;
        this.face = face;
        this.selectedFace = selectedFace;
        this.autocastIcon = autocastIcon;
        this.nameLine = nameLine;
        this.specialBar = specialBar;
        this.specialButton = specialButton;
        this.autocastButton = autocastButton;
        this.chooseSpellButton = chooseSpellButton;
        this.spellLine = spellLine;
    }

    /** The panel for an interface on the combat tab, or null when the interface is no attack style tab. */
    static CombatPanel of(JagInterface root) {
        if (root != cachedRoot) {
            cachedPanel = root == null ? null : read(root);
            cachedRoot = root;
        }
        return cachedPanel;
    }

    /**
     * Reads the parts of an attack style tab. The tab has its style buttons below each other, each with an icon on it
     * and lines of text beside it: the name of the style, then what it does in brackets.
     */
    static CombatPanel read(JagInterface root) {
        List<Placed> widgets = new ArrayList<>();
        int[] special = {-1, -1};
        collect(root, 0, 0, widgets, special, 0);

        List<Placed> buttons = new ArrayList<>();
        Placed autocast = null, name = null;
        int chooseSpell = -1;
        for (Placed placed : widgets) {
            JagInterface widget = placed.widget;
            if (isStyleButton(widget)) {
                buttons.add(placed);
            } else if (widget.type == 5 && widget.anInt289 == 5 && reads(widget, VARP_BIT_OP, AUTOCAST_VARP)) {
                autocast = placed;
            } else if (widget.type == 6 && widget.anInt289 == 1) {
                chooseSpell = widget.id;
            } else if (widget.type == 4 && placed.y < NAME_ROWS && (name == null || placed.x > name.x)) {
                name = placed;
            }
        }
        if (buttons.isEmpty() || buttons.size() > MAX_STYLES) return null;

        List<Style> styles = new ArrayList<>();
        for (Placed button : buttons) {
            List<Placed> lines = new ArrayList<>();
            for (Placed placed : widgets) {
                if (isLineBeside(placed, button, buttons, autocast)) lines.add(placed);
            }
            lines.sort(Comparator.comparingInt(Placed::y));
            String styleName = "";
            List<String> details = new ArrayList<>();
            for (Placed line : lines) {
                String text = line.widget.aString230;
                if (text.startsWith("(")) details.add(text);
                else if (styleName.isEmpty()) styleName = text;
            }
            addExperience(styleName, details);
            styles.add(new Style(button.widget.id, button.widget.anIntArray256[0], styleName, List.copyOf(details),
                    iconOn(button, widgets)));
        }
        styles.sort(Comparator.comparingInt(Style::value));

        int spellLine = -1;
        if (autocast != null) {
            int bottom = -1;
            for (Placed placed : widgets) {
                // the spell's name is the last line on the autocast button's side, under "Attack with"
                if (placed.widget.type == 4 && placed.y >= autocast.y && placed.y > bottom
                        && placed.y < autocast.y + autocast.widget.height - placed.widget.height / 2) {
                    bottom = placed.y;
                    spellLine = placed.widget.id;
                }
            }
        }
        JagInterface first = buttons.get(0).widget;
        return new CombatPanel(List.copyOf(styles), first.aClass50_Sub1_Sub1_Sub1_212, first.aClass50_Sub1_Sub1_Sub1_245,
                autocast == null ? null : iconOn(autocast, widgets), name == null ? -1 : name.widget.id, special[0], special[1],
                autocast == null ? -1 : autocast.widget.id, autocast == null ? -1 : chooseSpell, spellLine);
    }

    /** The sprite drawn on a button, or null when it has none. */
    private static RgbSprite iconOn(Placed button, List<Placed> widgets) {
        for (Placed placed : widgets) {
            if (placed.widget.type == 5 && placed.widget.anInt289 == 0 && button.covers(placed))
                return placed.widget.aClass50_Sub1_Sub1_Sub1_212;
        }
        return null;
    }

    /** The spell with a name in a spellbook, or null when the book does not have it. */
    static JagInterface findSpell(JagInterface book, String name) {
        return findSpell(book, name, 0);
    }

    private static JagInterface findSpell(JagInterface parent, String name, int depth) {
        if (depth > MAX_DEPTH || parent == null || parent.type != 0 || parent.anIntArray258 == null) return null;
        for (int id : parent.anIntArray258) {
            JagInterface child = JagInterface.forId(id);
            if (child == null) continue;
            if (child.type == 5 && child.anInt289 == 2 && name.equalsIgnoreCase(child.aString211)) return child;
            JagInterface found = findSpell(child, name, depth + 1);
            if (found != null) return found;
        }
        return null;
    }

    /** Collects the widgets of the tab, and the special attack bar's layer and button, which the server hides. */
    private static void collect(JagInterface parent, int x, int y, List<Placed> widgets, int[] special, int depth) {
        if (depth > MAX_DEPTH || parent.type != 0 || parent.anIntArray258 == null) return;
        for (int index = 0; index < parent.anIntArray258.length; index++) {
            JagInterface child = JagInterface.forId(parent.anIntArray258[index]);
            if (child == null) continue;
            if (isSpecialAttackButton(child)) {
                special[0] = parent.id;
                special[1] = child.id;
            }
            int childX = x + parent.anIntArray232[index], childY = y + parent.anIntArray276[index];
            if (child.type == 0) collect(child, childX, childY, widgets, special, depth + 1);
            else widgets.add(new Placed(child, childX, childY));
        }
    }

    static boolean isSpecialAttackButton(JagInterface widget) {
        return widget.anInt289 == 1 && widget.tooltip != null && widget.tooltip.endsWith("Special Attack");
    }

    private static boolean isStyleButton(JagInterface widget) {
        return widget.type == 5 && widget.anInt289 == 5 && reads(widget, VARP_OP, STYLE_VARP)
                && widget.anIntArray256 != null && widget.anIntArray256.length > 0;
    }

    /** True if the widget's first script starts by reading the varp with the op. */
    private static boolean reads(JagInterface widget, int op, int varp) {
        int[][] scripts = widget.anIntArrayArray234;
        return scripts != null && scripts.length > 0 && scripts[0].length > 1 && scripts[0][0] == op
                && scripts[0][1] == varp;
    }

    /** True if a text is right of the buttons, and the button is the nearest one that starts at or above it. */
    private static boolean isLineBeside(Placed line, Placed button, List<Placed> buttons, Placed autocast) {
        if (line.widget.type != 4 || line.widget.aString230 == null
                || line.x < button.x + button.widget.width - FACE_CORNER) return false;
        int top = nameTop(line);
        if (button.y > top || autocast != null && autocast.y <= top) return false;
        for (Placed other : buttons) {
            if (other.y > button.y && other.y <= top) return false;
        }
        return true;
    }

    /** A few names start a row above their button. */
    private static int nameTop(Placed line) {
        return line.y + 1;
    }

    /**
     * Adds the experience a style gives, which the 377 tabs do not say. Ranged styles have no details of their own,
     * and give ranged experience.
     */
    private static void addExperience(String name, List<String> details) {
        if (details.isEmpty()) {
            details.add("(Ranged XP)");
            if (name.equals("Longrange")) details.add("(Defence XP)");
            return;
        }
        String experience = switch (details.get(0)) {
            case "(Accurate)" -> "(Attack XP)";
            case "(Aggressive)" -> "(Strength XP)";
            case "(Defensive)" -> "(Defence XP)";
            case "(Controlled)" -> "(Shared XP)";
            default -> null;
        };
        if (experience != null) details.add(experience);
    }

    List<Style> styles() {
        return styles;
    }

    /** True for a staff, whose styles leave the right column to the autocast buttons. */
    boolean hasAutocast() {
        return autocastButton != -1;
    }

    /** The server shows the special attack bar only for a weapon that has a special attack. */
    boolean specialShown() {
        return specialBar != -1 && !JagInterface.forId(specialBar).aBoolean219;
    }

    /** The widget a click on an element stands for, or -1 for auto retaliate, which the tab has no widget for. */
    int widget(int element) {
        return switch (element) {
            case AUTO_RETALIATE, NONE -> -1;
            case SPECIAL_ATTACK -> specialButton;
            case AUTOCAST -> autocastButton;
            case CHOOSE_SPELL -> chooseSpellButton;
            default -> styles.get(element).button;
        };
    }

    /** The menu option of an element. */
    String option(int element) {
        return switch (element) {
            case AUTO_RETALIATE -> "Auto retaliate";
            case SPECIAL_ATTACK -> "Use @gre@Special Attack";
            case AUTOCAST -> "Autocast";
            case CHOOSE_SPELL -> "Choose spell";
            default -> styles.get(element).name;
        };
    }

    /** The lines of an element's tooltip, or null when it has none. */
    String[] tooltip(int element, int autocastVarp) {
        if (element == AUTOCAST) {
            String spell = spellName(autocastVarp);
            return new String[] {spell == null ? "No spell chosen" : spell};
        }
        if (element < 0 || element >= styles.size()) return null;
        return styles.get(element).details.toArray(new String[0]);
    }

    /** The weapon's name as the server sent it, without the space it puts in front. */
    String weaponName() {
        String name = nameLine == -1 ? null : JagInterface.forId(nameLine).aString230;
        return name == null || name.equals(NO_NAME) ? "" : name.trim();
    }

    /** The name of the chosen autocast spell, or null when none is chosen. */
    String spellName(int autocastVarp) {
        return spellLine == -1 || autocastVarp < AUTOCAST_SPELL_CHOSEN ? null : JagInterface.forId(spellLine).aString230;
    }

    /** Where an element is, or null when the tab does not have it. */
    Rectangle bounds(int element) {
        if (element == AUTO_RETALIATE) return AUTO_RETALIATE_BOUNDS;
        if (element == SPECIAL_ATTACK) return specialShown() ? SPECIAL_BOUNDS : null;
        if (element == AUTOCAST || element == CHOOSE_SPELL) {
            if (widget(element) == -1) return null;
            int row = element - AUTOCAST;
            return new Rectangle(RIGHT_COLUMN, STYLES_TOP + row * (SPELL_HEIGHT + SPELL_GAP), STYLE_WIDTH, SPELL_HEIGHT);
        }
        if (element < 0 || element >= styles.size()) return null;
        if (hasAutocast()) {
            return new Rectangle(LEFT_COLUMN, STYLES_TOP + element * (STAFF_STYLE_HEIGHT + STAFF_STYLE_GAP), STYLE_WIDTH,
                    STAFF_STYLE_HEIGHT);
        }
        return new Rectangle(element % 2 == 0 ? LEFT_COLUMN : RIGHT_COLUMN,
                STYLES_TOP + element / 2 * (STYLE_HEIGHT + STYLE_GAP), STYLE_WIDTH, STYLE_HEIGHT);
    }

    /** The element under a point relative to the side panel's top left corner, or {@link #NONE}. */
    int elementAt(int x, int y) {
        for (int element = 0; element < COUNT; element++) {
            Rectangle bounds = bounds(element);
            if (bounds != null && bounds.contains(x, y)) return element;
        }
        return NONE;
    }

    /** Draws the panel into the current {@link Drawable} target, which is the side panel image. */
    void draw(State state, Look look) {
        List<String> name = OptionsPanel.wrap(weaponName(), look.title, NAME_WIDTH);
        drawLines(look.title, name, CENTRE, 0, NAME_HEIGHT, TEXT, true);
        look.small.drawString("Combat Lvl: " + state.combatLevel, CENTRE, LEVEL_TOP + look.small.anInt1506, true, TEXT);

        for (int index = 0; index < styles.size(); index++) {
            Style style = styles.get(index);
            Rectangle bounds = bounds(index);
            drawFace(look, bounds, style.value == state.style);
            drawCentred(look.art.apply(style.icon), bounds, hasAutocast() ? STAFF_ICON_SHIFT : ICON_SHIFT);
            drawLabel(look, style.name, bounds, hasAutocast() ? STAFF_LABEL_SHIFT : LABEL_SHIFT);
        }
        if (hasAutocast()) drawSpellButtons(state, look);
        drawAutoRetaliate(state.autoRetaliate, look);
        if (specialShown()) drawSpecialAttack(state, look);
    }

    private void drawSpellButtons(State state, Look look) {
        Rectangle autocast = bounds(AUTOCAST), choose = bounds(CHOOSE_SPELL);
        drawFace(look, autocast, state.autocast);
        drawCentred(look.art.apply(state.spellIcon != null ? state.spellIcon : autocastIcon), autocast, ICON_SHIFT);
        drawLabel(look, "Autocast", autocast, LABEL_SHIFT);
        if (choose == null) return;
        drawFace(look, choose, false);
        drawCentred(look.spellbookIcon, choose, ICON_SHIFT);
        drawLabel(look, "Spell", choose, LABEL_SHIFT);
    }

    private void drawAutoRetaliate(boolean on, Look look) {
        Rectangle bounds = AUTO_RETALIATE_BOUNDS;
        drawFace(look, bounds, on);
        if (look.retaliateIcons != null) {
            look.retaliateIcons[on ? 1 : 0].method461(bounds.y + RETALIATE_ICON_Y, bounds.x + RETALIATE_ICON_X, -488);
        } else {
            drawCentred(look.combatIcon, new Rectangle(bounds.x + RETALIATE_ICON_X, bounds.y + RETALIATE_ICON_Y,
                    RETALIATE_ICON_WIDTH, RETALIATE_ICON_HEIGHT), 0);
        }
        drawLines(look.medium, List.of("Auto Retaliate", on ? "(On)" : "(Off)"), bounds.x + RETALIATE_TEXT_CENTRE,
                bounds.y, bounds.height, TEXT, true);
    }

    private void drawSpecialAttack(State state, Look look) {
        Rectangle bounds = SPECIAL_BOUNDS;
        drawFace(look, bounds, false);
        int x = bounds.x + BAR_MARGIN, y = bounds.y + (bounds.height - BAR_HEIGHT) / 2;
        int width = bounds.width - 2 * BAR_MARGIN;
        int filled = width * Math.max(0, Math.min(100, state.specialEnergy)) / 100;
        Drawable.drawFullRect(x, y, width, BAR_HEIGHT, BAR_EMPTY);
        if (filled > 0) Drawable.drawFullRect(x, y, filled, BAR_HEIGHT, BAR_FILLED);
        Drawable.drawRect(x, y - 1, width, BAR_HEIGHT + 2, BAR_OUTLINE);
        drawLines(look.small, List.of("Special Attack: " + state.specialEnergy + "%"), CENTRE, bounds.y, bounds.height,
                state.specialActive ? SPECIAL_ACTIVE_TEXT : SPECIAL_TEXT, false);
    }

    /** Draws lines of text with the block of them in the middle of an area. */
    private static void drawLines(JagFont font, List<String> lines, int centre, int top, int height, int colour,
                                  boolean shadow) {
        int y = top + (height - lines.size() * font.anInt1506) / 2;
        for (String line : lines) {
            y += font.anInt1506;
            font.drawString(line, centre, y, shadow, colour);
        }
    }

    private static void drawLabel(Look look, String text, Rectangle bounds, int shift) {
        look.small.drawString(text, bounds.x + bounds.width / 2, bounds.y + bounds.height / 2 + shift + look.small.anInt1506,
                true, TEXT);
    }

    /** Draws a sprite with its whole box centred in an area, moved down by a shift. */
    private static void drawCentred(RgbSprite sprite, Rectangle bounds, int shift) {
        if (sprite == null) return;
        sprite.method461(bounds.y + (bounds.height - sprite.height_1495) / 2 + shift,
                bounds.x + (bounds.width - sprite.width_1494) / 2, -488);
    }

    /** Draws the visible part of a tab icon centred in an area, since the boxes of tab icons are not even. */
    private static void drawCentred(IndexedSprite sprite, Rectangle bounds, int shift) {
        if (sprite == null) return;
        sprite.drawSprite(bounds.x + (bounds.width - sprite.width_1518) / 2 - sprite.offsetX_1520,
                bounds.y + (bounds.height - sprite.height_1519) / 2 + shift - sprite.offsetY_1521);
    }

    private void drawFace(Look look, Rectangle bounds, boolean selected) {
        RgbSprite sprite = look.art.apply(selected && selectedFace != null ? selectedFace : face);
        if (sprite == null) return;
        FACES.computeIfAbsent(new FaceKey(sprite, bounds.width, bounds.height),
                key -> resized(key.face, key.width, key.height)).method461(bounds.y, bounds.x, -488);
    }

    /**
     * A copy of a button face at another size. Its border keeps its width and the stone inside is repeated, every other
     * time mirrored, so that no seams show.
     */
    static RgbSprite resized(RgbSprite face, int width, int height) {
        RgbSprite result = new RgbSprite(width, height);
        for (int y = 0; y < height; y++) {
            int row = source(y, height, face.height_1491) * face.width_1490;
            for (int x = 0; x < width; x++) {
                result.pixels_1489[x + y * width] = face.pixels_1489[row + source(x, width, face.width_1490)];
            }
        }
        return result;
    }

    /** The row or column of a face that a row or column of its copy shows. */
    private static int source(int position, int size, int faceSize) {
        if (position < FACE_CORNER) return position;
        if (position >= size - FACE_CORNER) return faceSize - (size - position);
        int inside = faceSize - 2 * FACE_CORNER;
        int step = (position - FACE_CORNER) % (2 * inside);
        return FACE_CORNER + (step < inside ? step : 2 * inside - 1 - step);
    }
}
