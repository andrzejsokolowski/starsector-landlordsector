package landlordsector.manage;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.Fonts;
import com.fs.starfarer.api.util.Misc;

import landlordsector.Actions;
import landlordsector.Builders;
import landlordsector.Builds;
import landlordsector.Construction;
import landlordsector.Desirability;
import landlordsector.Order;
import landlordsector.Portfolio;
import landlordsector.Property;
import landlordsector.PropertyStats;
import landlordsector.RentSetting;
import landlordsector.Surroundings;
import landlordsector.Tier;
import landlordsector.TierTable;
import landlordsector.data.BuildTable;
import landlordsector.data.BuilderDefs;
import landlordsector.data.Environment;
import landlordsector.data.Upgrades;
import landlordsector.ui.PropertyView;
import landlordsector.ui.Tips;
import oddiszcommons.manage.ManagePage;

/**
 * 2.0.0 (the author: "a dedicated screen under manage that lets you pick a planet to build on thats your colony"): the
 * Construction page of the Manage screen. Build: your colonies on the left, the home you plan in the middle (size,
 * the building it goes next to, finish, crew, price, upgrades, furniture) and its sheet on the right with what it
 * costs and how much the colony's families want it. Crews: the queues, more crews and the building companies. For
 * sale: every home of yours waiting for a family, with its price.
 */
public class ConstructionPage implements ManagePage {

    public static final String PAGE_ID = "landlordsector_construction";

    private enum Mode { BUILD, AREAS, CREWS, SALE }

    private Mode mode = Mode.BUILD;
    private String selectedColony;
    /** 2.3.0 Areas tab: the building and the area upgrade picked to order. */
    private String areaPlace, areaPick;
    /** The colony the plan was made for: another colony starts a fresh plan. */
    private String planColony;
    private final Builds.Plan plan = new Builds.Plan();
    private final Map<Mode, Integer> skips = new EnumMap<>(Mode.class);
    private int colonyPage;
    private String message = "";
    private Color messageColor = Misc.getTextColor();

    @Override
    public CustomPanelAPI createPanel(float width, float height) {
        message = "";
        View view = new View(width, height);
        CustomPanelAPI panel = Global.getSettings().createCustom(width, height, view);
        view.attach(panel);
        return panel;
    }

    /** A fresh plan for this colony: the size its families want most (that it allows), next to nothing. */
    private void resetPlan(MarketAPI m) {
        Tier best = null;
        int want = BuildTable.peakTier(m.getSize());
        for (Tier t : TierTable.all()) {
            if (m.getSize() < t.minSize) continue;
            if (best == null || Math.abs(t.index - want) < Math.abs(best.index - want)) best = t;
        }
        plan.tierId = best != null ? best.id : TierTable.all().get(0).id;
        plan.neighbor = Environment.NOTHING;
        plan.upgrades.clear();
        plan.furniture.clear();
        plan.reroll();
        Construction c = Portfolio.get().construction();
        if (plan.crew >= c.crews) plan.crew = 0;
        planColony = m.getId();
    }

    final class View extends PropertyView {

        private static final float LIST_W = 240f;
        private static final float ROW_H = 50f;
        private static final float TOP = 96f;
        private static final float PLAN_W = 470f;
        private static final float BH = 26f;

        /** One piece of a scrolling column: its height, the gap after it and how it draws at a y. */
        private final class Block {
            final float h, gap;
            final java.util.function.Consumer<Float> draw;

            Block(float h, float gap, java.util.function.Consumer<Float> draw) {
                this.h = h;
                this.gap = gap;
                this.draw = draw;
            }
        }

        private boolean bar;
        private float barX, barTop, barH, thumbY, thumbH;
        private float scrollX0, scrollX1, scrollTop, scrollBottom;

        View(float width, float height) {
            super(width, height);
        }

        @Override
        protected void build() {
            Construction c = Portfolio.get().construction();
            List<MarketAPI> colonies = Builds.colonies();
            int forSale = 0;
            for (Property p : Portfolio.get().properties()) if (p.forSale) forSale++;
            title("Construction", 10f, 8f, 300f);
            float bx = width - 8f - 4 * 160f;
            modeButton(Mode.BUILD, "Build", "B", bx);
            modeButton(Mode.AREAS, "Areas", "A", bx + 160f);
            modeButton(Mode.CREWS, "Crews: " + c.crews, "C", bx + 320f);
            modeButton(Mode.SALE, "For sale: " + forSale, "S", bx + 480f);
            int building = c.orders().size();
            text("Crews: " + c.crews + " of " + BuildTable.maxCrews() + ", " + building
                    + (building == 1 ? " home" : " homes") + " ordered. Homes for sale: " + forSale + ". Credits: "
                    + Misc.getDGSCredits(Actions.credits()) + ".", 10f, 38f, width - 20f);
            text("Last month: " + c.lastSold + (c.lastSold == 1 ? " home" : " homes") + " sold to families for "
                    + Misc.getDGSCredits(c.lastSales) + ", property tax " + Misc.getDGSCredits(Portfolio.get().lastTax)
                    + ".", Misc.getGrayColor(), 10f, 56f, width - 20f);
            text(message, messageColor, 10f, 74f, width - 20f);
            bar = false;
            switch (mode) {
                case AREAS:
                    buildAreas(colonies);
                    break;
                case CREWS:
                    buildCrews();
                    break;
                case SALE:
                    buildSale();
                    break;
                default:
                    buildPlan(colonies);
            }
        }

        private void modeButton(Mode m, String caption, String key, float x) {
            Btn b = hotkeyButton("mode:" + m.name(), caption, key, x, 8f, 152f, 26f);
            b.selected = mode == m;
        }

        /** B, C and S switch Build, Crews and For sale. */
        @Override
        protected boolean onKey(int key) {
            String a = null;
            switch (key) {
                case org.lwjgl.input.Keyboard.KEY_B: a = "mode:BUILD"; break;
                case org.lwjgl.input.Keyboard.KEY_A: a = "mode:AREAS"; break;
                case org.lwjgl.input.Keyboard.KEY_C: a = "mode:CREWS"; break;
                case org.lwjgl.input.Keyboard.KEY_S: a = "mode:SALE"; break;
                default: break;
            }
            if (a == null) return false;
            onAction(a);
            return true;
        }

        // ---- Scrolling columns (as on the Family page) ----

