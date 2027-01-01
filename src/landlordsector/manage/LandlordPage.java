package landlordsector.manage;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

import org.lwjgl.input.Keyboard;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BaseCustomUIPanelPlugin;
import com.fs.starfarer.api.ui.CustomPanelAPI;

import landlordsector.Finders;
import landlordsector.Portfolio;
import landlordsector.ui.PropertyView;
import oddiszcommons.manage.ManagePage;

/**
 * 2.14.0 (the author: "coalesce the 3 tabs (construction, real estate, family) into one, just like from zero has, with
 * tabs on the top page"): Landlordsector's one tab on the Manage screen. A row of page buttons runs along the top; the
 * pages themselves are in {@link RealEstatePage}, {@link ConstructionPage} and {@link FamilyPage}. A button on one page
 * that opens another goes through {@link #jump}, and Escape steps back, as in From Zero.
 */
public final class LandlordPage implements ManagePage {

    public static final String TAB_NAME = "Landlordsector";

    /** The pages in the order of their buttons, each with its hotkey. */
    enum Tab {
        HOMES("Homes", Keyboard.KEY_H), FAMILY("Family", Keyboard.KEY_M), POOL("Tenant pool", Keyboard.KEY_P),
        FINDERS("Headhunters", Keyboard.KEY_U), BUILD("Build", Keyboard.KEY_B), AREAS("Areas", Keyboard.KEY_A),
        QUEUE("Queue", Keyboard.KEY_Q), COMPANIES("Companies", Keyboard.KEY_C), SALE("For sale", Keyboard.KEY_E);

        final String title;
        final int key;

        Tab(String title, int key) {
            this.title = title;
            this.key = key;
        }

        /** The button's text, with a count where there is something to count: "Homes (4)". */
        String caption() {
            Portfolio p = Portfolio.get();
            switch (this) {
                case HOMES: return count(p.keptCount());
                case FAMILY: return count(FamilyPage.familyHomes().size());
                case POOL: return count(p.tenantPool().size());
                case FINDERS: return count(Finders.hired().size());
                case QUEUE: return count(p.construction().orders().size());
                case COMPANIES: return count(landlordsector.Builders.pool().size());
                case SALE: return count(p.properties().size() - p.keptCount());
                default: return title;
            }
        }

        private String count(int n) {
            return n > 0 ? title + " (" + n + ")" : title;
        }
    }

    /** The page shown last, kept while the game runs, so the tab opens where the player left it. */
    private static Tab tab = Tab.HOMES;

    private final RealEstatePage estate = new RealEstatePage();
    private final ConstructionPage construction = new ConstructionPage();
    private final FamilyPage family = new FamilyPage();

    /** The pages Escape goes back to, newest last. The page buttons start it over. */
    private final ArrayDeque<Tab> trail = new ArrayDeque<>();
    /** How far each long column was scrolled, while this screen is open. */
    private Map<String, Float> scrolls = new HashMap<>();
    private boolean switching;

    @Override
    public CustomPanelAPI createPanel(float width, float height) {
        trail.clear();
        scrolls = new HashMap<>();
        switching = false;
        Portfolio.get().news = false;
        Root plugin = new Root(width, height);
        CustomPanelAPI root = Global.getSettings().createCustom(width, height, plugin);
        plugin.root = root;
        plugin.show();
        return root;
    }

    @Override
    public boolean hasNews() {
        return Global.getSector() != null && Portfolio.get().news;
    }

    /** A page button: Escape no longer goes back to an earlier page. */
    void pick(Tab t) {
        trail.clear();
        open(t);
    }

    /** A button on one page that opens another: Escape comes back. */
    private void jump(Tab t) {
        trail.addLast(tab);
        open(t);
    }

    /** One step back, or false when there is none (the Manage screen then closes). */
    boolean back() {
        if (trail.isEmpty()) return false;
        Global.getSoundPlayer().playUISound("ui_button_pressed", 1f, 1f);
        open(trail.removeLast());
        return true;
    }

