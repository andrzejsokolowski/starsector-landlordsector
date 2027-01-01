package landlordsector.manage;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.Alignment;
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
import landlordsector.manage.LandlordPage.Tab;
import landlordsector.ui.Tips;

/**
 * 2.0.0 (the author: "a dedicated screen under manage that lets you pick a planet to build on thats your colony"): the
 * construction pages of {@link LandlordPage}. Build: your colonies on the left, the home you plan in the middle (builder,
 * size, the building it goes next to, finish, price, upgrades, furniture) and its sheet on the right with what it
 * costs and how much the colony's families want it. Queue (2.14.0): everything being built. Companies (2.7.0, was
 * Crews): the building companies. For sale: every home of yours waiting for a family, with its price.
 */
final class ConstructionPage {

    private String selectedColony;
    /** 2.3.0 Areas tab: the building and the area upgrade picked to order. */
    private String areaPlace, areaPick;
    /** The colony the plan was made for: another colony starts a fresh plan. */
    private String planColony;
    private final Builds.Plan plan = new Builds.Plan();
    private int colonyPage;
    private String message = "";
    private Color messageColor = Misc.getTextColor();

    LandlordPage.View view(LandlordPage host, Tab tab, float width, float height) {
        message = "";
        return new View(host, tab, width, height);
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
        if (!Builders.isHired(Construction.company(plan.company))) plan.company = BuilderDefs.LOCAL;
        planColony = m.getId();
    }

    final class View extends LandlordPage.View {

        private static final float LIST_W = 240f;
        private static final float ROW_H = 50f;
        private static final float PLAN_W = 470f;
        /**
         * 2.8.0: the plan column's width on this screen: PLAN_W, or less (down to 360) so the sheet beside it keeps
         * room for its right column (at 1366x768 its bars were cut off).
         */
        private float planW = PLAN_W;
        private static final float BH = 26f;

        private float scrollX0, scrollX1, scrollTop, scrollBottom;

        View(LandlordPage host, Tab tab, float width, float height) {
            super(host, tab, width, height);
        }

        @Override
        protected void build() {
            Construction c = Portfolio.get().construction();
            List<MarketAPI> colonies = Builds.colonies();
            int forSale = 0;
            for (Property p : Portfolio.get().properties()) if (p.forSale) forSale++;
            tabRow(message, messageColor);
            int working = Builders.pool().size();
            int building = c.orders().size();
            text("Companies working for you: " + working + ". " + building + (building == 1 ? " order" : " orders")
                    + " being built. Homes for sale: " + forSale + ". Credits: "
                    + Misc.getDGSCredits(Actions.credits()) + ".", 10f, LINE1, width - 20f);
            text("Last month: " + c.lastSold + (c.lastSold == 1 ? " home" : " homes") + " sold to families for "
                    + Misc.getDGSCredits(c.lastSales) + ", property tax " + Misc.getDGSCredits(Portfolio.get().lastTax)
                    + ".", Misc.getGrayColor(), 10f, LINE2, width - 20f);
            switch (tab) {
                case AREAS:
                    buildAreas(colonies);
                    break;
                case QUEUE:
                    buildQueue();
                    break;
                case COMPANIES:
                    buildCompanies();
                    break;
                case SALE:
                    buildSale();
                    break;
                default:
                    buildPlan(colonies);
            }
        }

        // ---- Scrolling columns (2.8.0: the game's scroller, smooth, with its own scroll bar) ----

        private void layOut(List<Block> blocks, float x, float w, float top, float bottom) {
            scrollX0 = x;
            scrollX1 = x + w;
            scrollTop = top;
            scrollBottom = bottom;
            scrollColumn("construction:" + tab.name(), blocks, x, w, top, bottom);
        }

        /**
         * Buttons to a row: three, or (2.8.0) two in a plan column narrower than 450 (at 1280x960 the longer upgrade
         * names ran out of their buttons). Set before a column is laid out.
         */
        private int cols = 3;

        /** Buttons in rows of {@link #cols}: returns the height they take. */
        private float grid(int count) {
            int rows = (count + cols - 1) / cols;
            return rows * (BH + 4f);
        }