        private void layOut(List<Block> blocks, float x, float w, float top, float bottom) {
            scrollX0 = x;
            scrollX1 = x + w;
            scrollTop = top;
            scrollBottom = bottom;
            float room = bottom - top;
            int maxSkip = blocks.size();
            float tail = 0f;
            for (int i = blocks.size() - 1; i >= 0; i--) {
                tail += blocks.get(i).h + blocks.get(i).gap;
                if (tail - blocks.get(i).gap > room) break;
                maxSkip = i;
            }
            if (blocks.isEmpty()) maxSkip = 0;
            int skip = Math.max(0, Math.min(skips.getOrDefault(mode, 0), maxSkip));
            skips.put(mode, skip);
            float total = 0f, hidden = 0f, shown = 0f;
            for (int i = 0; i < blocks.size(); i++) {
                total += blocks.get(i).h + blocks.get(i).gap;
                if (i < skip) hidden += blocks.get(i).h + blocks.get(i).gap;
            }
            float y = top;
            boolean cut = false;
            for (int i = skip; i < blocks.size(); i++) {
                Block b = blocks.get(i);
                if (y + b.h > bottom) {
                    cut = true;
                    break;
                }
                b.draw.accept(y);
                shown += b.h + b.gap;
                y += b.h + b.gap;
            }
            bar = skip > 0 || cut;
            if (!bar || total <= 0f) return;
            barX = x + w + 6f;
            barTop = top;
            barH = room;
            thumbH = Math.min(barH, Math.max(16f, barH * shown / total));
            thumbY = Math.min(barTop + barH - thumbH, barTop + barH * hidden / total);
        }

        @Override
        protected boolean onScroll(int dir, float x, float y) {
            if (!bar || x < scrollX0 || x > scrollX1 + 16f || y < scrollTop || y > scrollBottom) return false;
            skips.put(mode, skips.getOrDefault(mode, 0) - dir);
            rebuild();
            return true;
        }

        @Override
        public void renderBelow(float alphaMult) {
            super.renderBelow(alphaMult);
            if (!bar) return;
            quad(barX, barTop, 4f, barH, Misc.getDarkPlayerColor(), 0.4f * alphaMult);
            quad(barX, thumbY, 4f, thumbH, Misc.getBasePlayerColor(), 0.8f * alphaMult);
        }

        /** Buttons in rows of three: returns the height they take. */
        private float grid(int count) {
            int rows = (count + 2) / 3;
            return rows * (BH + 4f);
        }

        private float cellX(float x, float w, int i) {
            return x + (i % 3) * ((w - 8f) / 3f + 4f);
        }

        private float cellY(float y, int i) {
            return y + (i / 3) * (BH + 4f);
        }

        private float cellW(float w) {
            return (w - 8f) / 3f;
        }

        // ---- Build ----

        private void buildPlan(List<MarketAPI> colonies) {
            if (colonies.isEmpty()) {
                text("You have no colony of size 3 or more to build on. Homes are built on your own colonies.",
                        Misc.getGrayColor(), 10f, TOP + 10f, width - 20f);
                return;
            }
            MarketAPI m = null;
            for (MarketAPI c : colonies) if (c.getId().equals(selectedColony)) m = c;
            if (m == null) m = colonies.get(0);
            selectedColony = m.getId();
            if (!m.getId().equals(planColony)) resetPlan(m);
            colonyList(colonies, m);
            float x0 = 8f + LIST_W + 16f;
            colonyHeader(m, x0, TOP, width - x0 - 8f);
            float planX = x0;
            float sheetX = planX + PLAN_W + 24f;
            layOut(planBlocks(m), planX, PLAN_W, TOP + 54f, height - 10f);
            planSheet(m, sheetX, TOP + 54f, width - sheetX - 8f);
        }

        private void colonyList(List<MarketAPI> colonies, MarketAPI chosen) {
            int perPage = Math.max(1, (int) ((height - TOP - 44f) / (ROW_H + 4f)));
            int pages = Math.max(1, (colonies.size() + perPage - 1) / perPage);
            colonyPage = Math.max(0, Math.min(colonyPage, pages - 1));
            int first = colonyPage * perPage;
            int last = Math.min(colonies.size(), first + perPage);
            for (int i = first; i < last; i++) {
                MarketAPI m = colonies.get(i);
                float y = TOP + (i - first) * (ROW_H + 4f);
                area("colony:" + m.getId(), 8f, y, LIST_W, ROW_H, m == chosen);
                text(m.getName(), Misc.getHighlightColor(), 18f, y + 5f, LIST_W - 20f);
                int fam = Builds.families(m);
                int homes = Builds.homesOn(m);
                text("Size " + m.getSize() + ": " + homes + (homes == 1 ? " home, " : " homes, ") + fam
                        + (fam == 1 ? " family looking" : " families looking"), Misc.getGrayColor(), 18f, y + 25f,
                        LIST_W - 20f);
            }
            if (pages > 1) {
                float fy = height - 36f;
                button("cprev", "<", 8f, fy, 40f, 28f, colonyPage > 0);
                label("Page " + (colonyPage + 1) + " of " + pages, Misc.getTextColor(), 52f, fy, LIST_W - 88f, 28f,
                        Alignment.MID, Fonts.DEFAULT_SMALL);
                button("cnext", ">", 8f + LIST_W - 40f, fy, 40f, 28f, colonyPage < pages - 1);
            }
        }

        /** "Eochu Bres, size 6: 17 families want a home here..." and the families looking, with the growth it gives. */
        private void colonyHeader(MarketAPI m, float x, float y, float w) {
            int npc = Builds.npcHomes(m), yours = Portfolio.get().countAt(m.getId()), queued = Builds.queued(m);
            int wanted = Builds.wanted(m);
            text(m.getName() + ", size " + m.getSize() + ": " + wanted + (wanted == 1 ? " family wants" : " families want")
                    + " a home here. Families own " + npc + ", you own " + yours + ", " + queued + " being built.",
                    Misc.getTextColor(), x, y, w);
            tip(x, y, Math.min(w, 700f), 20f, "Homes on " + m.getName(), "Each building has room for a number of homes"
                    + " next to it: few by the city center, more by the spaceport and the industries. Hover a building"
                    + " under Next to for its room. All together: " + Builds.totalSlots(m) + " homes.");
            int fam = Builds.families(m), sale = Builds.onMarket(m);
            float g = Builds.growth(m);
            String housing = g <= -0.05f ? " Housing shortage: growth " + Math.round(g) + "."
                    : (g >= 0.05f ? " Homes to spare: growth +" + Math.round(g) + "." : "");
            String line = fam + (fam == 1 ? " family is" : " families are") + " looking for a home, " + sale
                    + (sale == 1 ? " home is" : " homes are") + " for sale." + housing;
            com.fs.starfarer.api.ui.LabelAPI l = text(line, Misc.getGrayColor(), x, y + 20f, w);
            if (!housing.isEmpty()) {
                l.setHighlight(housing.trim());
                l.setHighlightColor(g < 0f ? Misc.getNegativeHighlightColor() : Misc.getPositiveHighlightColor());
            }
            tip(x, y + 20f, Math.min(w, 700f), 20f, "Families and growth", "Each month about "
                    + BuildTable.arrivalsFor(Builds.wanted(m)) + " families arrive looking for a home, until every"
                    + " family here has one. Each family buys one home up for sale on this colony.",
                    "Too few homes for sale lowers growth" + (m.getSize() < BuildTable.shortageFromSize
                            ? " from size " + BuildTable.shortageFromSize : "") + ", homes to spare raise it, up to "
                            + Math.round(BuildTable.growthMax) + " either way.");
        }

