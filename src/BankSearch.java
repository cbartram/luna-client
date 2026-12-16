import java.util.HashMap;
import java.util.Map;
import java.util.function.IntFunction;

/**
 * The bank search of the newer game: the search button on the bank opens a prompt in the chatbox, and while it is
 * open the bank shows only the items whose names contain the text typed so far. Enter, or another prompt taking the
 * chatbox (the amount prompt of a "Withdraw X"), keeps the results until the button is pressed again. Esc, a bank tab
 * or the bank closing ends the search.
 * <p>
 * The search is done by the client alone. {@link BankTabs} shows the matching slots the way it shows a tab, so every
 * click is still sent to the server as the real bank slot behind it.
 */
final class BankSearch {

    /** The value of the client's prompt kind ({@code anInt1221}) while the bank search prompt is open. */
    static final int PROMPT = 6;
    static final String PROMPT_TITLE = "Show items whose names contain the following text:";
    /** The longest search text; the bank title still fits it. */
    static final int MAX_LENGTH = 20;
    /** The bank title widget, which reads "Showing items: ..." while a search filters the bank. */
    static final int TITLE_WIDGET = 5383;

    private final IntFunction<String> itemNames;
    private final Map<Integer, String> lowerCaseNames = new HashMap<>();
    private boolean active;
    private boolean typing;
    private String query = "";
    /** The query {@link #lowerQuery} was made from, so it is lowered once per change rather than once per slot. */
    private String loweredFrom;
    private String lowerQuery = "";
    /** The title the bank had before a search replaced it, and the text put in its place. */
    private String savedTitle, shownTitle;

    BankSearch() {
        this(id -> {
            ItemDefinition definition = ItemDefinition.forId(id);
            return definition == null ? null : definition.name;
        });
    }

    /**
     * @param itemNames the name of an item by its id, or null for an item without one
     */
    BankSearch(IntFunction<String> itemNames) {
        this.itemNames = itemNames;
    }

    /** Whether the search button is lit: the prompt is open, or a search entered with Enter still filters the bank. */
    boolean active() {
        return active;
    }

    /** Whether the search prompt takes the keys. */
    boolean typing() {
        return typing;
    }

    String query() {
        return query;
    }

    /** Whether the bank shows only matching items: a search is active and has some text. */
    boolean filtering() {
        return active && !query.trim().isEmpty();
    }

    /** Starts a search with no text; the caller opens the prompt. */
    void start() {
        active = true;
        typing = true;
        query = "";
    }

    /**
     * Follows the prompt every frame, so the bank shows the text typed so far. A prompt that another one replaced keeps
     * its text as the search, as Enter does; a text prompt that replaced it starts empty, which ends the search.
     *
     * @param promptOpen whether the bank search prompt is still open
     * @param text       what the prompt holds, or held when it closed
     */
    void follow(boolean promptOpen, String text) {
        if (!typing) return;
        if (promptOpen) {
            query = text == null ? "" : text;
        } else {
            finishTyping(text);
        }
    }

    /** Enter closes the prompt and keeps its text as the search; an empty search ends it. */
    void finishTyping(String text) {
        typing = false;
        query = text == null ? "" : text;
        if (query.trim().isEmpty()) clear();
    }

    /** Ends the search; the caller closes the prompt if it was open. */
    void clear() {
        active = false;
        typing = false;
        query = "";
    }

    /**
     * True if an item of the bank's grid matches the search: its name contains the text, ignoring case and the
     * spaces around it. A bank filler never matches.
     *
     * @param containerId the id the item grid holds, which is the item id plus one
     */
    boolean matches(int containerId) {
        if (containerId <= 0 || containerId == BankTabs.FILLER) return false;
        String name = lowerCaseNames.computeIfAbsent(containerId - 1, id -> {
            String found = itemNames.apply(id);
            return found == null ? "" : found.toLowerCase();
        });
        if (!query.equals(loweredFrom)) {
            loweredFrom = query;
            lowerQuery = query.trim().toLowerCase();
        }
        return name.contains(lowerQuery);
    }

    /** Whether the bank title shows the search, so {@link #showTitle(JagInterface)} has a title to put back. */
    boolean titleChanged() {
        return savedTitle != null;
    }

    /**
     * Shows "Showing items: ..." as the bank title while the search filters the bank, and the bank's own title
     * otherwise. A title the server changed meanwhile is left alone.
     *
     * @param title the bank title widget, or null when the bank is closed
     */
    void showTitle(JagInterface title) {
        if (title != null && filtering()) {
            // the title's renderer reads %1 to %5 as script values, so a typed % is left out of it
            String text = "Showing items: " + query.trim().replace("%", "");
            if (title.aString230 != shownTitle || savedTitle == null) {
                savedTitle = title.aString230;
            }
            title.aString230 = text;
            shownTitle = text;
            return;
        }
        if (title != null && savedTitle != null && title.aString230 == shownTitle) {
            title.aString230 = savedTitle;
        }
        savedTitle = null;
        shownTitle = null;
    }
}