        private float cellX(float x, float w, int i) {
            return x + (i % cols) * ((w - 4f * (cols - 1)) / cols + 4f);
        }

        private float cellY(float y, int i) {
            return y + (i / cols) * (BH + 4f);
        }

        private float cellW(float w) {
            return (w - 4f * (cols - 1)) / cols;
        }

        // ---- Build ----

        private void buildPlan(List<MarketAPI> colonies) {
            if (colonies.isEmpty()) {
                notice("No colony to build on", "Homes are built on your own colonies of size 3 or more.");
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
            planW = Math.max(360f, Math.min(PLAN_W, width - planX - 24f - 8f - (RIGHT_COL + RIGHT_W)));
            cols = planW >= 450f ? 3 : 2;
            float sheetX = planX + planW + 24f;
            layOut(planBlocks(m), planX, planW, TOP + 54f, height - 10f);
            planSheet(m, sheetX, TOP + 54f, width - sheetX - 8f);
        }

        private void colonyList(List<MarketAPI> colonies, MarketAPI chosen) {
            float bottom = queuePanel();
            // The page arrows take room only when there is more than one page.
            int perPage = Math.max(1, (int) ((bottom - TOP) / (ROW_H + 4f)));
            if (colonies.size() > perPage) perPage = Math.max(1, (int) ((bottom - TOP - 36f) / (ROW_H + 4f)));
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
                float fy = bottom - 32f;
                button("cprev", "<", 8f, fy, 40f, 28f, colonyPage > 0);
                label("Page " + (colonyPage + 1) + " of " + pages, Misc.getTextColor(), 52f, fy, LIST_W - 88f, 28f,
                        Alignment.MID, Fonts.DEFAULT_SMALL);
                button("cnext", ">", 8f + LIST_W - 40f, fy, 40f, 28f, colonyPage < pages - 1);
            }
        }

        // ---- 2.14.0 The queue ----

        /** Orders shown under the colonies on the Build and Areas pages. */
        private static final int PANEL_ORDERS = 5;
        private static final float PANEL_ROW = 46f;

        /**
         * 2.14.0 (the author: "I want the construction queue to be visible better, right now it's only visible under
         * Companies"): what is being built, soonest first, under the colony list. A click opens the Queue page. Returns
         * where the panel starts.
         */
        private float queuePanel() {
            List<Order> orders = soonest(Portfolio.get().construction().orders());
            int shown = Math.min(PANEL_ORDERS, orders.size());
            boolean more = orders.size() > shown;
            float h = 30f + (shown == 0 ? 22f : shown * (PANEL_ROW + 4f)) + (more ? 32f : 0f);
            float y = height - 8f - h;
            heading("Being built", 8f, y, LIST_W);
            float yy = y + 28f;
            if (shown == 0) text("Nothing.", Misc.getGrayColor(), 18f, yy, LIST_W - 20f);
            for (int i = 0; i < shown; i++) {
                Order o = orders.get(i);
                area("queue:" + i, 8f, yy, LIST_W, PANEL_ROW, false);
                text(o.label(), Misc.getTextColor(), 18f, yy + 3f, LIST_W - 100f);
                label(days(o), Misc.getHighlightColor(), 8f + LIST_W - 90f, yy + 3f, 80f, 18f, Alignment.RMID,
                        Fonts.DEFAULT_SMALL);
                text(place(o), Misc.getGrayColor(), 18f, yy + 20f, LIST_W - 20f);
                bar(18f, yy + 39f, LIST_W - 20f, 4f, share(o), Misc.getBasePlayerColor());
                tip(8f, yy, LIST_W, PANEL_ROW, o.label() + " on " + place(o), builderName(o) + ". " + progress(o) + ".");
                yy += PANEL_ROW + 4f;
            }
            if (more) button("queue:all", "All " + orders.size() + " orders", 8f, yy, LIST_W, 26f, true);
            return y - 8f;
        }