        private List<Block> planBlocks(MarketAPI m) {
            List<Block> out = new ArrayList<>();
            float w = PLAN_W;
            float cw = cellW(w);
            Tier tier = TierTable.get(plan.tierId);
            if (tier == null) tier = TierTable.all().get(0);
            final Tier t = tier;
            // Size.
            List<Tier> tiers = TierTable.all();
            out.add(new Block(20f + grid(tiers.size()), 8f, y -> {
                float px = scrollX0;
                text("Size", Misc.getGrayColor(), px, y, w);
                for (int i = 0; i < tiers.size(); i++) {
                    Tier ti = tiers.get(i);
                    boolean ok = m.getSize() >= ti.minSize;
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    Btn b = button("tier:" + ti.id, ti.name, bx, by, cw, BH, ok);
                    b.selected = ti.id.equals(plan.tierId);
                    tip(bx, by, cw, BH, ti.name, ok ? "How much this colony's families want "
                            + PropertyStats.article(ti.name.toLowerCase()) + ": "
                            + Math.round(BuildTable.sizeDesire(ti.index, m.getSize())) + " of 100 for a plain one. A"
                            + " better home raises that, a worse one lowers it."
                            : "Needs a colony of size " + ti.minSize + ".");
                }
            }));
            // Next to.
            List<String> nbs = Builds.neighbors(m);
            out.add(new Block(20f + grid(nbs.size()), 8f, y -> {
                float px = scrollX0;
                text("Next to", Misc.getGrayColor(), px, y, w);
                for (int i = 0; i < nbs.size(); i++) {
                    String id = nbs.get(i);
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    boolean on = id.equals(Surroundings.current(m, plan.neighbor));
                    // 2.2.0: a building whose room is full can't take another home.
                    boolean room = Builds.slotsFree(m, id) > 0;
                    Btn b = button("nb:" + id, Surroundings.area(m, id), bx, by, cw, BH, on || room);
                    b.selected = on;
                    tipColored(bx, by, cw, BH, Surroundings.nextTo(m, id), neighborLines(m, id));
                }
            }));
            // Finish.
            List<BuildTable.Option> finishes = BuildTable.finishes();
            out.add(new Block(20f + grid(finishes.size()), 8f, y -> {
                float px = scrollX0;
                text("Finish", Misc.getGrayColor(), px, y, w);
                for (int i = 0; i < finishes.size(); i++) {
                    BuildTable.Option o = finishes.get(i);
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    Btn b = button("finish:" + o.id, o.name, bx, by, cw, BH, true);
                    b.selected = o.id.equals(BuildTable.finish(plan.finish).id);
                    tip(bx, by, cw, BH, o.name + " finish", finishLine(o));
                }
            }));
            // Crew.
            Construction c = Portfolio.get().construction();
            out.add(new Block(20f + grid(c.crews), 8f, y -> {
                float px = scrollX0;
                text("Crew", Misc.getGrayColor(), px, y, w);
                for (int i = 0; i < c.crews; i++) {
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    int q = c.queue(i).size();
                    Btn b = button("crew:" + i, "Crew " + (i + 1) + (q > 0 ? " (" + q + " queued)" : ""), bx, by, cw,
                            BH, true);
                    b.selected = plan.crew == i;
                    BuilderDefs.Def d = BuilderDefs.get(c.companyOf(i));
                    tip(bx, by, cw, BH, "Crew " + (i + 1) + ": " + d.name, d.perk, freeLine(i));
                }
            }));
            // Price.
            out.add(new Block(BH + 20f, 8f, y -> {
                float px = scrollX0;
                text("Price", Misc.getGrayColor(), px, y, w);
                BuildTable.Option price = BuildTable.price(plan.salePrice);
                List<BuildTable.Option> all = BuildTable.prices();
                button("pricedown", "<", px, y + 20f, 30f, BH, all.indexOf(price) > 0);
                label(price.name, Misc.getHighlightColor(), px + 34f, y + 20f, 100f, BH, Alignment.MID,
                        Fonts.DEFAULT_SMALL);
                button("priceup", ">", px + 138f, y + 20f, 30f, BH, all.indexOf(price) < all.size() - 1);
                text(price.keep ? "Yours when it is done" : Math.round(price.mult * 100f) + "% of the value",
                        Misc.getGrayColor(), px + 180f, y + 24f, w - 180f);
                tip(px, y + 20f, 168f, BH, "Price", "What you ask families for the home, as a share of its value."
                        + " A lower price makes them buy sooner. Families who want a home a lot still buy it at a"
                        + " high price.", "Not for sale: no family buys it. When it is done it is yours to rent out or"
                        + " live in, if your home limit allows. You can change the price any time on the For sale tab.");
            }));
            // Upgrades.
            List<Upgrades.Def> ups = Builds.upgradeChoices(m, t);
            out.add(new Block(20f + Math.max(20f, grid(ups.size())), 8f, y -> {
                float px = scrollX0;
                text("Upgrades: " + Math.round(BuildTable.upgradeShare * 100f) + "% of the price, +"
                        + Math.round(BuildTable.upgradeDays * 100f) + "% work each", Misc.getGrayColor(), px, y, w);
                if (ups.isEmpty()) text("None fit this size.", Misc.getGrayColor(), px, y + 20f, w);
                for (int i = 0; i < ups.size(); i++) {
                    Upgrades.Def d = ups.get(i);
                    boolean on = plan.upgrades.contains(d.id);
                    String clash = on ? null : Upgrades.clash(d, plan.upgrades);
                    // 2.1.1: an upgrade that would do nothing here (cooling on a cold world) can't be picked.
                    boolean useless = Builds.useless(m, d);
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    Btn b = button("up:" + d.id, d.name, bx, by, cw, BH, on || (clash == null && !useless));
                    b.selected = on;
                    List<String[]> lines = new ArrayList<>(Tips.upgrade(d));
                    if (clash != null) {
                        Upgrades.Def o = Upgrades.get(clash);
                        lines.add(new String[] {"Does not go with " + (o != null ? o.name : clash) + ".", "-"});
                    }
                    if (useless) lines.add(new String[] {"It would do nothing on " + m.getName() + ".", "-"});
                    tipColored(bx, by, cw, BH, d.name, lines);
                }
            }));
            // Furniture from your storage.
            List<Upgrades.Def> stored = new ArrayList<>();
            for (Upgrades.Def d : Upgrades.of(Upgrades.Kind.FURNITURE)) {
                if (Portfolio.get().furnitureCount(d.id) > 0) stored.add(d);
            }
            Property preview = Builds.preview(m, plan);
            out.add(new Block(20f + Math.max(20f, grid(stored.size())), 8f, y -> {
                float px = scrollX0;
                text("Furniture from your storage: " + plan.furniture.size() + " of " + t.slots,
                        Misc.getGrayColor(), px, y, w);
                if (stored.isEmpty()) {
                    text("Your furniture storage is empty.", Misc.getGrayColor(), px, y + 20f, w);
                }
                for (int i = 0; i < stored.size(); i++) {
                    Upgrades.Def d = stored.get(i);
                    boolean on = plan.furniture.contains(d.id);
                    boolean fits = Upgrades.fits(d, preview);
                    boolean ok = on || (fits && plan.furniture.size() < t.slots);
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    Btn b = button("fur:" + d.id, d.name + " (" + Portfolio.get().furnitureCount(d.id) + ")", bx, by, cw,
                            BH, ok);
                    b.selected = on;
                    List<String[]> lines = new ArrayList<>(Tips.upgrade(d));
                    if (!fits) lines.add(new String[] {"Does not fit " + PropertyStats.article(t.name.toLowerCase())
                            + ".", "-"});
                    tipColored(bx, by, cw, BH, d.name, lines);
                }
            }));
            return out;
        }

