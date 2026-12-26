package landlordsector.ui;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.CutStyle;
import com.fs.starfarer.api.ui.Fonts;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.ScrollPanelAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import com.fs.starfarer.api.util.Misc;

/**
 * A page of Landlordsector's UI. {@link #build} lays out labels, buttons, boxes, pictures, bars and hover tooltips at
 * coordinates from the panel's top left, y growing downwards; boxes, pictures and bars are drawn under the rest.
 *
 * <p>2.8.0 UI pass (the author, 2026-12-13, after Kaysaar's UI guide: "mostly the LOOK is what I want, not the
 * behavior as much"): the game's look. Panels are near black, frames take the player's own colours (they follow the
 * player's faction colours), part titles are the game's section headings, every button is the game's button, hover
 * tooltips are the game's own and long columns scroll smoothly with the game's scroll bar. What is clickable and what
 * a click does stay the same. Claude Information "UI: Kaysaar's guide and the vanilla look" has the rules.
 *
 * <p>Until 2.7.0 this class drew and hit-tested its own buttons and tooltips (buttons in a custom panel did not take
 * clicks in Gambling Den 0.1.0). The game's buttons take clicks when the element holding them covers its panel from
 * the top left corner, as OddiszCommons' Manage tabs do, so every set of buttons sits on one such element.
 */
public abstract class Canvas implements CustomUIPanelPlugin {

    public static final Color BG = new Color(0, 0, 0, 235);
    public static final Color CARD = new Color(0, 0, 0, 215);
    /** 2.11.0: the backing of a whole Manage page, dark enough that a docked market's picture can't wash out text. */
    public static final Color PAGE = new Color(0, 0, 0, 225);
    /** 2.11.0: names of rows and fields ("Value", "Comfort", "Traits"): the game's text colour, never gray. */
    public static Color fieldName() {
        return Misc.getTextColor();
    }
    /** The empty part of a bar. */
    public static final Color TROUGH = new Color(16, 16, 16, 255);

    /** Frames: the player's dark colour. */
    public static Color edge() {
        return Misc.getDarkPlayerColor();
    }

    /** Page titles and the drop-zone frame: the player's base colour. */
    public static Color accent() {
        return Misc.getBasePlayerColor();
    }

    /** What a button is: an action, a tab in a row of tabs, a page button, or a clickable area with labels on it. */
    protected enum Kind { ACTION, TAB, PAGE, AREA }

    /**
     * A button. Laid out during build and made into the game's own button after it: tabs are cut-corner tab buttons,
     * buttons given a selected state (picks) are the game's area checkboxes, the rest the game's buttons. Clicks come
     * back through {@link #buttonPressed}.
     */
    protected static final class Btn {
        public final Object action;
        public final float x, y, w, h;
        public boolean enabled = true;
        final String caption;
        final Kind kind;
        private boolean selected;
        private boolean pick;
        ButtonAPI api;

        Btn(Object action, String caption, Kind kind, float x, float y, float w, float h) {
            this.action = action;
            this.caption = caption;
            this.kind = kind;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        /** Marks this button as one of a set of picks (it stays checked while chosen). */
        public void select(boolean on) {
            selected = on;
            pick = true;
        }

        public boolean isSelected() {
            return selected;
        }
    }

    /** One piece of a scrolling column: its height, the gap after it and how it draws at a y. */
    protected static final class Block {
        final float h, gap;
        final java.util.function.Consumer<Float> draw;

        public Block(float h, float gap, java.util.function.Consumer<Float> draw) {
            this.h = h;
            this.gap = gap;
            this.draw = draw;
        }
    }

    private static final class Box {
        final float x, y, w, h;
        final Color fill, edge;

        Box(float x, float y, float w, float h, Color fill, Color edge) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.fill = fill;
            this.edge = edge;
        }
    }

    private static final class Pic {
        final String path;
        final float x, y, w, h, aspect;

        Pic(String path, float x, float y, float w, float h, float aspect) {
            this.path = path;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.aspect = aspect;
        }
    }

    private static final class Bar {
        final float x, y, w, h, share;
        final Color fill;