    /** One home's details on the Homes page. */
    void showHome(String homeId) {
        estate.select(homeId);
        jump(Tab.HOMES);
    }

    /** One home on the Family page. */
    void showFamily(String homeId) {
        family.select(homeId);
        jump(Tab.FAMILY);
    }

    void showQueue() {
        jump(Tab.QUEUE);
    }

    /** The page changes on the next frame, outside the click that asked for it. */
    private void open(Tab t) {
        tab = t;
        switching = true;
    }

    private View view(float width, float height) {
        switch (tab) {
            case HOMES:
            case POOL:
            case FINDERS:
                return estate.view(this, tab, width, height);
            case FAMILY:
                return family.view(this, width, height);
            default:
                return construction.view(this, tab, width, height);
        }
    }

    /**
     * 2.15.1: a button's action in {@code pieces} pieces at most ("colony:" + id is two). The last piece keeps its own
     * colons: the market ids of generated planets have them ("market_system_d2f:planet_4"), and cut at every colon they
     * matched no colony.
     */
    public static String[] parts(Object action, int pieces) {
        return String.valueOf(action).split(":", pieces);
    }

    /** Holds the page on screen and swaps it for the next one. */
    private final class Root extends BaseCustomUIPanelPlugin {
        private final float width, height;
        CustomPanelAPI root;
        private CustomPanelAPI content;
        private View view;

        Root(float width, float height) {
            this.width = width;
            this.height = height;
        }

        @Override
        public void advance(float amount) {
            if (switching) show();
        }

        void show() {
            switching = false;
            if (view != null) scrolls.putAll(view.scrollPositions());
            if (content != null) root.removeComponent(content);
            view = null;
            content = null;
            try {
                View next = view(width, height);
                next.restoreScrolls(scrolls);
                CustomPanelAPI panel = Global.getSettings().createCustom(width, height, next);
                next.attach(panel);
                root.addComponent(panel).inTL(0f, 0f);
                view = next;
                content = panel;
            } catch (RuntimeException e) {
                Global.getLogger(LandlordPage.class).error("Landlordsector: the " + tab.title
                        + " page could not be drawn", e);
            }
        }
    }

    /** What every page shares: the row of page buttons, their hotkeys, the message beside them and Escape. */
    abstract static class View extends PropertyView {
        /** Where a page's own content starts, under the buttons and two lines of text. */
        protected static final float TOP = 96f;
        /** The two lines under the buttons. */
        protected static final float LINE1 = 48f, LINE2 = 66f;
        private static final float TABS_X = 8f, TAB_STEP = 122f;

        protected final LandlordPage host;
        protected final Tab tab;

        View(LandlordPage host, Tab tab, float width, float height) {
            super(width, height);
            this.host = host;
            this.tab = tab;
        }

        /** The page buttons, From Zero's look, and what the last click did to their right. */
        protected void tabRow(String message, Color color) {
            Tab[] all = Tab.values();
            float step = Math.min(TAB_STEP, (width - 2 * TABS_X) / all.length);
            for (int i = 0; i < all.length; i++) {
                float x = TABS_X + i * step;
                pageTab(all[i], all[i].caption(), x, 12f, step - 6f, 30f, all[i] == tab);
                tip(x, 12f, step - 6f, 30f, all[i].title, "Key: " + Keyboard.getKeyName(all[i].key));
            }
            if (message == null || message.isEmpty()) return;
            float mx = TABS_X + all.length * step + 10f;
            text(message, color, mx, 18f, width - mx - 8f);
        }

        /** A key of this page only. */
        protected boolean pageKey(int key) {
            return false;
        }

        @Override
        protected final boolean onKey(int key) {
            if (pageKey(key)) return true;
            for (Tab t : Tab.values()) {
                if (t.key != key) continue;
                host.pick(t);
                return true;
            }
            return false;
        }

        @Override
        protected boolean onEscape() {
            return host.back();
        }

        /** True when the click was on a page button. */
        protected boolean tabClicked(Object action) {
            if (!(action instanceof Tab)) return false;
            host.pick((Tab) action);
            return true;
        }
    }
}