        /** What the building next door does to a home: land price, Commute, Air, Noise and the rest. */
        private List<String[]> neighborLines(MarketAPI m, String id) {
            List<String[]> out = new ArrayList<>();
            Environment.Neighbor n = Surroundings.neighbor(m, id);
            if (Math.abs(n.price - 1f) > 0.005f) {
                String x = "x" + two(n.price);
                out.add(new String[] {"Land and value: " + x, null, x, n.price > 1f ? "+" : "-"});
            }
            for (Environment.Score sc : Environment.scores()) {
                float v = n.score(sc.id);
                if (Math.abs(v) < 0.5f) continue;
                String num = (v > 0f ? "+" : "") + Math.round(v);
                out.add(new String[] {sc.name + ": " + num, null, num, v > 0f ? "+" : "-"});
            }
            if (n.security != 0f) {
                String num = (n.security > 0f ? "+" : "") + Math.round(n.security);
                out.add(new String[] {"Security: " + num, null, num, n.security > 0f ? "+" : "-"});
            }
            if (n.happiness != 0f) {
                String num = (n.happiness > 0f ? "+" : "") + Math.round(n.happiness);
                out.add(new String[] {"Tenant happiness: " + num, null, num, n.happiness > 0f ? "+" : "-"});
            }
            if (out.isEmpty()) out.add(new String[] {"A plain residential area.", null});
            // 2.2.0: its room for homes and how fast homes go up there.
            if (Math.abs(n.build - 1f) > 0.005f) {
                String x = "x" + two(n.build);
                out.add(new String[] {"Building speed: " + x, null, x, n.build > 1f ? "+" : "-"});
            }
            int used = Builds.slotsUsed(m, id), slots = Builds.slots(m, id);
            String room = used + " of " + slots;
            out.add(new String[] {"Homes here: " + room + (used >= slots ? ", full" : ""), null, room,
                    used >= slots ? "-" : "+"});
            // 2.3.0: the area upgrades built there.
            List<String> names = new ArrayList<>();
            for (String a : Builds.areasAt(m, id)) {
                landlordsector.data.Areas.Def d = landlordsector.data.Areas.get(a);
                if (d != null) names.add(d.name);
            }
            if (!names.isEmpty()) out.add(new String[] {"Built here: " + String.join(", ", names), "+"});
            return out;
        }

        private String finishLine(BuildTable.Option o) {
            String cost = Math.abs(o.mult - 1f) < 0.005f ? "The plain price." : "Costs "
                    + Math.round((o.mult - 1f) * 100f) + "% more.";
            String bad = o.badTraits <= 0.001f ? " No bad house traits." : (o.badTraits < 0.999f ? " Bad house traits are "
                    + (Math.abs(o.badTraits - 0.5f) < 0.01f ? "half as" : Math.round(o.badTraits * 100f) + "% as")
                    + " likely." : " Bad house traits as usual.");
            String good = o.goodRolls > 0 ? " One more good trait." : "";
            // 2.2.0 (the author: "better finishes should also take more time").
            String time = o.days > 1.005f ? " Takes " + Math.round((o.days - 1f) * 100f) + "% longer to build." : "";
            return cost + bad + good + time;
        }

        private String freeLine(int crew) {
            List<Order> q = Portfolio.get().construction().queue(crew);
            if (q.isEmpty()) return "Free now.";
            int days = Math.round(Builds.daysLeft(q.get(q.size() - 1)));
            return q.size() + (q.size() == 1 ? " home" : " homes") + " in the queue, free in about " + days
                    + (days == 1 ? " day." : " days.");
        }