        Bar(float x, float y, float w, float h, float share, Color fill) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.share = share;
            this.fill = fill;
        }
    }

    /** A hover area and what its tooltip says. */
    private static final class Tip {
        final float x, y, w, h;
        final String title;
        final List<String[]> lines;

        Tip(float x, float y, float w, float h, String title, List<String[]> lines) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.title = title;
            this.lines = lines;
        }
    }

    /**
     * 2.8.0: where build calls go: the page itself, or a scrolling column ({@link #scrollColumn}), which is a panel of
     * its own inside the game's scroller. Coordinates kept here are the sink's own; ox and oy are the sink's top left in
     * page coordinates as if nothing were scrolled.
     */
    private final class Sink {
        final CustomPanelAPI panel;
        final float ox, oy, w, h;
        final List<Btn> buttons = new ArrayList<>();
        final List<UIComponentAPI> components = new ArrayList<>();
        final List<Box> boxes = new ArrayList<>();
        final List<Pic> pics = new ArrayList<>();
        final List<Bar> bars = new ArrayList<>();
        final List<Tip> tips = new ArrayList<>();
        PositionAPI pos;
        /** A column only: the scroller showing it, and its key for keeping the scroll position. */
        TooltipMakerAPI viewport;
        CustomPanelAPI box;
        String key;

        Sink(CustomPanelAPI panel, float ox, float oy, float w, float h) {
            this.panel = panel;
            this.ox = ox;
            this.oy = oy;
            this.w = w;
            this.h = h;
        }

        void clear() {
            buttons.clear();
            components.clear();
            boxes.clear();
            pics.clear();
            bars.clear();
            tips.clear();
        }
    }

    /** 0.5.0: something the player can pick up and drop on a drop zone (furniture). */
    private static final class Drag {
        final Object key;
        final String icon;
        final float x, y, w, h;

        Drag(Object key, String icon, float x, float y, float w, float h) {
            this.key = key;
            this.icon = icon;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        boolean contains(float mx, float my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    protected CustomPanelAPI panel;
    protected PositionAPI p;
    protected final float width;
    protected final float height;
    private Sink main;
    private Sink sink;
    private final List<Sink> columns = new ArrayList<>();
    /** Scroll positions of the columns, by key, kept across rebuilds. */
    private final Map<String, Float> scrolls = new HashMap<>();
    private final List<Drag> draggables = new ArrayList<>();
    private final List<Drag> dropZones = new ArrayList<>();
    private Drag dragging;
    private float mouseX, mouseY;
    /** Where the drawing helpers draw from: the page, or a column while it renders. */
    private PositionAPI drawPos;

    private static final float TIP_W = 380f;
    /** Room for the game's scroll bar right of a column. */
    private static final float SCROLL_BAR = 16f;
    private LabelAPI probe;
    private boolean wasDown = true;

    protected Canvas(float width, float height) {
        this.width = width;
        this.height = height;
    }

    public float width() {
        return width;
    }

    public float height() {
        return height;
    }

    /** Hands the panel over and builds the contents. */
    public void attach(CustomPanelAPI panel) {
        this.panel = panel;
        this.main = new Sink(panel, 0f, 0f, width, height);
        // A mouse button already held (the click that opened this panel) is not a new click.
        wasDown = Mouse.isButtonDown(0);
        rebuild();
    }

    /** Throws away everything and asks the subclass to lay it out again. Scrolled columns keep their place. */
    public final void rebuild() {
        if (panel == null) return;
        for (Sink c : columns) {
            ScrollPanelAPI sp = c.viewport != null ? c.viewport.getExternalScroller() : null;
            if (sp != null && c.key != null) scrolls.put(c.key, sp.getYOffset());
        }
        columns.clear();
        for (UIComponentAPI c : main.components) panel.removeComponent(c);
        main.clear();
        sink = main;
        draggables.clear();
        dropZones.clear();
        dragging = null;
        build();
        sink = main;
        materialize(main);
        // The columns go on top of the page's own button layer, so their buttons and the scroll wheel reach them.
        for (Sink c : columns) panel.bringComponentToTop(c.box);
    }

    /** Forgets where a column was scrolled to (a new colony picked, say). */
    protected void resetScroll(String key) {
        scrolls.remove(key);
    }

    /** 2.14.0: where a column starts when this page is first built, if it was not scrolled before. */
    protected void startScroll(String key, float offset) {
        scrolls.putIfAbsent(key, Math.max(0f, offset));
    }

    /** 2.14.0: how far each column is scrolled now, to carry over to another page of the same screen. */
    public Map<String, Float> scrollPositions() {
        for (Sink c : columns) {
            ScrollPanelAPI sp = c.viewport != null ? c.viewport.getExternalScroller() : null;
            if (sp != null && c.key != null) scrolls.put(c.key, sp.getYOffset());
        }
        return scrolls;
    }

    /** 2.14.0: takes over kept positions, before {@link #attach}. */
    public void restoreScrolls(Map<String, Float> kept) {
        scrolls.putAll(kept);
    }

    protected abstract void build();

    protected abstract void onAction(Object action);

    /**
     * Every button laid out for a sink becomes the game's own button, all on one element that covers the sink from its
     * top left corner. Labels and headings go back on top, so text over a clickable row stays readable. Then the hover
     * tooltips: the game's own, on the button they belong to or on an invisible spot over the text.
     */
    private void materialize(Sink s) {
        List<UIComponentAPI> rest = new ArrayList<>(s.components);
        if (!s.buttons.isEmpty()) {
            TooltipMakerAPI ui = s.panel.createUIElement(s.w, s.h, false);
            Color base = Misc.getBasePlayerColor(), dark = Misc.getDarkPlayerColor(), bright = Misc.getBrightPlayerColor();
            for (Btn b : s.buttons) {
                ButtonAPI api;
                if (b.kind == Kind.TAB) {
                    // As the Manage screen's own tab row (OddiszCommons): cut at the top, the player's colours.
                    api = ui.addButton(b.caption, b.action, bright, dark, Alignment.MID, CutStyle.TOP, b.w, b.h, 0f);
                } else if (b.kind == Kind.PAGE) {
                    // An area checkbox paints black under itself, so the page buttons are the game's cut buttons.
                    api = ui.addButton("", b.action, bright, b.selected ? mix(dark, base) : dark, Alignment.MID,
                            CutStyle.TOP, b.w, b.h, 0f);
                } else if (b.kind == Kind.AREA) {
                    // See-through fills: pictures drawn under a clickable card (the Areas tab) stay visible.
                    api = ui.addAreaCheckbox("", b.action, base, alpha(dark, 70), alpha(bright, 60), b.w, b.h, 0f);
                } else if (b.pick) {
                    api = ui.addAreaCheckbox(b.caption, b.action, base, dark, bright, b.w, b.h, 0f);
                } else {
                    api = ui.addButton(b.caption, b.action, base, dark, Alignment.MID, CutStyle.TL_BR, b.w, b.h, 0f);
                }
                api.getPosition().inTL(b.x, b.y);
                api.setEnabled(b.enabled);
                if (b.selected && b.kind != Kind.PAGE) {
                    api.setChecked(true);
                    if (b.kind == Kind.TAB) api.highlight();
                }
                b.api = api;
            }
            s.panel.addUIElement(ui).inTL(0f, 0f);
            s.components.add(ui);
            for (UIComponentAPI c : rest) s.panel.bringComponentToTop(c);
        }
        if (s.tips.isEmpty()) return;
        TooltipMakerAPI layer = s.panel.createUIElement(s.w, s.h, false);
        boolean spots = false;
        for (Tip t : s.tips) {
            TooltipMakerAPI.TooltipCreator creator = creator(t);
            Btn on = buttonUnder(s, t);
            if (on != null && on.api != null) {
                layer.addTooltipTo(creator, on.api, TooltipMakerAPI.TooltipLocation.BELOW);
                continue;
            }
            UIComponentAPI spot = Global.getSettings().createCustom(Math.max(1f, t.w), Math.max(1f, t.h), null);
            layer.addCustom(spot, 0f);
            spot.getPosition().inTL(t.x, t.y);
            layer.addTooltipTo(creator, spot, TooltipMakerAPI.TooltipLocation.BELOW);
            spots = true;
        }
        if (spots) {
            s.panel.addUIElement(layer).inTL(0f, 0f);
            s.components.add(layer);
        }
    }

    private static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    /** The button a tooltip belongs to: the one it covers exactly, give or take a couple of pixels. */
    private static Btn buttonUnder(Sink s, Tip t) {
        for (Btn b : s.buttons) {
            if (Math.abs(b.x - t.x) <= 2f && Math.abs(b.y - t.y) <= 2f && Math.abs(b.w - t.w) <= 2f
                    && Math.abs(b.h - t.h) <= 2f) {
                return b;
            }
        }
        return null;
    }

    /** The game's own hover tooltip with our title and lines (coloured lines and coloured parts as before). */
    private TooltipMakerAPI.TooltipCreator creator(Tip t) {
        return new TooltipMakerAPI.TooltipCreator() {
            @Override
            public boolean isTooltipExpandable(Object tooltipParam) {
                return false;
            }

            @Override
            public float getTooltipWidth(Object tooltipParam) {
                return TIP_W;
            }

            @Override
            public void createTooltip(TooltipMakerAPI tooltip, boolean expanded, Object tooltipParam) {
                float pad = 0f;
                // addPara(text, colour, pad) wraps to the tooltip's width and, unlike the versions with highlights,
                // does not read % signs as format codes (checked in the game's code, 0.98.5a).
                if (t.title != null && !t.title.isEmpty()) {
                    tooltip.addPara(t.title, Misc.getHighlightColor(), 0f);
                    pad = 6f;
                }
                for (String[] line : t.lines) {
                    if (line == null || line[0] == null) continue;
                    LabelAPI l = tooltip.addPara(line[0], colorOf(line[1]), pad);
                    highlight(l, line[0], line);
                    pad = 3f;
                }
            }
        };
    }

    // ---- 2.8.0 scrolling columns ----

    /**
     * Blocks in a column that scrolls smoothly with the game's own scroll bar: x and w are the column, top and bottom
     * the part of the page it shows. Blocks draw at page coordinates as if nothing were scrolled (the first at top).
     * When everything fits, the blocks are drawn on the page with no scroller.
     */
    protected void scrollColumn(String key, List<Block> blocks, float x, float w, float top, float bottom) {
        float total = 0f;
        for (Block b : blocks) total += b.h + b.gap;
        float view = bottom - top;
        if (total <= view + 0.5f) {
            float y = top;
            for (Block b : blocks) {
                b.draw.accept(y);
                y += b.h + b.gap;
            }
            return;
        }
        // As Achievements - Renewed does (it works): a container at the column's place holds the scroller at its top
        // left, and the content panel is made from the container, then added to the scroller with its full height.
        CustomPanelAPI box = panel.createCustomPanel(w + SCROLL_BAR, view, null);
        ColumnPlugin plugin = new ColumnPlugin();
        CustomPanelAPI cp = box.createCustomPanel(w, total, plugin);
        Sink col = new Sink(cp, x, top, w, total);
        col.key = key;
        plugin.sink = col;
        Sink before = sink;
        sink = col;
        try {
            float y = top;
            for (Block b : blocks) {
                b.draw.accept(y);
                y += b.h + b.gap;
            }
            materialize(col);
        } finally {
            sink = before;
        }
        TooltipMakerAPI scroller = box.createUIElement(w + SCROLL_BAR, view, true);
        scroller.addCustom(cp, 0f);
        scroller.setHeightSoFar(total);
        box.addUIElement(scroller).inTL(0f, 0f);
        panel.addComponent(box).inTL(x, top);
        col.viewport = scroller;
        col.box = box;
        main.components.add(box);
        columns.add(col);
        Float was = scrolls.get(key);
        ScrollPanelAPI sp = scroller.getExternalScroller();
        if (sp != null && was != null) sp.setYOffset(Math.max(0f, Math.min(was, total - view)));
    }

    /** Draws a column's boxes, pictures and bars, kept inside the visible part of the column; takes its clicks. */
    private final class ColumnPlugin implements CustomUIPanelPlugin {
        Sink sink;

        @Override
        public void positionChanged(PositionAPI position) {
            if (sink != null) sink.pos = position;
        }

        @Override
        public void renderBelow(float alphaMult) {
            if (sink == null || sink.pos == null || sink.viewport == null) return;
            PositionAPI view = sink.viewport.getPosition();
            GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT
                    | GL11.GL_TEXTURE_BIT | GL11.GL_STENCIL_BUFFER_BIT);
            try {
                startStencil(view.getX(), view.getY(), view.getWidth(), view.getHeight());
                drawSink(sink, alphaMult);
            } finally {
                GL11.glDisable(GL11.GL_STENCIL_TEST);
                GL11.glPopAttrib();
            }
        }

        @Override
        public void render(float alphaMult) {
        }

        @Override
        public void advance(float amount) {
        }

        @Override
        public void processInput(List<InputEventAPI> events) {
        }

        @Override
        public void buttonPressed(Object buttonId) {
            pressed = buttonId;
        }
    }

    /** Only pixels inside this rectangle (screen coordinates) are drawn until the stencil test is turned off. */
    private static void startStencil(float x, float y, float w, float h) {
        GL11.glClearStencil(0);
        GL11.glStencilMask(0xff);
        GL11.glClear(GL11.GL_STENCIL_BUFFER_BIT);
        GL11.glColorMask(false, false, false, false);
        GL11.glEnable(GL11.GL_STENCIL_TEST);
        GL11.glStencilFunc(GL11.GL_ALWAYS, 1, 0xff);
        GL11.glStencilOp(GL11.GL_REPLACE, GL11.GL_REPLACE, GL11.GL_REPLACE);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(x, y);
        GL11.glVertex2f(x + w, y);
        GL11.glVertex2f(x + w, y + h);
        GL11.glVertex2f(x, y + h);
        GL11.glEnd();
        GL11.glStencilOp(GL11.GL_KEEP, GL11.GL_KEEP, GL11.GL_KEEP);
        GL11.glColorMask(true, true, true, true);
        GL11.glStencilFunc(GL11.GL_EQUAL, 1, 0xff);
    }

    // ---- 1.8.0: typing a line (a tenant's nickname) ----

    private Object typingKey;
    private StringBuilder typed;
    public static final int MAX_TYPED = 40;

    /** Starts taking keys for a line of text; Enter ends it in {@link #onTyped}, Escape cancels. */
    protected void startTyping(Object key, String start) {
        typingKey = key;
        typed = new StringBuilder(start == null ? "" : start);
        rebuild();
    }

    protected boolean isTyping(Object key) {
        return typed != null && key != null && key.equals(typingKey);
    }

    /** What has been typed so far. */
    protected String typedText() {
        return typed == null ? "" : typed.toString();
    }

    /** Enter was pressed while typing. */
    protected void onTyped(Object key, String text) {
    }

    private void stopTyping() {
        typed = null;
        typingKey = null;
    }

    /** All keys go to the line while typing. True when the line took this event. */
    private boolean typeKey(InputEventAPI e) {
        if (typed == null || !e.isKeyDownEvent()) return false;
        int k = e.getEventValue();
        if (k == Keyboard.KEY_ESCAPE) {
            stopTyping();
            rebuild();
        } else if (k == Keyboard.KEY_RETURN || k == Keyboard.KEY_NUMPADENTER) {
            Object key = typingKey;
            String text = typed.toString().trim();
            stopTyping();
            onTyped(key, text);
            rebuild();
        } else if (k == Keyboard.KEY_BACK) {
            if (typed.length() > 0) typed.setLength(typed.length() - 1);
            rebuild();
        } else {
            char ch = e.getEventChar();
            if (ch >= 32 && ch != 127 && typed.length() < MAX_TYPED) {
                typed.append(ch);
                rebuild();
            }
        }
        e.consume();
        return true;
    }

    /**
     * Escape was pressed. Return true to take the key; false leaves it to whatever holds this panel
     * (the Manage screen closes on it).
     */
    protected boolean onEscape() {
        return false;
    }

    /**
     * Something picked up with {@link #draggable} was let go over a drop zone (0.5.0). {@code dropKey} is null when it
     * was let go anywhere else.
     */
    protected void onDrop(Object dragKey, Object dropKey) {
    }

    /** An area the player can pick up and drag; {@code icon} follows the mouse while it is held. Page only. */
    protected void draggable(Object key, String icon, float x, float y, float w, float h) {
        draggables.add(new Drag(key, icon, x, y, w, h));
    }

    /** An area things can be dropped on. Page only. */
    protected void dropZone(Object key, float x, float y, float w, float h) {
        dropZones.add(new Drag(key, null, x, y, w, h));
    }

    /**
     * The mouse wheel over the page (0.8.0): {@code dir} 1 up, -1 down, at x, y from the panel's top left. True when
     * used. Scrolling columns take the wheel themselves.
     */
    protected boolean onScroll(int dir, float x, float y) {
        return false;
    }

    /** A key was pressed (an LWJGL key code). Return true to take it. */
    protected boolean onKey(int key) {
        return false;
    }

    /**
     * A tab in a row of tabs, its caption ending in its hotkey, "Homes (H)". 2.8.0: the game's cut-corner tab button,
     * as the Manage screen's own tabs above it.
     */
    protected Btn hotkeyButton(Object action, String caption, String key, float x, float y, float w, float h) {
        Btn b = new Btn(action, caption + " (" + key + ")", Kind.TAB, x - sink.ox, y - sink.oy, w, h);
        sink.buttons.add(b);
        return b;
    }

    /**
     * The background under everything, in panel coordinates. 2.11.0 (the author: docked at a market, the Real estate
     * text "is gray and it should be white ... and it should be on the background"): the Manage pages sit on a dark
     * backing so the market's picture behind the Manage screen no longer shows through the text.
     */
    protected void drawBackground(float alpha) {
        quad(0f, 0f, width, height, PAGE, alpha);
    }

    // ---- Building ----

    protected LabelAPI label(String text, Color color, float x, float y, float w, float h, Alignment align,
            String font) {
        LabelAPI label = Global.getSettings().createLabel(text == null ? "" : text, font);
        label.setColor(color);
        label.setAlignment(align);
        sink.panel.addComponent((UIComponentAPI) label).inTL(x - sink.ox, y - sink.oy).setSize(w, h);
        sink.components.add((UIComponentAPI) label);
        return label;
    }

    protected LabelAPI text(String text, float x, float y, float w) {
        return label(text, Misc.getTextColor(), x, y, w, 18f, Alignment.LMID, Fonts.DEFAULT_SMALL);
    }

    protected LabelAPI text(String text, Color color, float x, float y, float w) {
        return label(text, color, x, y, w, 18f, Alignment.LMID, Fonts.DEFAULT_SMALL);
    }

    /** A page title or a name over a sheet, in Orbitron and the player's colour (2.8.0, was gold). */
    protected LabelAPI title(String text, float x, float y, float w) {
        return label(text, accent(), x, y, w, 26f, Alignment.LMID, Fonts.ORBITRON_20AA);
    }

    /**
     * 2.8.0: the game's section heading (the banded title of the industry tooltips) for a part of a page: Applicants,
     * Events, Services. About 20 pixels tall.
     */
    protected void heading(String text, float x, float y, float w) {
        TooltipMakerAPI t = sink.panel.createUIElement(w, 22f, false);
        t.addSectionHeading(text, Alignment.MID, 0f);
        sink.panel.addUIElement(t).inTL(x - sink.ox, y - sink.oy);
        sink.components.add(t);
    }

    protected Btn button(Object action, String caption, float x, float y, float w, float h, boolean enabled) {
        Btn b = new Btn(action, caption == null ? "" : caption, Kind.ACTION, x - sink.ox, y - sink.oy, w, h);
        b.enabled = enabled;
        sink.buttons.add(b);
        return b;
    }

    /** A clickable area with no caption of its own: put labels on top of it. */
    protected Btn area(Object action, float x, float y, float w, float h, boolean selected) {
        Btn b = new Btn(action, "", Kind.AREA, x - sink.ox, y - sink.oy, w, h);
        b.selected = selected;
        sink.buttons.add(b);
        return b;
    }

    /** 2.14.0: a page button in From Zero's look: filled with the player's dark colour, lit while its page is open. */
    protected void pageTab(Object action, String caption, float x, float y, float w, float h, boolean on) {
        Btn b = new Btn(action, "", Kind.PAGE, x - sink.ox, y - sink.oy, w, h);
        b.selected = on;
        sink.buttons.add(b);
        label(caption, Misc.getBrightPlayerColor(), x, y, w, h, Alignment.MID, Fonts.DEFAULT_SMALL);
    }

    private static Color mix(Color a, Color b) {
        return new Color((a.getRed() + b.getRed()) / 2, (a.getGreen() + b.getGreen()) / 2, (a.getBlue() + b.getBlue()) / 2);
    }

    protected void box(float x, float y, float w, float h) {
        sink.boxes.add(new Box(x - sink.ox, y - sink.oy, w, h, CARD, edge()));
    }

    /**
     * 2.6.0 (the author: an empty page's message should be "prominent in the center with a backdrop", readable while
     * docked with the market picture behind the screen): a solid panel in the middle of the page, a title in the
     * game's Orbitron font and the message under it. 2.8.0: near black, framed and titled in the player's colour.
     */
    protected void notice(String title, String message) {
        float w = Math.min(680f, width - 40f);
        List<String> lines = noticeLines(message, w - 60f);
        float lineH = 24f, h = 76f + lines.size() * lineH + 16f;
        float x = (width - w) / 2f, y = Math.max(60f, (height - h) / 2f);
        sink.boxes.add(new Box(x - sink.ox, y - sink.oy, w, h, new Color(0, 0, 0, 240), accent()));
        label(title, accent(), x + 20f, y + 20f, w - 40f, 30f, Alignment.MID, Fonts.ORBITRON_24AABOLD);
        // One label per line, so every line is centered (a wrapped label centers only its block).
        for (int i = 0; i < lines.size(); i++) {
            label(lines.get(i), Misc.getTextColor(), x + 30f, y + 64f + i * lineH, w - 60f, lineH, Alignment.MID,
                    Fonts.INSIGNIA_LARGE);
        }
    }

    /** The message cut into lines that fit the width in the notice font; one line when it cannot be measured. */
    private static List<String> noticeLines(String message, float max) {
        List<String> out = new ArrayList<>();
        try {
            StringBuilder line = new StringBuilder();
            for (String word : message.split(" ")) {
                String next = line.length() == 0 ? word : line + " " + word;
                if (line.length() > 0 && Global.getSettings().computeStringWidth(next, Fonts.INSIGNIA_LARGE) > max) {
                    out.add(line.toString());
                    line = new StringBuilder(word);
                } else {
                    line = new StringBuilder(next);
                }
            }
            if (line.length() > 0) out.add(line.toString());
        } catch (Throwable t) {
            out.clear();
            out.add(message);
        }
        return out;
    }

    /** A 16 by 10 picture, cropped from the middle to fit the box. */
    protected void picture(String path, float x, float y, float w, float h) {
        if (path != null) sink.pics.add(new Pic(path, x - sink.ox, y - sink.oy, w, h, PICTURE_ASPECT));
    }

    /** A small icon (1.5.0): any shape, loaded on first use and kept. */
    protected void icon(String path, float x, float y, float w, float h, float aspect) {
        if (path == null) return;
        landlordsector.Art.ensure(path);
        sink.pics.add(new Pic(path, x - sink.ox, y - sink.oy, w, h, aspect));
    }

    /** A square picture (a portrait). */
    protected void portrait(String path, float x, float y, float size) {
        if (path != null) sink.pics.add(new Pic(path, x - sink.ox, y - sink.oy, size, size, 1f));
    }

    // ---- Tooltips ----

    /** Plain tooltip lines. */
    protected void tip(float x, float y, float w, float h, String title, String... lines) {
        List<String[]> l = new ArrayList<>();
        for (String s : lines) if (s != null && !s.isEmpty()) l.add(new String[] {s, null});
        sink.tips.add(new Tip(x - sink.ox, y - sink.oy, w, h, title, l));
    }

    /** Tooltip lines with a color each: {text, "+"} green, {text, "-"} red, {text, null} plain. */
    protected void tipColored(float x, float y, float w, float h, String title, List<String[]> lines) {
        sink.tips.add(new Tip(x - sink.ox, y - sink.oy, w, h, title, lines));
    }

    /** "+" green, "-" red, "g" gold, anything else the plain text color. */
    public static Color colorOf(String code) {
        if ("+".equals(code)) return Misc.getPositiveHighlightColor();
        if ("-".equals(code)) return Misc.getNegativeHighlightColor();
        if ("g".equals(code)) return Misc.getHighlightColor();
        return Misc.getTextColor();
    }

    /**
     * Colors parts of a label: {@code line} is {text, color, part, color, part, color, ...} (Andrzej, 0.3.6: in
     * "Likes homes that are Tranquil" only "Likes" and "Tranquil" are colored, each by its own good or bad). Only
     * parts found in {@code shown} (one wrapped row of the line) are colored, in the order they appear.
     */
    public static void highlight(LabelAPI label, String shown, String[] line) {
        if (line == null || line.length < 4 || shown == null) return;
        List<Object[]> found = new ArrayList<>();
        int from = 0;
        for (int i = 2; i + 1 < line.length; i += 2) {
            String part = line[i];
            if (part == null || part.isEmpty()) continue;
            int at = shown.indexOf(part, from);
            if (at < 0) at = shown.indexOf(part);
            if (at < 0) continue;
            found.add(new Object[] {at, part, colorOf(line[i + 1])});
            from = at + part.length();
        }
        if (found.isEmpty()) return;
        found.sort((a, b) -> Integer.compare((Integer) a[0], (Integer) b[0]));
        String[] parts = new String[found.size()];
        Color[] colors = new Color[found.size()];
        for (int i = 0; i < found.size(); i++) {
            parts[i] = (String) found.get(i)[1];
            colors[i] = (Color) found.get(i)[2];
        }
        label.setHighlight(parts);
        label.setHighlightColors(colors);
    }

    // ---- Wrapped text ----

    /** Splits text into lines no wider than {@code w}, measured with the small font. */
    protected float textWidth(String text) {
        if (probe == null) probe = Global.getSettings().createLabel("", Fonts.DEFAULT_SMALL);
        return probe.computeTextWidth(text);
    }

    protected List<String> wrap(String text, float w) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            out.add("");
            return out;
        }
        if (probe == null) probe = Global.getSettings().createLabel("", Fonts.DEFAULT_SMALL);
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            String next = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && probe.computeTextWidth(next) > w) {
                out.add(line.toString());
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(next);
            }
        }
        if (line.length() > 0) out.add(line.toString());
        return out;
    }

    /**
     * Text wrapped to {@code w}, with its first {@code coloredChars} characters in {@code colored} and the
     * rest in {@code plain}.
     *
     * @return the height used
     */
    protected float wrapped(String text, int coloredChars, Color colored, Color plain, float x, float y, float w) {
        List<String> lines = wrap(text, w);
        int done = 0;
        float yy = y;
        for (String line : lines) {
            LabelAPI l = label(line, plain, x, yy, w, 18f, Alignment.LMID, Fonts.DEFAULT_SMALL);
            int start = done;
            if (coloredChars > start && !line.isEmpty()) {
                int upTo = Math.min(line.length(), coloredChars - start);
                // Trimmed: a highlight that ends in a space colors nothing (2.13.0).
                l.setHighlight(line.substring(0, upTo).trim());
                l.setHighlightColor(colored);
            }
            done = start + line.length() + 1;
            yy += 18f;
        }
        return yy - y;
    }

    /** A bar filled to {@code share} (0 to 1). */
    protected void bar(float x, float y, float w, float h, float share, Color fill) {
        sink.bars.add(new Bar(x - sink.ox, y - sink.oy, w, h, share, fill));
    }

    // ---- Engine callbacks ----

    @Override
    public void positionChanged(PositionAPI position) {
        this.p = position;
        if (main != null) main.pos = position;
    }

    /** 2.8.0: a game button was pressed; acted on in the next advance, outside the button's own click handling. */
    private Object pressed;

    @Override
    public void buttonPressed(Object buttonId) {
        pressed = buttonId;
    }

    @Override
    public void advance(float amount) {
        if (p == null || panel == null) return;
        if (pressed != null) {
            Object action = pressed;
            pressed = null;
            // 1.9.1: a click on a button closes an open text box (it kept taking every key with nothing on screen).
            stopTyping();
            onAction(action);
            return;
        }
        float scale = Global.getSettings().getScreenScaleMult();
        float mx = Mouse.getX() / scale - p.getX();
        float my = p.getY() + p.getHeight() - Mouse.getY() / scale;
        boolean inside = mx >= 0 && my >= 0 && mx <= p.getWidth() && my <= p.getHeight();
        mouseX = mx;
        mouseY = my;
        boolean held = Mouse.isButtonDown(0);
        if (dragging != null) {
            if (!held) {
                // Let go: over a drop zone, or anywhere else.
                Drag drag = dragging;
                dragging = null;
                wasDown = false;
                Object zone = null;
                if (inside) for (Drag z : dropZones) if (z.contains(mx, my)) zone = z.key;
                onDrop(drag.key, zone);
            }
            return;
        }
        boolean down = held;
        boolean clicked = down && !wasDown;
        wasDown = down;
        if (!clicked || !inside) return;
        for (Drag d : draggables) {
            if (!d.contains(mx, my)) continue;
            dragging = d;
            Global.getSoundPlayer().playUISound("ui_cargo_special_industrial_pickup", 1f, 1f);
            return;
        }
    }

    @Override
    public void processInput(List<InputEventAPI> events) {
        if (events == null) return;
        for (InputEventAPI e : events) {
            if (e.isConsumed()) continue;
            if (e.isMouseScrollEvent()) {
                // 0.8.0: the mouse wheel, positive up.
                if (onScroll(e.getEventValue() > 0 ? 1 : -1, mouseX, mouseY)) {
                    e.consume();
                }
                continue;
            }
            if (typeKey(e)) continue;
            if (!e.isKeyDownEvent()) continue;
            if (e.getEventValue() == Keyboard.KEY_ESCAPE) {
                // Only take Escape when this panel uses it, so the Manage screen can still close on it.
                if (onEscape()) e.consume();
                return;
            }
            if (onKey(e.getEventValue())) {
                e.consume();
                return;
            }
        }
    }

    @Override
    public void render(float alphaMult) {
        if (p == null || dragging == null) return;
        drawPos = p;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            for (Drag z : dropZones) {
                if (z.contains(mouseX, mouseY)) frame(z.x, z.y, z.w, z.h, accent(), alphaMult);
            }
            if (dragging.icon != null) {
                sprite(dragging.icon, mouseX - dragging.w / 2f, mouseY - dragging.h / 2f, dragging.w, dragging.h,
                        alphaMult * 0.85f, 1f);
            }
        } finally {
            GL11.glPopAttrib();
        }
    }

    /** True while the player holds something picked up with {@link #draggable}. */
    protected boolean isDragging() {
        return dragging != null;
    }

    @Override
    public void renderBelow(float alphaMult) {
        if (p == null || main == null) return;
        main.pos = p;
        drawPos = p;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            drawBackground(alphaMult);
            drawSink(main, alphaMult);
        } finally {
            GL11.glPopAttrib();
        }
    }

    /** A sink's boxes, pictures and bars, from its own top left. */
    private void drawSink(Sink s, float alphaMult) {
        PositionAPI was = drawPos;
        drawPos = s.pos;
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            for (Box b : s.boxes) {
                quad(b.x, b.y, b.w, b.h, b.fill, alphaMult);
                frame(b.x, b.y, b.w, b.h, b.edge, alphaMult * 0.8f);
            }
            for (Pic pic : s.pics) {
                sprite(pic.path, pic.x, pic.y, pic.w, pic.h, alphaMult, pic.aspect);
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                frame(pic.x, pic.y, pic.w, pic.h, edge(), alphaMult);
            }
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            for (Bar b : s.bars) {
                quad(b.x, b.y, b.w, b.h, TROUGH, alphaMult);
                quad(b.x, b.y, b.w * Math.max(0f, Math.min(1f, b.share)), b.h, b.fill, alphaMult);
                frame(b.x, b.y, b.w, b.h, edge(), alphaMult);
            }
        } finally {
            drawPos = was;
        }
    }

    // ---- Drawing helpers, all in top-down coordinates of what is being drawn (the page or a column) ----

    protected float glX(float x) {
        PositionAPI at = drawPos != null ? drawPos : p;
        return at.getX() + x;
    }

    protected float glY(float y, float h) {
        PositionAPI at = drawPos != null ? drawPos : p;
        return at.getY() + at.getHeight() - y - h;
    }

    protected void quad(float x, float y, float w, float h, Color c, float alpha) {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, c.getAlpha() / 255f * alpha);
        float gx = glX(x);
        float gy = glY(y, h);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glVertex2f(gx, gy);
        GL11.glVertex2f(gx + w, gy);
        GL11.glVertex2f(gx + w, gy + h);
        GL11.glVertex2f(gx, gy + h);
        GL11.glEnd();
    }

    protected void frame(float x, float y, float w, float h, Color c, float alpha) {
        quad(x, y, w, 1f, c, alpha);
        quad(x, y + h - 1f, w, 1f, c, alpha);
        quad(x, y, 1f, h, c, alpha);
        quad(x + w - 1f, y, 1f, h, c, alpha);
    }

    /** Pictures are drawn as 16 by 10 and cropped from the middle to fit a box of another shape. */
    public static final float PICTURE_ASPECT = 1.6f;

    protected void sprite(String path, float x, float y, float w, float h, float alpha) {
        sprite(path, x, y, w, h, alpha, PICTURE_ASPECT);
    }

    protected void sprite(String path, float x, float y, float w, float h, float alpha, float aspect) {
        if (path == null || w <= 0f || h <= 0f) return;
        landlordsector.Art.use(path);
        SpriteAPI s = Global.getSettings().getSprite(path);
        if (s == null) return;
        // Absolute texture window every frame, so a shared sprite never drifts.
        float tw = s.getTextureWidth();
        float th = s.getTextureHeight();
        float box = w / h;
        if (box > aspect) {
            float keep = aspect / box;
            s.setTexX(0f);
            s.setTexWidth(tw);
            s.setTexY(th * (1f - keep) / 2f);
            s.setTexHeight(th * keep);
        } else {
            float keep = box / aspect;
            s.setTexX(tw * (1f - keep) / 2f);
            s.setTexWidth(tw * keep);
            s.setTexY(0f);
            s.setTexHeight(th);
        }
        s.setSize(w, h);
        s.setAlphaMult(alpha);
        s.setNormalBlend();
        s.render(glX(x), glY(y, h));
    }
}