        /** The Queue page: every order under the company that builds it, with its progress and Cancel. */
        private void buildQueue() {
            Construction c = Portfolio.get().construction();
            if (c.orders().isEmpty()) {
                notice("Nothing is being built", "Order homes on the Build page and parks, schools and more on the"
                        + " Areas page.");
                return;
            }
            float x = 10f, w = Math.min(width - 30f, 1200f);
            List<Block> out = new ArrayList<>();
            for (List<Order> q : c.queues()) {
                Order first = q.get(0);
                BuilderDefs.Def d = BuilderDefs.get(Construction.company(first.companyId));
                BuilderDefs.Def who = d != null ? d : BuilderDefs.local();
                // The local builders have a queue on each colony.
                String name = who.name + (BuilderDefs.LOCAL.equals(who.id) ? " on " + place(first) : "");
                out.add(new Block(BH + 4f, 4f, y -> {
                    label(name, Builders.color(who), x, y, 560f, BH, Alignment.LMID, Fonts.INSIGNIA_LARGE);
                    text(freeLine(q), Misc.getGrayColor(), x + 570f, y + 4f, w - 570f);
                    tip(x, y, 560f, BH, who.name, who.perk + " " + Builds.loyaltyLine(who.id));
                }));
                for (int i = 0; i < q.size(); i++) {
                    Order o = q.get(i);
                    out.add(new Block(ORDER_H, i == q.size() - 1 ? 16f : 4f, y -> orderRow(o, x, y, w)));
                }
            }
            layOut(out, x, w, TOP, height - 10f);
        }

        private static final float ORDER_H = 50f;

        private void orderRow(Order o, float x, float y, float w) {
            box(x, y, w, ORDER_H);
            MarketAPI m = Global.getSector().getEconomy().getMarket(o.marketId);
            float bx = x + w - 8f - 200f, px = bx - 20f - 320f;
            // 2.3.0: an area upgrade says where it goes.
            text(o.label() + (o.isArea() && m != null ? " " + Builds.placeName(m, o.neighbor) : ""),
                    Misc.getTextColor(), x + 10f, y + 6f, px - x - 20f);
            text(place(o), m != null && m.getFaction() != null ? m.getFaction().getBaseUIColor() : Misc.getGrayColor(),
                    x + 10f, y + 26f, px - x - 20f);
            text(progress(o), Misc.getTextColor(), px, y + 6f, 220f);
            label(days(o), Misc.getHighlightColor(), px + 220f, y + 6f, 100f, 18f, Alignment.RMID, Fonts.DEFAULT_SMALL);
            bar(px, y + 31f, 320f, 10f, share(o), Misc.getBasePlayerColor());
            float back = o.started() ? o.cost * 0.5f : o.cost;
            button("cancel:" + o.id, "Cancel: " + Misc.getDGSCredits(back) + " back", bx, y + 12f, 200f, BH, true);
            tip(bx, y + 12f, 200f, BH, "Cancel", o.started() ? "The work has started: you get half the price back."
                    : "Nothing is built yet: you get the full price back.", o.furniture().isEmpty() ? null
                            : "Its furniture goes back into your storage.");
        }

        /** The orders, the one done first on top. */
        private List<Order> soonest(List<Order> orders) {
            java.util.Map<Order, Float> left = new java.util.IdentityHashMap<>();
            for (Order o : orders) left.put(o, Builds.daysLeft(o));
            List<Order> out = new ArrayList<>(orders);
            out.sort((a, b) -> Float.compare(left.get(a), left.get(b)));
            return out;
        }

        private String builderName(Order o) {
            BuilderDefs.Def d = BuilderDefs.get(Construction.company(o.companyId));
            return d != null ? d.name : "Local builders";
        }

        private String place(Order o) {
            MarketAPI m = Global.getSector().getEconomy().getMarket(o.marketId);
            return m != null ? m.getName() : o.marketName;
        }

        /** "12 days" until it is done, the orders before it included. */
        private String days(Order o) {
            int left = Math.max(1, Math.round(Builds.daysLeft(o)));
            return left + (left == 1 ? " day" : " days");
        }

        private String progress(Order o) {
            return o.started() ? Math.round(o.done) + " of " + Math.round(o.work) + " days of work" : "Waiting";
        }