        /** The planned home's sheet, with its price, cost and work, and the Order button under it. */
        private void planSheet(MarketAPI m, float x, float y, float w) {
            Property pv = Builds.preview(m, plan);
            PropertyStats st = pv.stats();
            Builds.Cost cost = Builds.cost(m, plan);
            Construction c = Portfolio.get().construction();
            Sheet s = new Sheet();
            s.title = "New " + pv.tier().name.toLowerCase();
            s.art = pv.artPath;
            s.valueLine = "about " + Misc.getDGSCredits(pv.value());
            List<String[]> valueLines = new ArrayList<>();
            valueLines.add(new String[] {"What the finished home is worth before its house traits. They roll when it"
                    + " is done and move the value up or down.", null});
            s.valueLines = valueLines;
            s.rentLine = Misc.getDGSCredits(pv.rentAt(RentSetting.NORMAL)) + " a month, if you keep it and rent it out";
            s.condition = 1f;
            s.occupancy = "Not built yet";
            s.stats = st;
            Desirability.Result desire = Desirability.explain(pv);
            s.desirability = desire.score;
            s.desirabilityLines = desire.lines;
            s.tierId = pv.tier().id;
            s.areaPicture = areaPicture(m, plan.neighbor);
            s.upgrades.addAll(upgradeItems(pv));
            s.upgradeIds.addAll(pv.renovationIds());
            s.furniture.addAll(furnitureItems(pv));
            s.size = pv.tier().name;
            s.furnitureSlots = pv.tier().slots;
            BuildTable.Option price = BuildTable.price(plan.salePrice);
            float chance = BuildTable.saleChance(desire.score, price);
            List<String[]> saleLines = new ArrayList<>();
            if (price.keep) {
                // 2.2.0: Not for sale, the home is yours when done.
                s.extra.add(new String[] {"Asking price", "Not for sale"});
                saleLines.add(new String[] {"No family buys it. When it is done it is yours to rent out or live in, if"
                        + " your home limit allows. Otherwise it waits until you keep it.", null});
            } else {
                s.extra.add(new String[] {"Asking price", Misc.getDGSCredits(pv.askingPrice()) + " (" + price.name
                        + ")"});
                String shift = (price.desire > 0f ? "+" : "") + Math.round(price.desire);
                if (Math.abs(price.desire) >= 0.5f) {
                    saleLines.add(new String[] {price.name + " price: " + shift + " Desirability for buyers", null,
                            shift, price.desire > 0f ? "+" : "-"});
                }
                saleLines.add(new String[] {chance > 0.0001f ? "While families are looking, a " + Math.max(1,
                        Math.round(chance * 100f)) + "% chance a month that one buys it."
                        : "Nobody buys it at this price.", chance > 0.0001f ? null : "-"});
                saleLines.add(new String[] {Builds.families(m) + " families look for a home here now.", null});
            }
            s.extraTips.put("Asking price", saleLines);
            s.extra.add(new String[] {"Build cost", Misc.getDGSCredits(cost.total)});
            s.extraTips.put("Build cost", cost.lines);
            String company = c.companyOf(plan.crew);
            float speed = Builds.speed(m, company, plan.neighbor);
            float days = Builds.work(plan) / Math.max(0.05f, speed);
            List<Order> q = c.queue(plan.crew);
            float wait = q.isEmpty() ? 0f : Builds.daysLeft(q.get(q.size() - 1));
            s.extra.add(new String[] {"Work", Math.round(days) + " days" + (wait > 0.5f ? ", after " + Math.round(wait)
                    + " days of crew " + (plan.crew + 1) + "'s queue" : "")});
            List<String[]> workLines = new ArrayList<>(Builds.workLines(plan));
            workLines.addAll(Builds.speedLines(m, company, plan.neighbor));
            s.extraTips.put("Work", workLines);
            float maxImg = height - y - sheetTextHeight(s, w) - 48f;
            float end = sheet(s, x, y, w, maxImg);
            float by = Math.min(end + 8f, height - 34f);
            String no = Builds.cannotOrder(m, plan);
            button("order", "Order for " + Misc.getDGSCredits(cost.total), x, by, 300f, 28f, no == null);
            if (no != null) text(no, Misc.getNegativeHighlightColor(), x + 310f, by + 4f, Math.max(100f, w - 310f));
            else tip(x, by, 300f, 28f, "Order", "Pays now. Crew " + (plan.crew + 1) + " builds it after the homes"
                    + " already in its queue. Its house traits roll when it is done, and it goes up for sale"
                    + (price.keep ? " (at Not for sale: it is yours)." : "."));
        }

        // ---- 2.3.0 Areas ----

        /**
         * The Areas tab (the author: "I would make the area upgrades, hell yea. Schools, parks, etc"): your colonies on
         * the left; for the chosen one each building with its room for homes and the area upgrades that fit it.
         */
        private void buildAreas(List<MarketAPI> colonies) {
            if (colonies.isEmpty()) {
                text("You have no colony of size 3 or more to build on. Area upgrades are built on your own colonies.",
                        Misc.getGrayColor(), 10f, TOP + 10f, width - 20f);
                return;
            }
            MarketAPI m = null;
            for (MarketAPI c : colonies) if (c.getId().equals(selectedColony)) m = c;
            if (m == null) m = colonies.get(0);
            selectedColony = m.getId();
            final MarketAPI colony = m;
            colonyList(colonies, m);
            float x0 = 8f + LIST_W + 16f;
            float w = Math.min(width - x0 - 30f, 960f);
            text(m.getName() + ": parks, schools and more, built next to a building by a crew. Every home there gets"
                    + " them: yours, those for sale and those you build later.", Misc.getGrayColor(), x0, TOP, w);
            // Crew and the order button.
            Construction c = Portfolio.get().construction();
            if (plan.crew >= c.crews) plan.crew = 0;
            for (int i = 0; i < c.crews; i++) {
                Btn b = button("acrew:" + i, "Crew " + (i + 1), x0 + i * 94f, TOP + 24f, 90f, BH, true);
                b.selected = plan.crew == i;
                BuilderDefs.Def d = BuilderDefs.get(c.companyOf(i));
                tip(x0 + i * 94f, TOP + 24f, 90f, BH, "Crew " + (i + 1) + ": " + d.name, d.perk, freeLine(i));
            }
            float ox = x0 + c.crews * 94f + 10f;
            if (areaPick != null && landlordsector.data.Areas.get(areaPick) != null) {
                landlordsector.data.Areas.Def d = landlordsector.data.Areas.get(areaPick);
                Builds.Cost cost = Builds.areaCost(m, areaPick, plan.crew);
                String no = Builds.cannotOrderArea(m, areaPlace, areaPick, plan.crew);
                String label = "Order " + d.name.toLowerCase() + " " + Builds.placeName(m, areaPlace) + ": "
                        + Misc.getDGSCredits(cost.total);
                button("areaorder", label, ox, TOP + 24f, 460f, BH, no == null);
                List<String[]> lines = new ArrayList<>(cost.lines);
                float days = Builds.areaWork(areaPick) / Math.max(0.05f, Builds.speed(m, c.companyOf(plan.crew),
                        areaPlace));
                lines.add(new String[] {"About " + Math.round(days) + " days of work for crew " + (plan.crew + 1)
                        + ", after the homes already in its queue.", null});
                if (no != null) lines.add(new String[] {no, "-"});
                tipColored(ox, TOP + 24f, 460f, BH, "Order " + d.name.toLowerCase(), lines);
                if (no != null) text(no, Misc.getNegativeHighlightColor(), ox + 470f, TOP + 28f,
                        Math.max(120f, width - ox - 480f));
            } else {
                text("Pick an area upgrade below.", Misc.getGrayColor(), ox, TOP + 28f, 300f);
            }
            // 2.4.0 (the author: "clickable industry images to select it"): one picture card per building; only the
            // chosen building's upgrades show under the cards.
            List<String> places = Builds.neighbors(colony);
            if (areaPlace == null || !places.contains(Surroundings.current(colony, areaPlace))) {
                areaPlace = places.get(0);
                areaPick = null;
            }
            final String place = Surroundings.current(colony, areaPlace);
            int perRow = Math.max(1, (int) ((w + CARD_GAP) / (CARD_W + CARD_GAP)));
            List<Block> out = new ArrayList<>();
            for (int start = 0; start < places.size(); start += perRow) {
                final List<String> row = places.subList(start, Math.min(places.size(), start + perRow));
                out.add(new Block(CARD_H, CARD_GAP, y -> {
                    for (int i = 0; i < row.size(); i++) {
                        areaCard(colony, row.get(i), scrollX0 + i * (CARD_W + CARD_GAP), y, row.get(i).equals(place));
                    }
                }));
            }
            float cw = cellW(w);
            List<landlordsector.data.Areas.Def> choices = Builds.areaChoices(colony, place);
            out.add(new Block(24f + grid(choices.size()), 10f, y -> {
                float px = scrollX0;
                title(Surroundings.area(colony, place), px, y, w);
                for (int i = 0; i < choices.size(); i++) {
                    landlordsector.data.Areas.Def d = choices.get(i);
                    boolean built = Builds.areasAt(colony, place).contains(d.id);
                    boolean ordered = !built && Builds.areaQueued(colony, place, d.id);
                    float bx = cellX(px, w, i), by = cellY(y + 24f, i);
                    String caption = d.name + (built ? ": built" : (ordered ? ": ordered" : ""));
                    Btn b = button("apick:" + d.id + ":" + place, caption, bx, by, cw, BH, !built && !ordered);
                    b.selected = built || d.id.equals(areaPick);
                    tipColored(bx, by, cw, BH, d.name + " " + Builds.placeName(colony, place), areaLines(colony, d));
                }
            }));
            layOut(out, x0, w, TOP + 62f, height - 10f);
        }

        private static final float CARD_W = 150f, CARD_H = 128f, CARD_GAP = 8f;

        /** One building's card on the Areas tab: its picture, name, homes and the upgrades built there. */
        private void areaCard(MarketAPI m, String nb, float x, float y, boolean chosen) {
            area("acard:" + nb, x, y, CARD_W, CARD_H, chosen);
            String pic = areaPicture(m, nb);
            if (pic != null) {
                icon(pic, x + 4f, y + 4f, CARD_W - 8f, (CARD_W - 8f) / 2f, 2f);
            } else {
                float s = (CARD_W - 8f) / 2f;
                icon(landlordsector.Art.ICONS + "area_residential.png", x + (CARD_W - s) / 2f, y + 4f, s, s, 1f);
            }
            float ty = y + 8f + (CARD_W - 8f) / 2f;
            text(Surroundings.area(m, nb), chosen ? Misc.getHighlightColor() : Misc.getTextColor(), x + 6f, ty,
                    CARD_W - 12f);
            int used = Builds.slotsUsed(m, nb), slots = Builds.slots(m, nb);
            text(used + " of " + slots + " homes", used >= slots ? Misc.getNegativeHighlightColor() : Misc.getGrayColor(),
                    x + 6f, ty + 18f, CARD_W - 12f);
            int built = Builds.areasAt(m, nb).size();
            if (built > 0) {
                text(built + (built == 1 ? " upgrade" : " upgrades"), Misc.getPositiveHighlightColor(), x + 6f,
                        ty + 36f, CARD_W - 12f);
            }
            tipColored(x, y, CARD_W, CARD_H, Surroundings.nextTo(m, nb), neighborLines(m, nb));
        }

        /** What an area upgrade does, for its button's tooltip. */
        private List<String[]> areaLines(MarketAPI m, landlordsector.data.Areas.Def d) {
            List<String[]> out = new ArrayList<>();
            List<String[]> effects = Tips.houseTrait(d.effects);
            if (!(effects.size() == 1 && "No effect on its own.".equals(effects.get(0)[0]))) out.addAll(effects);
            if (Math.abs(d.price - 1f) > 0.005f) {
                String x = "x" + two(d.price);
                out.add(new String[] {"Location of homes here: " + x, null, x, d.price > 1f ? "+" : "-"});
            }
            if (d.slots > 0.005f) {
                out.add(new String[] {"Room for " + Math.round(d.slots * 100f) + "% more homes here", "+"});
            }
            if (d.effects.desire >= 0.5f) {
                out.add(new String[] {"+" + Math.round(d.effects.desire) + " quality for Desirability", "+"});
            }
            out.add(new String[] {"Costs about " + Misc.getDGSCredits(Builds.areaCost(m, d.id, plan.crew).total) + " and "
                    + Math.round(Builds.areaWork(d.id)) + " days of work.", null});
            return out;
        }

        // ---- Crews ----

        private void buildCrews() {
            Construction c = Portfolio.get().construction();
            float x = 10f, w = Math.min(width - 30f, 1100f);
            List<Block> out = new ArrayList<>();
            for (int i = 0; i < c.crews; i++) {
                final int crew = i;
                List<Order> q = c.queue(i);
                out.add(new Block(BH + 4f, 4f, y -> crewHeader(crew, x, y, w)));
                if (q.isEmpty()) {
                    out.add(new Block(20f, 14f, y -> text("Idle. Order a home on the Build tab.", Misc.getGrayColor(),
                            x + 20f, y, w - 20f)));
                }
                for (int k = 0; k < q.size(); k++) {
                    Order o = q.get(k);
                    boolean lastOne = k == q.size() - 1;
                    out.add(new Block(BH, lastOne ? 14f : 4f, y -> orderRow(o, x + 20f, y, w - 20f)));
                }
            }
            float price = BuildTable.crewPrice(c.crews);
            out.add(new Block(28f, 18f, y -> {
                if (price < 0f) {
                    text("You have the most crews there are: " + c.crews + ".", Misc.getGrayColor(), x, y + 4f, w);
                    return;
                }
                button("hirecrew", "Hire crew " + (c.crews + 1) + " for " + Misc.getDGSCredits(price), x, y, 320f, 28f,
                        Actions.credits() >= price);
                tip(x, y, 320f, 28f, "Another crew", "Each crew builds one home at a time, so more crews build more"
                        + " homes at once. Each crew can have its own building company.");
            }));
            out.add(new Block(26f, 4f, y -> title("Building companies", x, y, w)));
            List<BuilderDefs.Def> all = new ArrayList<>();
            all.add(BuilderDefs.local());
            // 2.5.0: companies from mods you don't have (no world for them) are left out.
            for (BuilderDefs.Def d : BuilderDefs.all()) {
                if (Builders.isHired(d.id) || Builders.homeMarket(d) != null) all.add(d);
            }
            for (BuilderDefs.Def d : all) out.add(new Block(60f, 4f, y -> companyRow(d, x, y, w)));
            layOut(out, x, w, TOP, height - 10f);
        }