        private float share(Order o) {
            return o.work > 0f ? o.done / o.work : 0f;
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
            float w = planW;
            float cw = cellW(w);
            // 2.7.0 (the author: "you should be able to hire every single building company at once and choose from them
            // freely when building a home ... I made a house with local builders when I had the Saphiran course
            // ready"): every company that works for you, first in the plan, two to a row so the names fit.
            Construction cons = Portfolio.get().construction();
            List<BuilderDefs.Def> pool = Builders.pool();
            // 2.8.0: one to a row when two would cut the longest names.
            int perRow = (w - 4f) / 2f >= 200f ? 2 : 1;
            int rows = (pool.size() + perRow - 1) / perRow;
            out.add(new Block(20f + rows * (BH + 4f), 8f, y -> {
                float px = scrollX0;
                text("Builder", fieldName(), px, y, w);
                float hw = perRow == 2 ? (w - 4f) / 2f : w;
                for (int i = 0; i < pool.size(); i++) {
                    BuilderDefs.Def d = pool.get(i);
                    float bx = px + (i % perRow) * (hw + 4f), by = y + 20f + (i / perRow) * (BH + 4f);
                    int q = cons.queue(d.id, m.getId()).size();
                    Btn b = button("company:" + d.id, d.name + (q > 0 ? " (" + q + ")" : ""), bx, by, hw, BH, true);
                    b.select(d.id.equals(Construction.company(plan.company)));
                    tip(bx, by, hw, BH, d.name, d.perk + " " + Builds.loyaltyLine(d.id),
                            freeLine(cons.queue(d.id, m.getId())));
                }
            }));
            Tier tier = TierTable.get(plan.tierId);
            if (tier == null) tier = TierTable.all().get(0);
            final Tier t = tier;
            // Size.
            List<Tier> tiers = TierTable.all();
            out.add(new Block(20f + grid(tiers.size()), 8f, y -> {
                float px = scrollX0;
                text("Size", fieldName(), px, y, w);
                for (int i = 0; i < tiers.size(); i++) {
                    Tier ti = tiers.get(i);
                    boolean ok = m.getSize() >= ti.minSize;
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    Btn b = button("tier:" + ti.id, ti.name, bx, by, cw, BH, ok);
                    b.select(ti.id.equals(plan.tierId));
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
                text("Next to", fieldName(), px, y, w);
                for (int i = 0; i < nbs.size(); i++) {
                    String id = nbs.get(i);
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    boolean on = id.equals(Surroundings.current(m, plan.neighbor));
                    // 2.2.0: a building whose room is full can't take another home.
                    boolean room = Builds.slotsFree(m, id) > 0;
                    Btn b = button("nb:" + id, Surroundings.area(m, id), bx, by, cw, BH, on || room);
                    b.select(on);
                    tipColored(bx, by, cw, BH, Surroundings.nextTo(m, id), neighborLines(m, id));
                }
            }));
            // Finish.
            List<BuildTable.Option> finishes = BuildTable.finishes();
            out.add(new Block(20f + grid(finishes.size()), 8f, y -> {
                float px = scrollX0;
                text("Finish", fieldName(), px, y, w);
                for (int i = 0; i < finishes.size(); i++) {
                    BuildTable.Option o = finishes.get(i);
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    Btn b = button("finish:" + o.id, o.name, bx, by, cw, BH, true);
                    b.select(o.id.equals(BuildTable.finish(plan.finish).id));
                    tip(bx, by, cw, BH, o.name + " finish", finishLine(o));
                }
            }));
            // Price.
            out.add(new Block(BH + 20f, 8f, y -> {
                float px = scrollX0;
                text("Price", fieldName(), px, y, w);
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
                        + " live in, if your home limit allows. You can change the price any time on the For sale page.");
            }));
            // Upgrades.
            List<Upgrades.Def> ups = Builds.upgradeChoices(m, t);
            out.add(new Block(20f + Math.max(20f, grid(ups.size())), 8f, y -> {
                float px = scrollX0;
                text("Upgrades: " + Math.round(BuildTable.upgradeShare * 100f) + "% of the price, +"
                        + BuildTable.upgradeDaysText(1) + " each", Misc.getGrayColor(), px, y, w);
                if (ups.isEmpty()) text("None fit this size.", Misc.getGrayColor(), px, y + 20f, w);
                for (int i = 0; i < ups.size(); i++) {
                    Upgrades.Def d = ups.get(i);
                    boolean on = plan.upgrades.contains(d.id);
                    String clash = on ? null : Upgrades.clash(d, plan.upgrades);
                    // 2.1.1: an upgrade that would do nothing here (cooling on a cold world) can't be picked.
                    boolean useless = Builds.useless(m, d);
                    float bx = cellX(px, w, i), by = cellY(y + 20f, i);
                    Btn b = button("up:" + d.id, d.name, bx, by, cw, BH, on || (clash == null && !useless));
                    b.select(on);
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
                if (landlordsector.HomeFurniture.stored(d.id) > 0) stored.add(d);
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
                    Btn b = button("fur:" + d.id, d.name + " (" + landlordsector.HomeFurniture.stored(d.id) + ")", bx,
                            by, cw, BH, ok);
                    b.select(on);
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

        private String freeLine(List<Order> q) {
            if (q.isEmpty()) return "Free now.";
            int days = Math.round(Builds.daysLeft(q.get(q.size() - 1)));
            return q.size() + (q.size() == 1 ? " order" : " orders") + " in the queue, free in about " + days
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
            // 2.8.0: shorter, so it fits beside the right column on a narrow sheet.
            s.rentLine = Misc.getDGSCredits(pv.rentAt(RentSetting.NORMAL)) + " a month if you rent it out";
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
            String company = Construction.company(plan.company);
            BuilderDefs.Def builder = BuilderDefs.get(company);
            String builderName = builder != null ? builder.name : "Local builders";
            float speed = Builds.speed(m, company, plan.neighbor);
            float days = Builds.work(plan) / Math.max(0.05f, speed);
            List<Order> q = c.queue(company, m.getId());
            float wait = q.isEmpty() ? 0f : Builds.daysLeft(q.get(q.size() - 1));
            s.extra.add(new String[] {"Work", Math.round(days) + " days" + (wait > 0.5f ? ", after " + Math.round(wait)
                    + " days of other orders" : "")});
            List<String[]> workLines = new ArrayList<>(Builds.workLines(plan));
            workLines.addAll(Builds.speedLines(m, company, plan.neighbor));
            s.extraTips.put("Work", workLines);
            // 2.8.0: why it can't be ordered goes under the Order button (beside it, it ran off the screen at
            // 1280x720), with room kept for it under the sheet.
            String no = Builds.cannotOrder(m, plan);
            List<String> noLines = no != null ? wrap(no, w) : new ArrayList<>();
            float maxImg = height - y - sheetTextHeight(s, w) - 48f - noLines.size() * 18f;
            float end = sheet(s, x, y, w, maxImg);
            float by = Math.min(end + 8f, height - 34f - noLines.size() * 18f);
            button("order", "Order for " + Misc.getDGSCredits(cost.total), x, by, 300f, 28f, no == null);
            if (no != null) {
                for (int i = 0; i < noLines.size(); i++) {
                    text(noLines.get(i), Misc.getNegativeHighlightColor(), x, by + 32f + i * 18f, w);
                }
            } else tip(x, by, 300f, 28f, "Order", "Pays now. " + builderName + " build it after the orders they already"
                    + " have. Its house traits roll when it is done, and it goes up for sale"
                    + (price.keep ? " (at Not for sale: it is yours)." : "."));
        }

        // ---- 2.3.0 Areas ----

        /**
         * The Areas tab (the author: "I would make the area upgrades, hell yea. Schools, parks, etc"): your colonies on
         * the left; for the chosen one each building with its room for homes and the area upgrades that fit it.
         */
        private void buildAreas(List<MarketAPI> colonies) {
            if (colonies.isEmpty()) {
                notice("No colony to build on", "Area upgrades are built on your own colonies of size 3 or more.");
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
            cols = 3;
            text(m.getName() + ": parks, schools and more, built next to a building. Every home there gets"
                    + " them: yours, those for sale and those you build later.", Misc.getGrayColor(), x0, TOP, w);
            // 2.7.0: the company and the order button.
            Construction c = Portfolio.get().construction();
            List<BuilderDefs.Def> pool = Builders.pool();
            if (!Builders.isHired(Construction.company(plan.company))) plan.company = BuilderDefs.LOCAL;
            BuilderDefs.Def cur = BuilderDefs.get(Construction.company(plan.company));
            if (cur == null) cur = BuilderDefs.local();
            button("aco:-1", "<", x0, TOP + 24f, 30f, BH, pool.size() > 1);
            label(cur.name, Builders.color(cur), x0 + 34f, TOP + 24f, 220f, BH, Alignment.MID, Fonts.DEFAULT_SMALL);
            button("aco:1", ">", x0 + 258f, TOP + 24f, 30f, BH, pool.size() > 1);
            tip(x0, TOP + 24f, 288f, BH, cur.name, cur.perk + " " + Builds.loyaltyLine(cur.id),
                    freeLine(c.queue(cur.id, m.getId())));
            float ox = x0 + 298f;
            if (areaPick != null && landlordsector.data.Areas.get(areaPick) != null) {
                landlordsector.data.Areas.Def d = landlordsector.data.Areas.get(areaPick);
                Builds.Cost cost = Builds.areaCost(m, areaPick, plan.company);
                String no = Builds.cannotOrderArea(m, areaPlace, areaPick, plan.company);
                String label = "Order " + d.name.toLowerCase() + " " + Builds.placeName(m, areaPlace) + ": "
                        + Misc.getDGSCredits(cost.total);
                button("areaorder", label, ox, TOP + 24f, 460f, BH, no == null);
                List<String[]> lines = new ArrayList<>(cost.lines);
                float days = Builds.areaWork(areaPick) / Math.max(0.05f, Builds.speed(m, cur.id, areaPlace));
                lines.add(new String[] {"About " + Math.round(days) + " days of work, after the orders " + cur.name
                        + " already have.", null});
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
                heading(Surroundings.area(colony, place), px, y, w);
                for (int i = 0; i < choices.size(); i++) {
                    landlordsector.data.Areas.Def d = choices.get(i);
                    boolean built = Builds.areasAt(colony, place).contains(d.id);
                    boolean ordered = !built && Builds.areaQueued(colony, place, d.id);
                    float bx = cellX(px, w, i), by = cellY(y + 24f, i);
                    String caption = d.name + (built ? ": built" : (ordered ? ": ordered" : ""));
                    Btn b = button("apick:" + d.id + ":" + place, caption, bx, by, cw, BH, !built && !ordered);
                    b.select(built || d.id.equals(areaPick));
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
            out.add(new String[] {"Costs about " + Misc.getDGSCredits(Builds.areaCost(m, d.id, plan.company).total) + " and "
                    + Math.round(Builds.areaWork(d.id)) + " days of work.", null});
            return out;
        }

        // ---- 2.7.0 Companies ----

        /**
         * The Companies page (was Crews): every company working for you and how busy it is, then every building company
         * with where to hire it. 2.14.0: the orders themselves are on the Queue page.
         */
        private void buildCompanies() {
            Construction c = Portfolio.get().construction();
            float x = 10f, w = Math.min(width - 30f, 1100f);
            List<Block> out = new ArrayList<>();
            out.add(new Block(26f, 2f, y -> heading("Working for you", x, y, w)));
            out.add(new Block(20f, 8f, y -> text("Each company builds one thing at a time, all of them at once. The"
                    + " local builders build one thing at a time on each of your colonies.", Misc.getGrayColor(), x, y,
                    w)));
            for (BuilderDefs.Def d : Builders.pool()) {
                List<List<Order>> queues = new ArrayList<>();
                for (List<Order> q : c.queues()) if (Construction.company(q.get(0).companyId).equals(d.id)) queues.add(q);
                out.add(new Block(BH + 4f, 4f, y -> companyHeader(d, queues, x, y, w)));
            }
            out.add(new Block(6f, 0f, y -> { }));
            out.add(new Block(26f, 4f, y -> heading("Building companies", x, y, w)));
            List<BuilderDefs.Def> all = new ArrayList<>();
            all.add(BuilderDefs.local());
            // 2.5.0: companies from mods you don't have (no world for them) are left out.
            for (BuilderDefs.Def d : BuilderDefs.all()) {
                if (Builders.isHired(d.id) || Builders.homeMarket(d) != null) all.add(d);
            }
            for (BuilderDefs.Def d : all) out.add(new Block(60f, 4f, y -> companyRow(d, x, y, w)));
            layOut(out, x, w, TOP, height - 10f);
        }

        /** A working company's name in its color, how busy it is, and its perk and loyalty in the tooltip. */
        private void companyHeader(BuilderDefs.Def d, List<List<Order>> queues, float x, float y, float w) {
            label(d.name, Builders.color(d), x, y, 360f, BH, Alignment.LMID, Fonts.INSIGNIA_LARGE);
            String busy;
            if (queues.isEmpty()) busy = "Free now.";
            else if (queues.size() == 1) busy = freeLine(queues.get(0));
            else busy = "Building on " + queues.size() + " colonies.";
            text(busy, Misc.getGrayColor(), x + 370f, y + 4f, w - 370f);
            tip(x, y, 360f, BH, d.name, d.perk + " " + Builds.loyaltyLine(d.id));
        }

        private void companyRow(BuilderDefs.Def d, float x, float y, float w) {
            box(x, y, w, 60f);
            boolean hired = Builders.isHired(d.id);
            // 2.6.0: the name in its home faction's color (darker until hired).
            text(d.name, Builders.color(d), x + 10f, y + 4f, w - 340f);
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
                notice("Nothing for sale", "Homes you build go up for sale when they are done. You can also put an"
                        + " empty home on your colony up for sale from the Homes page.");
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
            text("Desirability", fieldName(), dx, y + 6f, 110f);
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
            tip(bx, y + 14f, 100f, BH, "Details", "Opens the home on the Homes page: its upgrades, furniture and"
                    + " repairs.");
            String noKeep = Builds.cannotKeep(p);
            button("keep:" + p.id, "Keep it", bx + 108f, y + 14f, 100f, BH, noKeep == null);
            tip(bx + 108f, y + 14f, 100f, BH, "Keep it", "Takes it off the market so you can rent it out. Kept homes"
                    + " count against your home limit.", noKeep);
        }

        // ---- Actions ----

        @Override
        protected void onAction(Object action) {
            if (tabClicked(action)) return;
            String[] parts = LandlordPage.parts(action, 2);
            MarketAPI m = selectedColony != null ? Global.getSector().getEconomy().getMarket(selectedColony) : null;
            switch (parts[0]) {
                case "colony":
                    selectedColony = parts[1];
                    resetScroll("construction:" + Tab.BUILD.name());
                    resetScroll("construction:" + Tab.AREAS.name());
                    areaPick = null;
                    areaPlace = null;
                    message = "";
                    break;
                case "aco": {
                    // 2.7.0: the Areas tab's company arrows.
                    List<BuilderDefs.Def> pool = Builders.pool();
                    int at = 0;
                    for (int i = 0; i < pool.size(); i++) if (pool.get(i).id.equals(Construction.company(plan.company))) at = i;
                    plan.company = pool.get(Math.floorMod(at + Integer.parseInt(parts[1]), pool.size())).id;
                    break;
                }
                case "apick": {
                    // The upgrade, then the building it is for.
                    String[] pick = LandlordPage.parts(parts[1], 2);
                    areaPick = pick[0];
                    areaPlace = pick.length > 1 ? pick[1] : Environment.NOTHING;
                    break;
                }
                case "acard":
                    if (parts.length > 1 && !parts[1].equals(areaPlace)) {
                        areaPlace = parts[1];
                        areaPick = null;
                    }
                    break;
                case "areaorder":
                    if (m != null && areaPick != null) {
                        String no = Builds.cannotOrderArea(m, areaPlace, areaPick, plan.company);
                        result(no != null ? no : Builds.orderArea(m, areaPlace, areaPick, plan.company), no != null);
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
                case "company":
                    plan.company = parts[1];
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
                case "queue":
                    host.showQueue();
                    break;
                case "details":
                    host.showHome(parts[1]);
                    break;
                default:
                    break;
            }
            rebuild();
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