        private void crewHeader(int crew, float x, float y, float w) {
            Construction c = Portfolio.get().construction();
            BuilderDefs.Def d = BuilderDefs.get(c.companyOf(crew));
            title("Crew " + (crew + 1), x, y, 110f);
            boolean busy = !c.queue(crew).isEmpty();
            button("co:" + crew + ":-1", "<", x + 110f, y, 30f, BH, !busy && Builders.pool().size() > 1);
            label(d.name, Misc.getHighlightColor(), x + 144f, y, 260f, BH, Alignment.MID, Fonts.DEFAULT_SMALL);
            button("co:" + crew + ":1", ">", x + 408f, y, 30f, BH, !busy && Builders.pool().size() > 1);
            tip(x + 110f, y, 328f, BH, d.name, d.perk + " " + Builds.loyaltyLine(d.id), busy
                    ? "Change the company once this crew's queue is empty."
                    : "Hire more companies on their worlds: see the list below.");
            text(freeLine(crew), Misc.getGrayColor(), x + 450f, y + 4f, w - 450f);
        }

        private void orderRow(Order o, float x, float y, float w) {
            MarketAPI m = Global.getSector().getEconomy().getMarket(o.marketId);
            // 2.3.0: an area upgrade says where it goes.
            String where = o.label() + (o.isArea() && m != null ? " " + Builds.placeName(m, o.neighbor) : "") + " on "
                    + (m != null ? m.getName() : o.marketName);
            int left = Math.round(Builds.daysLeft(o));
            String state = o.started() ? Math.round(o.done) + " of " + Math.round(o.work) + " days of work, done in about "
                    + left + (left == 1 ? " day" : " days") : "waiting, done in about " + left + (left == 1 ? " day" : " days");
            text(where + ": " + state + ".", Misc.getTextColor(), x, y + 4f, w - 250f);
            float back = o.started() ? o.cost * 0.5f : o.cost;
            button("cancel:" + o.id, "Cancel: " + Misc.getDGSCredits(back) + " back", x + w - 240f, y, 240f, BH, true);
            tip(x + w - 240f, y, 240f, BH, "Cancel", o.started() ? "The work has started: you get half the price back."
                    : "Nothing is built yet: you get the full price back.", o.furniture().isEmpty() ? null
                            : "Its furniture goes back into your storage.");
        }

        private void companyRow(BuilderDefs.Def d, float x, float y, float w) {
            box(x, y, w, 60f);
            boolean hired = Builders.isHired(d.id);
            text(d.name, hired ? Misc.getHighlightColor() : Misc.getTextColor(), x + 10f, y + 4f, w - 340f);
            text(d.perk, Misc.getGrayColor(), x + 10f, y + 22f, w - 340f);
            // 2.3.0: how far they have come with you.
            if (hired) text(Builds.loyaltyLine(d.id), Misc.getPositiveHighlightColor(), x + 10f, y + 40f, w - 340f);
            label(Builders.where(d), hired ? Misc.getPositiveHighlightColor() : Misc.getGrayColor(), x + w - 330f,
                    y + 4f, 320f, 34f, Alignment.RMID, Fonts.DEFAULT_SMALL);
            if (hired && !BuilderDefs.levels().isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (BuilderDefs.Level l : BuilderDefs.levels()) {
                    if (sb.length() > 0) sb.append(" ");
                    sb.append(l.name).append(" after ").append(l.homes).append(" homes: ").append(Builds.levelPerk(l))
                            .append(".");
                }
                tip(x, y + 38f, w - 340f, 20f, "Working together", "Every company, the local builders too, gets better"
                        + " the more homes it builds for you. " + sb);
            }
        }

        // ---- For sale ----

        private void buildSale() {
            float x = 10f, w = Math.min(width - 30f, 1200f);
            List<Property> homes = new ArrayList<>();
            for (Property p : Portfolio.get().properties()) if (p.forSale) homes.add(p);
            homes.sort((a, b) -> a.displayName().compareToIgnoreCase(b.displayName()));
            List<Block> out = new ArrayList<>();
            if (homes.isEmpty()) {
                text("Nothing is for sale. Homes you build go up for sale when they are done, and you can put an empty"
                        + " home on your colony up for sale from the Real estate page.", Misc.getGrayColor(), x, TOP, w);
                return;
            }
            for (Property p : homes) out.add(new Block(56f, 4f, y -> saleRow(p, x, y, w)));
            layOut(out, x, w, TOP, height - 10f);
        }

        private void saleRow(Property p, float x, float y, float w) {
            box(x, y, w, 56f);
            text(p.displayName(), Misc.getHighlightColor(), x + 10f, y + 6f, w - 560f);
            // 2.1.1: Desirability worked out once for the bar and the chance.
            Desirability.Result d = Desirability.explain(p);
            BuildTable.Option price = BuildTable.price(p.salePrice);
            float chance = BuildTable.saleChance(d.score, price);
            if (price.keep) {
                text("Not for sale: it waits until you keep it.", Misc.getGrayColor(), x + 10f, y + 30f, w - 560f);
            } else {
                text("Asks " + Misc.getDGSCredits(p.askingPrice()) + ". " + (chance > 0.0001f ? Math.max(1,
                        Math.round(chance * 100f)) + "% chance a month while families are looking."
                        : "Nobody buys it at this price."), chance > 0.0001f ? Misc.getGrayColor()
                                : Misc.getNegativeHighlightColor(), x + 10f, y + 30f, w - 560f);
            }
            float dx = x + w - 540f;
            text("Desirability", Misc.getGrayColor(), dx, y + 6f, 110f);
            bar(dx, y + 32f, 100f, 10f, d.score / 100f, desireColor(d.score));
            text(String.valueOf(Math.round(d.score)), Misc.getTextColor(), dx + 106f, y + 26f, 40f);
            tipColored(dx, y + 6f, 150f, 44f, "Desirability " + Math.round(d.score), d.lines);
            List<BuildTable.Option> all = BuildTable.prices();
            float px = dx + 160f;
            button("spdown:" + p.id, "<", px, y + 14f, 30f, BH, all.indexOf(price) > 0);
            label(price.name, Misc.getHighlightColor(), px + 34f, y + 14f, 80f, BH, Alignment.MID, Fonts.DEFAULT_SMALL);
            button("spup:" + p.id, ">", px + 118f, y + 14f, 30f, BH, all.indexOf(price) < all.size() - 1);
            tip(px, y + 14f, 148f, BH, "Price", price.keep ? "Not for sale: no family buys it." : Math.round(price.mult
                    * 100f) + "% of the value. A lower price makes families buy sooner.");
            float bx = px + 160f;
            button("details:" + p.id, "Details", bx, y + 14f, 100f, BH, true);
            tip(bx, y + 14f, 100f, BH, "Details", "Opens the home on the Real estate page: its upgrades, furniture and"
                    + " repairs.");
            String noKeep = Builds.cannotKeep(p);
            button("keep:" + p.id, "Keep it", bx + 108f, y + 14f, 100f, BH, noKeep == null);
            tip(bx + 108f, y + 14f, 100f, BH, "Keep it", "Takes it off the market so you can rent it out. Kept homes"
                    + " count against your home limit.", noKeep);
        }

        // ---- Actions ----

        @Override
        protected void onAction(Object action) {
            String[] parts = String.valueOf(action).split(":");
            MarketAPI m = selectedColony != null ? Global.getSector().getEconomy().getMarket(selectedColony) : null;
            switch (parts[0]) {
                case "mode":
                    mode = Mode.valueOf(parts[1]);
                    message = "";
                    break;
                case "colony":
                    selectedColony = parts[1];
                    skips.put(Mode.BUILD, 0);
                    skips.put(Mode.AREAS, 0);
                    areaPick = null;
                    areaPlace = null;
                    message = "";
                    break;
                case "acrew":
                    plan.crew = Integer.parseInt(parts[1]);
                    break;
                case "apick":
                    areaPick = parts[1];
                    areaPlace = parts.length > 2 ? parts[2] : Environment.NOTHING;
                    break;
                case "acard":
                    if (parts.length > 1 && !parts[1].equals(areaPlace)) {
                        areaPlace = parts[1];
                        areaPick = null;
                    }
                    break;
                case "areaorder":
                    if (m != null && areaPick != null) {
                        String no = Builds.cannotOrderArea(m, areaPlace, areaPick, plan.crew);
                        result(no != null ? no : Builds.orderArea(m, areaPlace, areaPick, plan.crew), no != null);
                        if (no == null) areaPick = null;
                    }
                    break;
                case "cprev":
                    colonyPage--;
                    break;
                case "cnext":
                    colonyPage++;
                    break;
                case "tier":
                    plan.tierId = parts[1];
                    // 2.2.0 (the author): every click on a size rolls its picture again.
                    plan.reroll();
                    Tier t = TierTable.get(plan.tierId);
                    // Furniture beyond the new size's slots goes back to the list.
                    while (t != null && plan.furniture.size() > t.slots) plan.furniture.remove(plan.furniture.size() - 1);
                    if (m != null && t != null) {
                        List<String> fit = new ArrayList<>();
                        for (Upgrades.Def d : Builds.upgradeChoices(m, t)) fit.add(d.id);
                        plan.upgrades.retainAll(fit);
                    }
                    break;
                case "nb":
                    plan.neighbor = parts[1];
                    break;
                case "finish":
                    plan.finish = parts[1];
                    break;
                case "crew":
                    plan.crew = Integer.parseInt(parts[1]);
                    break;
                case "pricedown":
                    plan.salePrice = BuildTable.priceStep(plan.salePrice, -1).id;
                    break;
                case "priceup":
                    plan.salePrice = BuildTable.priceStep(plan.salePrice, 1).id;
                    break;
                case "up":
                    if (!plan.upgrades.remove(parts[1])) plan.upgrades.add(parts[1]);
                    break;
                case "fur":
                    if (!plan.furniture.remove(parts[1])) plan.furniture.add(parts[1]);
                    break;
                case "order":
                    if (m != null) {
                        String no = Builds.cannotOrder(m, plan);
                        String r = Builds.order(m, plan);
                        result(r, no != null);
                        if (no == null) plan.furniture.clear();
                    }
                    break;
                case "cancel": {
                    Order o = null;
                    for (Order k : Portfolio.get().construction().orders()) if (k.id.equals(parts[1])) o = k;
                    result(Builds.cancel(o), o == null);
                    break;
                }
                case "co": {
                    int crew = Integer.parseInt(parts[1]);
                    int dir = Integer.parseInt(parts[2]);
                    switchCompany(crew, dir);
                    break;
                }
                case "hirecrew": {
                    int before = Portfolio.get().construction().crews;
                    String r = Builds.hireCrew();
                    result(r, Portfolio.get().construction().crews == before);
                    break;
                }
                case "spdown":
                case "spup": {
                    Property p = home(parts[1]);
                    if (p != null) Builds.stepPrice(p, "spup".equals(parts[0]) ? 1 : -1);
                    break;
                }
                case "keep": {
                    Property p = home(parts[1]);
                    if (p != null) {
                        String no = Builds.cannotKeep(p);
                        result(no != null ? no : Builds.keep(p), no != null);
                    }
                    break;
                }
                case "details":
                    if (!RealEstatePage.open(parts[1])) {
                        result("If the Real estate page didn't open, its tab is at the top of the Manage screen.", false);
                    }
                    break;
                default:
                    break;
            }
            rebuild();
        }

        /** The next company in your pool that can take this crew. */
        private void switchCompany(int crew, int dir) {
            List<BuilderDefs.Def> pool = Builders.pool();
            Construction c = Portfolio.get().construction();
            int at = 0;
            for (int i = 0; i < pool.size(); i++) if (pool.get(i).id.equals(c.companyOf(crew))) at = i;
            for (int step = 1; step <= pool.size(); step++) {
                BuilderDefs.Def d = pool.get(Math.floorMod(at + dir * step, pool.size()));
                if (Builds.cannotAssign(crew, d.id) == null) {
                    result(Builds.assign(crew, d.id), false);
                    return;
                }
            }
            result(Builds.cannotAssign(crew, pool.get(Math.floorMod(at + dir, pool.size())).id), true);
        }

        private Property home(String id) {
            for (Property p : Portfolio.get().properties()) if (p.id.equals(id)) return p;
            return null;
        }

        private void result(String text, boolean failed) {
            message = text == null ? "" : text;
            messageColor = failed ? Misc.getNegativeHighlightColor() : Misc.getPositiveHighlightColor();
        }

        private String two(float v) {
            return String.format(java.util.Locale.ROOT, "%.2f", v);
        }
    }
}
