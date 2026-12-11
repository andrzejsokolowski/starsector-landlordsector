package landlordsector.manage;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.Fonts;
import com.fs.starfarer.api.util.Misc;

import landlordsector.Actions;
import landlordsector.Finders;
import landlordsector.MarketRules;
import landlordsector.Portfolio;
import landlordsector.Property;
import landlordsector.PropertyStats;
import landlordsector.RentSetting;
import landlordsector.Tenant;
import landlordsector.TenantRules;
import landlordsector.Tenants;
import landlordsector.data.FinderDefs;
import landlordsector.data.TenantTraits;
import landlordsector.ui.PropertyView;
import oddiszcommons.manage.ManagePage;

/** The "Real estate" tab of the OddiszCommons Manage screen: homes, the tenant pool and finders. */
public class RealEstatePage implements ManagePage {

    private enum Mode { HOMES, POOL, FINDERS }

    private enum Sub { DETAILS, TENANT, FURNITURE, UPGRADES, SERVICES, LOG }

    /** Kept while the game runs, so reopening the tab shows the same place. */
    private Mode mode = Mode.HOMES;
    private Sub sub = Sub.DETAILS;
    private String selectedHome;
    private String selectedPool;
    private String selectedFinder;

    /** 2.0.0: set by the Construction page, the home to show when this page opens. */
    private static String showHome;

    /** Opens this page on one home's details. False when the Manage screen could not switch to it right now. */
    public static boolean open(String homeId) {
        showHome = homeId;
        boolean ok = false;
        try {
            ok = oddiszcommons.manage.Manage.openPage(landlordsector.Settings.MOD_ID);
        } catch (Throwable ignored) {
            // The Manage screen can't switch now; the queued tab below may still do it.
        }
        if (!ok) {
            try {
                oddiszcommons.manage.ManageBar.requestTabSelect(landlordsector.Settings.MOD_ID);
            } catch (Throwable ignored) {
                showHome = null;
            }
        }
        return ok;
    }

    @Override
    public CustomPanelAPI createPanel(float width, float height) {
        if (showHome != null) {
            selectedHome = showHome;
            mode = Mode.HOMES;
            sub = Sub.DETAILS;
            showHome = null;
        }
        Portfolio.get().news = false;
        View view = new View(width, height);
        CustomPanelAPI panel = Global.getSettings().createCustom(width, height, view);
        view.attach(panel);
        return panel;
    }

    @Override
    public boolean hasNews() {
        return Global.getSector() != null && Portfolio.get().news;
    }

    final class View extends PropertyView {

        private static final float LIST_W = 260f;
        private static final float ROW_H = 50f;
        private static final float TOP = 96f;

        private int page;
        private String pendingSell;
        private String message = "";
        private Color messageColor = Misc.getTextColor();

        View(float width, float height) {
            super(width, height);
        }

        @Override
        protected void build() {
            Portfolio portfolio = Portfolio.get();
            List<Property> all = portfolio.properties();
            float worth = 0f;
            for (Property pr : all) worth += pr.value();

            title("Real estate", 10f, 8f, 300f);
            float bx = width - 8f - 3 * 160f;
            modeButton(Mode.HOMES, "Homes: " + all.size(), "H", bx);
            modeButton(Mode.POOL, "Tenant pool: " + portfolio.tenantPool().size(), "P", bx + 160f);
            modeButton(Mode.FINDERS, "Headhunters: " + Finders.hired().size(), "U", bx + 320f);
            text(all.size() + (all.size() == 1 ? " property" : " properties") + " worth "
                    + Misc.getDGSCredits(worth) + ". Credits: " + Misc.getDGSCredits(Actions.credits()) + ".",
                    10f, 38f, width - 20f);
            String family = (portfolio.lastKidPay > 0f ? ", your kids sent home " + Misc.getDGSCredits(portfolio.lastKidPay)
                    : "") + (portfolio.lastKidCost > 0f ? ", raising your kids " + Misc.getDGSCredits(portfolio.lastKidCost)
                    : "") + (portfolio.lastAlimony > 0f ? ", child support " + Misc.getDGSCredits(portfolio.lastAlimony) : "")
                    + (portfolio.lastHomeShares > 0f ? ", a former spouse's share of a home "
                    + Misc.getDGSCredits(portfolio.lastHomeShares) : "");
            text("Last month: rent " + Misc.getDGSCredits(portfolio.lastRent) + ", home sales on your colonies "
                    + Misc.getDGSCredits(portfolio.lastSales) + ", property tax "
                    + Misc.getDGSCredits(portfolio.lastTax) + family + ".", Misc.getGrayColor(), 10f, 56f, width - 20f);
            text(message, messageColor, 10f, 74f, width - 20f);

            switch (mode) {
                case POOL:
                    buildPool();
                    break;
                case FINDERS:
                    buildFinders();
                    break;
                default:
                    buildHomes(all);
            }
        }

        private void modeButton(Mode m, String caption, String key, float x) {
            Btn b = hotkeyButton("mode:" + m.name(), caption, key, x, 8f, 152f, 26f);
            b.selected = mode == m;
        }

        /** H, P, U switch Homes, Tenant pool, Headhunters; D, T, F, G, L the home's Details, Tenants, Furniture, Upgrades, Log. */
        @Override
        protected boolean onKey(int key) {
            String a = null;
            switch (key) {
                case org.lwjgl.input.Keyboard.KEY_H: a = "mode:HOMES"; break;
                case org.lwjgl.input.Keyboard.KEY_P: a = "mode:POOL"; break;
                case org.lwjgl.input.Keyboard.KEY_U: a = "mode:FINDERS"; break;
                case org.lwjgl.input.Keyboard.KEY_D: if (mode == Mode.HOMES) a = "sub:DETAILS"; break;
                case org.lwjgl.input.Keyboard.KEY_T: if (mode == Mode.HOMES) a = "sub:TENANT"; break;
                case org.lwjgl.input.Keyboard.KEY_F: if (mode == Mode.HOMES) a = "sub:FURNITURE"; break;
                case org.lwjgl.input.Keyboard.KEY_G: if (mode == Mode.HOMES) a = "sub:UPGRADES"; break;
                case org.lwjgl.input.Keyboard.KEY_S: if (mode == Mode.HOMES) a = "sub:SERVICES"; break;
                case org.lwjgl.input.Keyboard.KEY_L: if (mode == Mode.HOMES && !sideLog()) a = "sub:LOG"; break;
                default: break;
            }
            if (a == null) return false;
            onAction(a);
            return true;
        }

        /** 1.5.3: the icon row stops before the event log when the log sits right of the sheet. */
        @Override
        protected float iconRowWidth(float w, float cw) {
            return sideLog() ? cw : w;
        }

        private boolean sideLog() {
            return sideLogX() + 200f <= width - 8f;
        }

        /** Where the event log starts: right of the sheet. */
        private float sideLogX() {
            return rightX() + contentWidth(rightW()) + 28f;
        }

        private float rightX() {
            return 8f + LIST_W + 16f;
        }

        private float rightW() {
            return width - rightX() - 8f;
        }

        /** A list on the left, paged. Returns the first and last index shown. */
        private int[] pageRange(int count) {
            int perPage = Math.max(1, (int) ((height - TOP - 44f) / (ROW_H + 4f)));
            int pages = Math.max(1, (count + perPage - 1) / perPage);
            page = Math.max(0, Math.min(page, pages - 1));
            if (pages > 1) {
                float fy = height - 36f;
                button("prev", "<", 8f, fy, 40f, 28f, page > 0);
                label("Page " + (page + 1) + " of " + pages, Misc.getTextColor(), 52f, fy, LIST_W - 88f, 28f,
                        Alignment.MID, Fonts.DEFAULT_SMALL);
                button("next", ">", 8f + LIST_W - 40f, fy, 40f, 28f, page < pages - 1);
            }
            return new int[] {page * perPage, Math.min(count, (page + 1) * perPage)};
        }

        private float rowY(int i, int first) {
            return TOP + (i - first) * (ROW_H + 4f);
        }

        // ---- Homes ----

        private void buildHomes(List<Property> all) {
            if (all.isEmpty()) {
                text("You own no homes yet. Property agents sell them: look for one in a market's comm"
                        + " directory.", 10f, TOP + 10f, width - 20f);
                return;
            }
            Property chosen = findHome(selectedHome);
            if (chosen == null) chosen = all.get(0);
            selectedHome = chosen.id;

            int[] range = pageRange(all.size());
            for (int i = range[0]; i < range[1]; i++) {
                Property pr = all.get(i);
                float y = rowY(i, range[0]);
                area("home:" + pr.id, 8f, y, LIST_W, ROW_H, pr == chosen);
                // Rented homes grey, vacant ones orange: the ones that need you stand out (0.3.8).
                text(pr.displayName(), pr.playerHome ? Misc.getTextColor() : ((pr.tenant != null || pr.forSale)
                        && !pr.condemned ? Misc.getGrayColor() : Misc.getHighlightColor()), 18f, y + 5f, LIST_W - 20f);
                text(homeStatus(pr), homeStatusColor(pr), 18f, y + 25f, LIST_W - 20f);
            }

            float rx = rightX();
            boolean sideLog = sideLog();
            Btn d = hotkeyButton("sub:DETAILS", "Details", "D", rx, TOP, 124f, 24f);
            d.selected = sub == Sub.DETAILS;
            Btn t = hotkeyButton("sub:TENANT", chosen.playerHome ? "Family" : (chosen.tenant != null ? "Tenants"
                    : "Tenants: " + chosen.applicants().size()), "T", rx + 128f, TOP, 124f, 24f);
            t.selected = sub == Sub.TENANT;
            Btn f = hotkeyButton("sub:FURNITURE", "Furniture", "F", rx + 256f, TOP, 124f, 24f);
            f.selected = sub == Sub.FURNITURE;
            Btn g = hotkeyButton("sub:UPGRADES", "Upgrades", "G", rx + 384f, TOP, 124f, 24f);
            g.selected = sub == Sub.UPGRADES;
            Btn sv = hotkeyButton("sub:SERVICES", "Services", "S", rx + 512f, TOP, 124f, 24f);
            sv.selected = sub == Sub.SERVICES;
            if (!sideLog) {
                Btn l = hotkeyButton("sub:LOG", "Log", "L", rx + 640f, TOP, 124f, 24f);
                l.selected = sub == Sub.LOG;
            } else if (sub == Sub.LOG) {
                sub = Sub.DETAILS;
            }

            float y0 = TOP + 34f;
            switch (sub) {
                case TENANT:
                    buildTenantTab(chosen, rx, y0);
                    break;
                case FURNITURE:
                    buildFurnitureTab(chosen, rx, y0);
                    break;
                case UPGRADES:
                    buildUpgradesTab(chosen, rx, y0);
                    break;
                case SERVICES:
                    buildServicesTab(chosen, rx, y0);
                    break;
                case LOG:
                    homeLog(chosen, rx, y0, contentWidth(rightW()));
                    break;
                default:
                    buildDetails(chosen, rx, y0);
            }
            if (sideLog) {
                float lx = sideLogX();
                title("Events", lx, TOP, width - 8f - lx);
                homeLog(chosen, lx, TOP + 34f, width - 8f - lx);
            }
        }

        private String homeStatus(Property pr) {
            MarketAPI m = pr.market();
            if (pr.condemned) return "Condemned";
            // 2.0.0: up for sale to the colony's families.
            if (pr.forSale) {
                // 2.2.0: a home built at Not for sale waits for you to keep it.
                if (landlordsector.data.BuildTable.price(pr.salePrice).keep) return "Not for sale, waiting for you";
                return "For sale: " + Misc.getDGSCredits(pr.askingPrice()) + " ("
                        + landlordsector.data.BuildTable.price(pr.salePrice).name + ")";
            }
            if (pr.playerHome) {
                landlordsector.Tenant t = pr.partner();
                return t != null ? "Your home, with " + t.firstName() + " (" + landlordsector.Family.noun(t) + ")"
                        : "Your home";
            }
            if (m != null && MarketRules.hostile(m) && pr.isRented()) return "Rent frozen";
            if (pr.tenant != null) return Misc.getDGSCredits(pr.expectedRent()) + " a month, " + pr.tenant.name;
            int a = pr.applicants().size();
            if (a > 0) return "Vacant, " + a + (a == 1 ? " applicant" : " applicants");
            return pr.advertising ? "Vacant, advertising" : "Vacant";
        }

        private Color homeStatusColor(Property pr) {
            if (pr.condemned) return Misc.getNegativeHighlightColor();
            if (pr.forSale) return Misc.getGrayColor();
            if (pr.playerHome) return Misc.getPositiveHighlightColor();
            if (pr.tenant == null) return Misc.getHighlightColor();
            return Misc.getGrayColor();
        }

        private void buildDetails(Property chosen, float rx, float y0) {
            MarketAPI m = chosen.market();
            PropertyStats st = chosen.stats();
            float rw = rightW();
            Sheet s = new Sheet();
            s.title = chosen.name != null ? chosen.name : chosen.tier().name;
            // Andrzej, 0.5.0: the place at the top, not under the picture.
            text(chosen.tier().name + " on " + (m != null ? where(m) : chosen.marketName + " (gone)"),
                    Misc.getGrayColor(), rx, y0, contentWidth(rw));
            y0 += 22f;
            s.art = chosen.artPath;
            s.valueLine = Misc.getDGSCredits(chosen.value());
            s.valueLines = PropertyStats.valueLines(chosen.tier(), chosen.basePrice, st.grade, st.marketMult,
                    chosen.drift, chosen.traitPrice(), chosen.decor(), chosen.condition, chosen.condemned,
                    chosen.value());
            float next = chosen.expectedRent();
            // 1.18.0 (Andrzej: "dynamically update the rent value if you switch"): the rent at the setting you ask.
            RentSetting asking = chosen.askingRent();
            float atAsking = chosen.rentAt(asking);
            if (chosen.playerHome || chosen.condemned || m == null) {
                s.rentLine = "none";
            } else if (chosen.forSale) {
                s.rentLine = "none while it is for sale";
            } else if (chosen.tenant == null) {
                s.rentLine = Misc.getDGSCredits(atAsking) + " a month at " + asking.label + ", once rented";
            } else if (next <= 0f && chosen.setting() != asking) {
                s.rentLine = "none now, " + Misc.getDGSCredits(atAsking) + " a month at " + asking.label
                        + " from the next lease";
            } else if (next <= 0f) {
                s.rentLine = "none";
            } else if (chosen.setting() != asking) {
                s.rentLine = Misc.getDGSCredits(next) + " a month, " + Misc.getDGSCredits(atAsking) + " at " + asking.label
                        + " from the next lease";
            } else {
                s.rentLine = Misc.getDGSCredits(next) + " a month";
            }
            s.condition = chosen.condition;
            if (chosen.condemned) {
                s.occupancy = "Condemned";
                s.occupancyColor = Misc.getNegativeHighlightColor();
            } else if (chosen.playerHome) {
                landlordsector.Tenant pt = chosen.partner();
                s.occupancy = pt != null ? "You live here with " + pt.name + ", your " + landlordsector.Family.noun(pt)
                        : "You live here";
                s.occupancyColor = Misc.getPositiveHighlightColor();
            } else if (chosen.forSale) {
                // 2.0.0: up for sale to the colony's families.
                float chance = landlordsector.Builds.saleChance(chosen);
                s.occupancy = landlordsector.data.BuildTable.price(chosen.salePrice).keep
                        ? "Not for sale: keep it to rent it out or live in it"
                        : "For sale at " + landlordsector.data.BuildTable.price(chosen.salePrice).name + ", "
                        + Misc.getDGSCredits(chosen.askingPrice()) + (chance > 0.0001f ? ", " + percent(chance)
                        + " a month" : ", nobody wants it at this price");
                s.occupancyColor = Misc.getHighlightColor();
            } else if (chosen.tenant == null) {
                s.occupancy = chosen.advertising ? "Vacant, advertising" : "Vacant";
                s.occupancyColor = Misc.getHighlightColor();
            } else if (m != null && MarketRules.hostile(m)) {
                s.occupancy = "Rent frozen: the owners are hostile";
                s.occupancyColor = Misc.getNegativeHighlightColor();
            } else {
                s.occupancy = "Rented to " + chosen.tenant.name;
            }
            s.stats = st;
            // 2.0.0: how much a colony's families want it.
            landlordsector.Desirability.Result desire = landlordsector.Desirability.explain(chosen);
            s.desirability = desire.score;
            s.desirabilityLines = desire.lines;
            s.traits.addAll(houseTraits(chosen.traits()));
            s.traitIds.addAll(chosen.traits());
            s.tierId = chosen.tier().id;
            if (chosen.market() != null) s.areaPicture = areaPicture(chosen.market(), chosen.neighbor);
            s.upgrades.addAll(upgradeItems(chosen));
            s.upgradeIds.addAll(chosen.renovationIds());
            s.furniture.addAll(furnitureItems(chosen));
            s.size = chosen.tier().name;
            s.furnitureSlots = chosen.tier().slots;
            s.tenant = chosen.tenant == null ? "" : (chosen.tenant.isPartner() ? chosen.tenant.name + ", your "
                    + landlordsector.Family.noun(chosen.tenant) : nameAndFaction(chosen.tenant));
            s.tenantRef = chosen.tenant;
            s.extra.add(new String[] {chosen.built ? "Built for" : "Bought for", Misc.getDGSCredits(chosen.paidPrice)});
            s.extra.add(new String[] {"Rent so far", Misc.getDGSCredits(chosen.totalRent)
                    + " (last month " + Misc.getDGSCredits(chosen.lastRent) + ")"});
            // 1.18.0 (Andrzej): "Invested thus far", the money in and out of this home, with the details on hover.
            float net = chosen.totalRent - chosen.invested();
            s.extra.add(new String[] {"Invested thus far", (net >= 0f ? "Up " : "Down ") + Misc.getDGSCredits(Math.abs(net)),
                    net >= 0f ? "+" : "-"});
            s.extraTips.put("Invested thus far", investedLines(chosen, net));
            // 1.14.0 (LLS-44): the mortgage, with a Pay off button on its own row under the others.
            boolean loan = landlordsector.Mortgage.has(chosen);
            if (loan) s.extra.add(new String[] {"Mortgage", landlordsector.Mortgage.sheetLine(chosen)});
            float maxImg = height - y0 - sheetTextHeight(s, rw) - 48f - (loan ? 34f : 0f);
            float end = sheet(s, rx, y0, rw, maxImg);

            float cy = Math.min(end + 8f, height - 36f - (loan ? 34f : 0f));
            if (loan) {
                button("payoff:" + chosen.id, "Pay off the mortgage: " + Misc.getDGSCredits(chosen.loanLeft), rx,
                        cy + 34f, 300f, 28f, Actions.credits() >= chosen.loanLeft);
                tip(rx, cy + 34f, 300f, 28f, "Pay off", "Pays the rest of the loan now, with no fee. No more monthly"
                        + " payments.");
            }
            // 2.0.0: homes on your colonies sell to the colony's families at the price you set.
            boolean colony = landlordsector.Builds.canBuildOn(m);
            // 1.12.0: the arrows set the rent you ask; a running lease keeps its own rent until it ends.
            RentSetting set = chosen.askingRent();
            if (chosen.forSale) {
                landlordsector.data.BuildTable.Option price = landlordsector.data.BuildTable.price(chosen.salePrice);
                java.util.List<landlordsector.data.BuildTable.Option> all = landlordsector.data.BuildTable.prices();
                label("Price", Misc.getGrayColor(), rx, cy, 50f, 28f, Alignment.LMID, Fonts.DEFAULT_SMALL);
                button("pricedown:" + chosen.id, "<", rx + 50f, cy, 30f, 28f, all.indexOf(price) > 0);
                label(price.name, Misc.getHighlightColor(), rx + 84f, cy, 90f, 28f, Alignment.MID, Fonts.DEFAULT_SMALL);
                button("priceup:" + chosen.id, ">", rx + 178f, cy, 30f, 28f, all.indexOf(price) < all.size() - 1);
                tip(rx, cy, 210f, 28f, "Price", priceTip());
            } else if (!chosen.playerHome) {
                label("Rent", Misc.getGrayColor(), rx, cy, 50f, 28f, Alignment.LMID, Fonts.DEFAULT_SMALL);
                button("lower:" + chosen.id, "<", rx + 50f, cy, 30f, 28f, set != RentSetting.FREE);
                label(set.label, Misc.getHighlightColor(), rx + 84f, cy, 90f, 28f, Alignment.MID, Fonts.DEFAULT_SMALL);
                button("higher:" + chosen.id, ">", rx + 178f, cy, 30f, 28f, set != RentSetting.GREEDY);
            }
            float cost = chosen.repairCost();
            button("repair:" + chosen.id, cost > 0f ? "Repair for " + Misc.getDGSCredits(cost) : "No repairs needed",
                    rx + 220f, cy, 200f, 28f, cost > 0f && Actions.credits() >= cost && m != null);
            if (chosen.hasMarks()) {
                tip(rx + 220f, cy, 200f, 28f, "Repair", "Brings the home back to 100% and cleans off graffiti and dirt.");
            }
            if (colony && chosen.forSale) {
                String noKeep = landlordsector.Builds.cannotKeep(chosen);
                button("keep:" + chosen.id, "Keep it", rx + 430f, cy, 220f, 28f, noKeep == null);
                tip(rx + 430f, cy, 220f, 28f, "Keep it", "Takes the home off the market so you can rent it out. Kept"
                        + " homes count against your home limit, homes for sale don't.", noKeep);
            } else if (colony) {
                String noPut = landlordsector.Builds.cannotPutUp(chosen);
                button("forsale:" + chosen.id, "Put up for sale", rx + 430f, cy, 220f, 28f, noPut == null);
                tip(rx + 430f, cy, 220f, 28f, "Put up for sale", "On your colonies, homes sell to the colony's"
                        + " families, not to a broker. The more they want a home (its Desirability) and the lower your"
                        + " price, the sooner one of them buys it. The furniture goes with the home.", noPut);
            } else {
                boolean confirm = chosen.id.equals(pendingSell);
                button("sell:" + chosen.id, (confirm ? "Confirm: sell for " : "Sell for ")
                        + Misc.getDGSCredits(chosen.saleValue(false)), rx + 430f, cy, 220f, 28f,
                        Actions.cannotSell(chosen) == null);
                String noSale = Actions.cannotSell(chosen);
                boolean furnished = chosen.furnitureCount() > 0;
                tip(rx + 430f, cy, 220f, 28f, "Selling", "You can sell a home in any condition, rented or not. You get"
                        + " its value minus a " + Math.round(landlordsector.TierTable.economy().brokerFee * 100f)
                        + "% broker fee." + (furnished ? " The furniture goes back into your"
                        + " furniture storage." : "") + (loan ? " The rest of the mortgage ("
                        + Misc.getDGSCredits(chosen.loanLeft) + ") comes out of the price first." : ""), noSale);
                // Only as wide as the sheet, so it never runs into the event log.
                float fw = Math.min(230f, contentWidth(rw) - 660f);
                if (furnished && fw >= 150f) {
                    boolean confirmF = ("furnished:" + chosen.id).equals(pendingSell);
                    button("sellfurnished:" + chosen.id, (confirmF ? "Confirm: " : "Sell furnished: ")
                            + Misc.getDGSCredits(chosen.saleValue(true)), rx + 660f, cy, fw, 28f,
                            Actions.cannotSell(chosen) == null);
                    tip(rx + 660f, cy, fw, 28f, "Selling furnished", "The furniture stays in the home and the buyer pays"
                            + " its full price on top: " + Misc.getDGSCredits(chosen.furnitureValue()) + ".", noSale);
                }
            }
            if (!chosen.playerHome && !chosen.forSale) {
                String leaseNote = landlordsector.Leases.has(chosen.tenant) && chosen.tenant.leaseRent != null
                        && chosen.tenant.leaseRent != set ? chosen.tenant.firstName() + " pays "
                        + chosen.tenant.leaseRent.label + " rent until the lease ends." : null;
                tip(rx, cy, 210f, 28f, "Rent", "Free: no rent at all. Anyone can afford it, tenants are grateful, and rich"
                        + " ones take a smaller home than usual. Charity and Low: less rent, happier tenants, more reputation."
                        + " High and Greedy: more rent, unhappier tenants, lost reputation.", "A lower rent counts at once."
                        + " During a lease you can raise it again up to Normal, or up to the rent the tenant signed"
                        + " for. Anything higher starts with the next lease.", leaseNote);
            }
        }

        /** "Bargain 80% of the value ... Greedy 150%": the sale prices for the Price tooltip. */
        private String priceTip() {
            StringBuilder sb = new StringBuilder();
            for (landlordsector.data.BuildTable.Option o : landlordsector.data.BuildTable.prices()) {
                if (o.keep) continue;
                if (sb.length() > 0) sb.append(", ");
                sb.append(o.name).append(" ").append(Math.round(o.mult * 100f)).append("%");
            }
            return "What you ask, as a share of the home's value: " + sb + ". A lower price makes families buy sooner."
                    + " Families who want a home a lot still buy it at a high price. Not for sale: no family buys it.";
        }

        private String percent(float chance) {
            return Math.max(1, Math.round(chance * 100f)) + "% chance";
        }
        private void buildTenantTab(Property p, float rx, float y0) {
            float cw = contentWidth(rightW());
            if (p.playerHome) {
                // 1.16.0 (LLS-46): the family has its own page next to this one.
                text("Your family is on the Family page of the Manage screen.", Misc.getGrayColor(), rx, y0 + 5f, cw);
                button("familypage:" + p.id, "Go to Family page", rx, y0 + 34f, 200f, 28f, true);
                return;
            }
            if (p.forSale) {
                // 2.0.0: a home for sale takes no tenants.
                text("This home is up for sale, so no tenants move in. Keep it to rent it out.", Misc.getGrayColor(), rx,
                        y0 + 5f, cw);
                String noKeep = landlordsector.Builds.cannotKeep(p);
                button("keep:" + p.id, "Keep it", rx, y0 + 34f, 200f, 28f, noKeep == null);
                if (noKeep != null) tip(rx, y0 + 34f, 200f, 28f, "Keep it", noKeep);
                return;
            }
            if (p.tenant != null) {
                float ny = tenantCard(p.tenant, p, rx, y0, cw);
                float months = Global.getSector().getClock().getElapsedDaysSince(p.tenant.since) / 30f;
                text("Living here " + Math.max(0, Math.round(months)) + (Math.round(months) == 1 ? " month. " : " months. ")
                        + landlordsector.Leases.cardLine(p.tenant), Misc.getGrayColor(), rx, ny + 4f, cw);
                if (isTyping("nick:" + p.id)) {
                    nicknameBox(rx, ny + 30f, cw);
                    return;
                }
                float fee = landlordsector.Leases.evictFee(p);
                button("evict:" + p.id, fee > 0f ? "Evict, pay " + Misc.getDGSCredits(fee) : "Evict " + p.tenant.name,
                        rx, ny + 30f, 240f, 28f, fee <= 0f || Actions.credits() >= fee);
                tip(rx, ny + 30f, 240f, 28f, "Evict", fee > 0f ? "The lease still runs " + landlordsector.Leases.monthsLeft(
                        p.tenant) + " months. Breaking it costs you half their rent for the months left, at least one"
                        + " month." : (landlordsector.Leases.breached(p.tenant) ? p.tenant.firstName() + " broke the"
                        + " lease lately, so evicting is free." : (p.tenant.openEnded ? "Free: an open-ended lease can"
                        + " end at any time." : "Free: there is no lease to break.")));
                declareButton(p, rx + 250f, ny + 30f);
                nicknameButton(p, p.tenant, rx + 460f, ny + 30f);
                leaseButton(p, rx, ny + 64f, "Next lease: ");
                questionBox(p, rx, ny + 104f, cw);
                return;
            }
            if (p.condemned) {
                text("Condemned. Repair it before anyone moves in.", Misc.getNegativeHighlightColor(), rx, y0, cw);
                return;
            }
            float normal = Actions.normalRent(p);
            Btn adv = button("advertise:" + p.id, p.advertising ? "Advertising: on" : "Advertising: off", rx, y0, 200f,
                    28f, true);
            adv.selected = p.advertising;
            landlordsector.data.Services.Def scrDef = landlordsector.data.Services.get(
                    landlordsector.data.Services.SCREENING);
            boolean screening = p.hasService(landlordsector.data.Services.SCREENING);
            Btn scr = button("screening:" + p.id, (screening ? "Screening service: on, " : "Screening service: off, ")
                    + Misc.getDGSCredits(scrDef != null ? Actions.servicePrice(p, scrDef) : 0f) + " a month",
                    rx + 210f, y0, 360f, 28f, scrDef != null);
            scr.selected = screening;
            tip(rx, y0, 200f, 28f, "Advertising", "While on, people looking for a home apply to rent it, up to "
                    + TenantRules.MAX_APPLICANTS + " at a time. Each waits " + Math.round(TenantRules.APPLICANT_DAYS)
                    + " days for your answer. They come faster to good locations, comfortable homes and cheap rent."
                    + " Applicants are more likely to have traits that suit this home and less likely to hate it."
                    + " You see one trait of each until you screen them.");
            tip(rx + 210f, y0, 360f, 28f, "Screening service", "A company checks everyone who answers your advert"
                    + " before they reach you, for a tenth of the Normal rent a month. Applicants are then half as"
                    + " likely to have bad traits. It does not show their traits: the Screen button on an applicant"
                    + " does that, for half a month's Normal rent (at least 500).");
            int pool = Portfolio.get().tenantPool().size();
            text(pool > 0 ? pool + (pool == 1 ? " tenant waits" : " tenants wait") + " in your tenant pool." : "",
                    Misc.getGrayColor(), rx, y0 + 36f, cw);
            if (cw >= 790f) declareButton(p, rx + 580f, y0);
            else declareButton(p, rx + cw - 200f, y0 + 32f);
            if (cw >= 790f) leaseButton(p, rx + 580f, y0 + 32f, "Lease: ");

            float y = y0 + 62f;
            title("Applicants", rx, y, cw);
            y += 30f;
            if (p.applicants().isEmpty()) {
                text(p.advertising ? "No applicants yet." : "Not advertising.", Misc.getGrayColor(), rx, y, cw);
                y += 26f;
            }
            float fee = TenantRules.screeningFee(normal);
            for (Tenant a : p.applicants()) {
                applicantRow(p, a, rx, y, cw, fee);
                y += 72f;
            }
            // The tenant pool in its own spot under the applicants (Andrzej, 0.3.8).
            List<Tenant> poolList = Portfolio.get().tenantPool();
            y += 8f;
            title("From your tenant pool", rx, y, cw);
            y += 30f;
            if (poolList.isEmpty()) {
                text("Nobody waits in your tenant pool. Headhunters bring tenants there.", Misc.getGrayColor(), rx, y,
                        cw);
                return;
            }
            for (Tenant a : poolList) {
                if (y + 66f > height - 8f) break;
                poolRow(p, a, rx, y, cw);
                y += 72f;
            }
        }

        /** 1.18.0: the tooltip of "Invested thus far". */
        private java.util.List<String[]> investedLines(Property p, float net) {
            java.util.List<String[]> l = new java.util.ArrayList<>();
            l.add(new String[] {"Original price: " + Misc.getDGSCredits(p.paidPrice), null});
            l.add(new String[] {"Upgrades: " + Misc.getDGSCredits(p.spentUpgrades), null});
            l.add(new String[] {"Repairs: " + Misc.getDGSCredits(p.spentRepairs), null});
            l.add(new String[] {"Tenants and services: " + Misc.getDGSCredits(p.spentTenants), null});
            if (p.loanInterest >= 0.5f) {
                l.add(new String[] {"Mortgage interest: " + Misc.getDGSCredits(p.loanInterest), null});
            }
            l.add(new String[] {"Rent: " + Misc.getDGSCredits(p.totalRent), "+"});
            l.add(new String[] {(net >= 0f ? "Total: up " : "Total: down ") + Misc.getDGSCredits(Math.abs(net)),
                    net >= 0f ? "+" : "-"});
            l.add(new String[] {"Selling it now would bring in " + Misc.getDGSCredits(p.saleValue(false))
                    + (landlordsector.Mortgage.has(p) ? ", minus the " + Misc.getDGSCredits(p.loanLeft) + " left on the mortgage" : "")
                    + ".", null});
            if (!p.costsCounted) {
                l.add(new String[] {"Upgrades, repairs and tenant costs count from Landlordsector 1.18.0 on.", null});
            }
            return l;
        }

        /** 1.12.0 (LLS-33): the lease length new tenants sign here. */
        private void leaseButton(Property p, float x, float y, String caption) {
            button("lease:" + p.id, caption + landlordsector.Leases.termName(p.leaseTerm()), x, y, 200f, 28f, true);
            tip(x, y, 200f, 28f, "Lease", "How long new tenants sign for: 6, 12 or 24 months. During a lease the"
                    + " tenant stays even when unhappy, the rent stays as signed (you can still lower it), and"
                    + " evicting costs you half the rent of the months left, unless they broke the lease first. A"
                    + " longer lease makes tenants a little happier. When it ends, you decide whether to renew. A"
                    + " happy tenant can also get an open-ended lease: they stay as long as they are happy, and the"
                    + " rent and evicting are up to you at any time.");
        }

        /** 1.12.0 (LLS-32): a question from this home, with a button per answer. */
        private void questionBox(Property p, float x, float y, float w) {
            landlordsector.data.TenantEvents.Def d = landlordsector.Choices.question(p);
            if (d == null || y + 60f > height - 8f) return;
            title("Waiting for your answer", x, y, w);
            float yy = y + 30f;
            yy += wrapped(p.decision.text, 0, Misc.getTextColor(), Misc.getTextColor(), x, yy, w) + 4f;
            if (p.decision.said != null) {
                yy += wrapped(p.decision.who + ": \"" + p.decision.said + "\"", 0, Misc.getGrayColor(),
                        Misc.getGrayColor(), x, yy, w) + 4f;
            }
            for (int i = 0; i < d.choices.size(); i++) {
                if (yy + 28f > height - 8f) break;
                landlordsector.data.TenantEvents.Def a = d.choices.get(i);
                String no = landlordsector.Choices.cannot(p, a);
                button("answer:" + p.id + ":" + i, landlordsector.Choices.label(p, a), x, yy, Math.min(w, 420f), 26f,
                        no == null);
                if (no != null) tip(x, yy, Math.min(w, 420f), 26f, "Not now", no);
                yy += 30f;
            }
        }

        /** 1.8.0 (LLS-29): give a tenant a name you will remember. */
        private void nicknameButton(Property p, Tenant t, float x, float y) {
            button("nickname:" + p.id, t.hasNickname() ? "Change nickname" : "Nickname", x, y, 180f, 28f, true);
            tip(x, y, 180f, 28f, "Nickname", t.hasNickname() ? "Real name: " + t.realName + "."
                    + " Leave the nickname empty to use the real name again." : "Call " + t.firstName()
                    + " something you will remember. It shows everywhere instead of the name.");
        }

        private void nicknameBox(float x, float y, float w) {
            box(x, y, Math.min(w, 420f), 28f);
            text(typedText() + "_", Misc.getHighlightColor(), x + 8f, y + 5f, Math.min(w, 420f) - 16f);
            text("Type a nickname. Enter saves it, Escape cancels. Leave it empty for the real name.",
                    Misc.getGrayColor(), x, y + 34f, w);
        }

        @Override
        protected void onTyped(Object key, String text) {
            String k = String.valueOf(key);
            if (!k.startsWith("nick:")) return;
            Property p = findHome(k.substring(5));
            if (p == null || p.tenant == null) return;
            String before = p.tenant.name;
            p.tenant.setNickname(text);
            good(p.tenant.hasNickname() ? before + " is now " + p.tenant.name + "." : "Back to " + p.tenant.name + ".");
        }

        /** 1.2.0: "Declare player home": you move in, the adverts stop. */
        private void declareButton(Property p, float x, float y) {
            String no = landlordsector.Family.cannotDeclare(p);
            button("declare:" + p.id, "Declare player home", x, y, 200f, 28f, no == null);
            if (no != null) tip(x, y, 200f, 28f, "Declare player home", no);
        }

        /**
         * Furniture (0.5.0, Andrzej: "slots like the inventory ... drag&drop the furniture items into the squares"): one
         * square per slot of the home, and the furniture storage under it. Drag a piece from the storage into a slot to
         * place it, and from a slot back to the storage to take it out.
         */
        private void buildFurnitureTab(Property p, float rx, float y0) {
            float cw = contentWidth(rightW());
            int slots = p.tier().slots;
            float gap = 8f;
            float size = Math.max(56f, Math.min(96f, (cw - 7 * gap) / 8f));
            List<landlordsector.Installed> placed = new ArrayList<>();
            for (landlordsector.Installed i : p.upgrades()) if (i.furniture) placed.add(i);

            float y = y0;
            title("Furniture: " + placed.size() + " of " + slots, rx, y, cw);
            tip(rx, y, cw, 26f, "Furniture", "Drag a piece from your storage into an empty square. Drag it back to"
                    + " the storage to take it out. A home holds one of each piece.");
            y += 32f;
            for (int k = 0; k < slots; k++) {
                float sx = rx + k * (size + gap);
                box(sx, y, size, size);
                dropZone("slot", sx, y, size, size);
                if (k >= placed.size()) continue;
                landlordsector.Installed i = placed.get(k);
                String icon = icon(i.id);
                portrait(icon, sx + 4f, y + 4f, size - 8f);
                draggable("placed:" + p.id + ":" + p.upgrades().indexOf(i), icon, sx, y, size, size);
                landlordsector.data.Upgrades.Def d = i.def();
                if (d != null) tipColored(sx, y, size, size, d.name, landlordsector.ui.Tips.upgrade(d));
            }
            y += size + 24f;

            java.util.Map<String, Integer> store = Portfolio.get().furniture();
            int total = 0;
            for (Integer n : store.values()) total += n;
            title("Furniture storage: " + total, rx, y, cw);
            tip(rx, y, cw, 26f, "Furniture storage", "Furniture you keep for your homes. Open markets on worlds with a"
                    + " property agent sell a few pieces, and salvage sometimes has some. Right-click a piece in your"
                    + " cargo to put it here.");
            y += 32f;
            int perRow = Math.max(1, (int) ((cw + gap) / (size + gap)));
            int rows = Math.max(1, (store.size() + perRow - 1) / perRow);
            float areaH = rows * (size + 22f + gap);
            dropZone("storage", rx, y, cw, Math.max(size + 22f, areaH));
            int k = 0;
            for (java.util.Map.Entry<String, Integer> e : store.entrySet()) {
                landlordsector.data.Upgrades.Def d = landlordsector.data.Upgrades.get(e.getKey());
                if (d == null || e.getValue() <= 0) continue;
                float sx = rx + (k % perRow) * (size + gap);
                float sy = y + (k / perRow) * (size + 22f + gap);
                box(sx, sy, size, size);
                String icon = icon(d.id);
                portrait(icon, sx + 4f, sy + 4f, size - 8f);
                String no = Actions.cannotPlace(p, d);
                label((e.getValue() > 1 ? e.getValue() + "x " : "") + d.name, no == null ? Misc.getTextColor()
                        : Misc.getGrayColor(), sx - 4f, sy + size + 2f, size + 8f, 18f, Alignment.MID,
                        Fonts.DEFAULT_SMALL);
                List<String[]> lines = new ArrayList<>(landlordsector.ui.Tips.upgrade(d));
                if (no != null && !no.startsWith("All furniture slots")) lines.add(new String[] {no, "-"});
                tipColored(sx, sy, size, size + 20f, d.name, lines);
                draggable("stored:" + p.id + ":" + d.id, icon, sx, sy, size, size);
                k++;
            }
            float after = y + Math.max(size + 22f, areaH) + 8f;
            if (k == 0) {
                text("Empty. Open markets sell furniture, and salvage sometimes has some.", Misc.getGrayColor(), rx,
                        y + 8f, cw);
            }
            int inCargo = Actions.furnitureInCargo();
            if (inCargo > 0) {
                text(inCargo + (inCargo == 1 ? " piece" : " pieces") + " of furniture in your cargo: right-click "
                        + (inCargo == 1 ? "it" : "them") + " there to put " + (inCargo == 1 ? "it" : "them")
                        + " in storage.", Misc.getHighlightColor(), rx, after, cw);
            }
        }

        /** A piece of furniture's icon: its item's own picture. */
        private String icon(String upgradeId) {
            try {
                String n = Global.getSettings().getSpecialItemSpec(landlordsector.data.Upgrades.ITEM_PREFIX + upgradeId)
                        .getIconName();
                if (n != null && !n.isEmpty()) return n;
            } catch (Throwable ignored) {
                // An item from a mod that is gone.
            }
            return "graphics/icons/cargo/landlordsector/" + upgradeId + ".png";
        }

        @Override
        protected void onDrop(Object dragKey, Object dropKey) {
            String[] parts = String.valueOf(dragKey).split(":");
            if (parts.length < 3) return;
            Property p = findHome(parts[1]);
            if (p == null) return;
            if ("stored".equals(parts[0]) && "slot".equals(dropKey)) {
                landlordsector.data.Upgrades.Def d = landlordsector.data.Upgrades.get(parts[2]);
                if (d != null) result(Actions.place(p, d));
            } else if ("placed".equals(parts[0]) && "storage".equals(dropKey)) {
                result(Actions.takeBack(p, installedAt(p, parts[2])));
            } else {
                return;
            }
            rebuild();
        }

        /**
         * Upgrades (0.5.0, Andrzej: "Upgrades are permanent", built at once, no slots, the cost in the Build button's
         * tooltip): what the home has, then what it can get.
         */
        private void buildUpgradesTab(Property p, float rx, float y0) {
            float cw = contentWidth(rightW());
            float col = (cw - 16f) / 2f;
            float lx = rx, gx = rx + col + 16f;

            float y = y0;
            title("Upgrades", lx, y, col);
            tip(lx, y, col, 26f, "Upgrades", "Upgrades are permanent.");
            y += 30f;
            boolean any = false;
            for (landlordsector.Installed i : p.upgrades()) {
                if (i.furniture) continue;
                any = true;
                if (y > height - 40f) break;
                upgradeName(p, i.def(), i.name(), Boolean.TRUE, lx, y + 5f, col - 110f);
                button("remove:" + p.id + ":" + p.upgrades().indexOf(i), "Remove", lx + col - 100f, y, 100f, 26f,
                        true);
                y += 30f;
            }
            if (!any) text("None yet.", Misc.getGrayColor(), lx, y, col);

            y = y0;
            title("Build", gx, y, col);
            y += 30f;
            int hidden = 0;
            for (landlordsector.data.Upgrades.Def d : landlordsector.data.Upgrades.of(
                    landlordsector.data.Upgrades.Kind.RENOVATION)) {
                if (p.has(d.id) || !landlordsector.data.Upgrades.fits(d, p)) {
                    continue;
                }
                // 1.0.1 (Andrzej: "just hide them conditionally from the upgrades panel"): no heated floors on a
                // hot world.
                if (landlordsector.PropertyStats.noUse(d, p.market(), p.features(false))) continue;
                if (y > height - 40f) {
                    hidden++;
                    continue;
                }
                float cost = Actions.renovationCost(p, d);
                String no = Actions.cannotBuild(p, d);
                upgradeName(p, d, d.name, null, gx, y + 5f, col - 190f);
                button("build:" + p.id + ":" + d.id, "Build for " + Misc.getDGSCredits(cost), gx + col - 180f, y, 180f,
                        26f, no == null);
                String costLine = "Costs " + Misc.getDGSCredits(d.minCost) + " plus " + Math.round(d.cost * 100f)
                        + "% of the home's value.";
                if (no != null) tip(gx + col - 180f, y, 180f, 26f, d.name, costLine, no);
                else tip(gx + col - 180f, y, 180f, 26f, d.name, costLine);
                y += 30f;
            }
            if (hidden > 0) text("And " + hidden + " more that do not fit on the screen.", Misc.getGrayColor(), gx, y, col);
        }

        /**
         * Services (0.6.0, Andrzej: "Continuous payments for some boosts", their own panel): every service that fits
         * the home, hired or not, with its monthly price and a Hire / Cancel button.
         */
        private void buildServicesTab(Property p, float rx, float y0) {
            float cw = contentWidth(rightW());
            float y = y0;
            title("Services", rx, y, cw);
            tip(rx, y, cw, 26f, "Services", "Paid at the end of every month while hired, as a share of the home's Normal"
                    + " rent, also while it stands empty. Cancel at any time.");
            y += 30f;
            float total = 0f;
            for (String id : p.services()) {
                landlordsector.data.Services.Def d = landlordsector.data.Services.get(id);
                if (d != null) total += Actions.servicePrice(p, d);
            }
            text(p.services().isEmpty() ? "No services hired." : "Hired services cost " + Misc.getDGSCredits(total)
                    + " a month.", Misc.getGrayColor(), rx, y, cw);
            y += 28f;
            for (landlordsector.data.Services.Def d : landlordsector.data.Services.all()) {
                if (!landlordsector.data.Services.fits(d, p.tier().index, p.onStation())) continue;
                if (y > height - 40f) break;
                boolean on = p.hasService(d.id);
                float price = Actions.servicePrice(p, d);
                text(d.name, traitColor(on ? Boolean.TRUE : null), rx, y + 5f, cw - 420f);
                tipColored(rx, y + 5f, Math.min(cw - 420f, 260f), 18f, d.name, landlordsector.ui.Tips.service(d));
                text(Misc.getDGSCredits(price) + " a month", Misc.getGrayColor(), rx + cw - 400f, y + 5f, 180f);
                Btn b = button("service:" + p.id + ":" + d.id, on ? "Cancel" : "Hire", rx + cw - 200f, y, 200f, 26f,
                        true);
                b.selected = on;
                y += 30f;
            }
        }

        /** An upgrade's name with its tooltip. good: green (true) or plain (null). */
        private void upgradeName(landlordsector.data.Upgrades.Def d, String shown, Boolean good, float x, float y,
                float w) {
            upgradeName(null, d, shown, good, x, y, w);
        }

        /** The same, saying when it does nothing in this home (0.6.0). */
        private void upgradeName(Property p, landlordsector.data.Upgrades.Def d, String shown, Boolean good, float x,
                float y, float w) {
            List<String[]> useless = p != null && d != null ? PropertyStats.uselessHere(p, d)
                    : new ArrayList<String[]>();
            text(shown, useless.isEmpty() ? traitColor(good) : Misc.getGrayColor(), x, y, w);
            if (d == null) return;
            List<String[]> lines = new ArrayList<>(landlordsector.ui.Tips.upgrade(d));
            lines.addAll(useless);
            tipColored(x, y, Math.min(w, 260f), 18f, d.name, lines);
        }

        private void poolRow(Property p, Tenant a, float x, float y, float w) {
            box(x, y, w, 66f);
            portrait(a.portrait, x + 6f, y + 6f, 54f);
            float tx = x + 68f;
            float hw = w - 80f - 180f;
            rowTraits(p, a, y, tx, hw);
            button("movein:" + p.id + ":" + a.id, "Move in", x + w - 8f - 160f, y + 18f, 160f, 28f,
                    Actions.refusal(p, a) == null);
        }

        /**
         * LLS-31: an applicant row's text and traits. With every icon in, name and happiness on the left and the trait
         * icons in a column of their own; otherwise the 1.x layout with the names on the middle line.
         */
        private void rowTraits(Property p, Tenant a, float y, float tx, float hw) {
            List<Object[]> items = tenantTraits(a);
            boolean icons = tenantIconsReady();
            for (Object[] it : items) icons &= landlordsector.Art.has((String) it[4]);
            if (!icons || hw < 470f) {
                headLine(a, tx, y + 4f, hw);
                coloredRow(items, tx, y + 22f, hw);
                happinessThere(p, a, tx, y + 42f);
                return;
            }
            float col = 370f;
            headLine(a, tx, y + 8f, col - 10f);
            happinessThere(p, a, tx, y + 36f);
            traitRow(items, tx + col, y + 6f, 50f, hw - col);
        }

        /** "Name - Faction   Wealth: [B]" with the wealth tooltip. */
        private void headLine(Tenant a, float tx, float y, float hw) {
            String head = nameAndFaction(a);
            com.fs.starfarer.api.ui.LabelAPI nl = text(head, Misc.getHighlightColor(), tx, y, hw);
            factionColored(nl, a);
            float nw = Math.min(hw, nl.computeTextWidth(head) + 4f);
            String letter = TenantRules.wealthLetter(a.wealth);
            String wl = PropertyStats.graded("Wealth", letter);
            com.fs.starfarer.api.ui.LabelAPI w = text(wl, Misc.getGrayColor(), tx + nw + 14f, y,
                    Math.max(40f, hw - nw - 14f));
            w.setHighlight("[" + letter + "]");
            w.setHighlightColors(Misc.getHighlightColor());
            tip(tx + nw + 14f, y, 100f, 18f, wl, landlordsector.ui.Tips.wealth(a.wealth, a.homeShift()));
        }

        /** "Happiness there 56" or why they won't move in, with the happiness tooltip. */
        private void happinessThere(Property p, Tenant a, float tx, float y) {
            String no = Actions.refusal(p, a);
            PropertyStats st = PropertyStats.withTenant(p, a);
            if (no != null) {
                text(no, traitColor(Boolean.FALSE), tx, y, 360f);
            } else {
                float h = st.happiness;
                text("Happiness there " + Math.round(h),
                        traitColor(h >= 50f ? Boolean.TRUE : (h < 25f ? Boolean.FALSE : null)), tx, y, 220f);
            }
            tipColored(tx, y, 220f, 18f, "Happiness there: " + Math.round(st.happiness),
                    visibleLines(a, st.happinessLines));
        }

        private void applicantRow(Property p, Tenant a, float x, float y, float w, float fee) {
            box(x, y, w, 66f);
            portrait(a.portrait, x + 6f, y + 6f, 54f);
            float tx = x + 68f;
            float hw = w - 80f - 330f;
            rowTraits(p, a, y, tx, hw);
            String no = Actions.refusal(p, a);
            // 8 pixels from the card's right edge (0.3.8: Turn away touched it).
            float bx = x + w - 8f - 330f;
            button("screen:" + p.id + ":" + a.id, a.screened ? "Screened" : "Screen for " + Misc.getDGSCredits(fee),
                    bx, y + 18f, 150f, 28f, !a.screened && Actions.credits() >= fee);
            tip(bx, y + 18f, 150f, 28f, "Screen", "Shows all of this applicant's traits.");
            button("accept:" + p.id + ":" + a.id, "Accept", bx + 156f, y + 18f, 84f, 28f, no == null);
            button("reject:" + p.id + ":" + a.id, "Turn away", bx + 246f, y + 18f, 84f, 28f, true);
        }

        // ---- Tenant pool ----

        private void buildPool() {
            List<Tenant> pool = Portfolio.get().tenantPool();
            if (pool.isEmpty()) {
                text("Nobody waits in your tenant pool. Headhunters bring tenants here.", 10f, TOP + 10f,
                        width - 20f);
                return;
            }
            Tenant chosen = findPool(selectedPool);
            if (chosen == null) chosen = pool.get(0);
            selectedPool = chosen.id;
            int[] range = pageRange(pool.size());
            for (int i = range[0]; i < range[1]; i++) {
                Tenant t = pool.get(i);
                float y = rowY(i, range[0]);
                area("pool:" + t.id, 8f, y, LIST_W, ROW_H, t == chosen);
                String wants = PropertyStats.graded("Wealth", TenantRules.wealthLetter(t.wealth)) + ", wants "
                        + PropertyStats.article(PropertyStats.desiredTier(t.wealth, t.homeShift()).toLowerCase());
                com.fs.starfarer.api.ui.LabelAPI nl = text(nameAndFaction(t), Misc.getHighlightColor(), 18f, y + 5f,
                        LIST_W - 20f);
                boolean tooLong = nl.computeTextWidth(nameAndFaction(t)) > LIST_W - 24f;
                if (tooLong) {
                    // Too long for one line: the faction moves down next to the wealth.
                    nl.setText(t.name);
                    wants = Tenants.factionName(t.factionId) + " - " + wants;
                } else {
                    factionColored(nl, t);
                }
                com.fs.starfarer.api.ui.LabelAPI wl = text(wants, Misc.getGrayColor(), 18f, y + 25f, LIST_W - 20f);
                if (tooLong) factionColored(wl, t);
            }
            float rx = rightX();
            float cw = contentWidth(rightW());
            float y = tenantCard(chosen, null, rx, TOP, cw);
            button("dismiss:" + chosen.id, "Dismiss", rx + cw - 150f, TOP, 150f, 28f, true);
            text("Move into", Misc.getGrayColor(), rx, y + 4f, cw);
            y += 28f;
            List<Property> empty = new ArrayList<>();
            for (Property p : Portfolio.get().properties()) {
                if (p.tenant == null && !p.condemned && !p.playerHome && p.market() != null) empty.add(p);
            }
            if (empty.isEmpty()) {
                text("You have no empty homes.", Misc.getGrayColor(), rx, y, cw);
                return;
            }
            final Tenant who = chosen;
            // Homes they would take first, the happiest on top.
            empty.sort((a, b) -> {
                boolean fa = Actions.refusal(a, who) == null, fb = Actions.refusal(b, who) == null;
                if (fa != fb) return fa ? -1 : 1;
                return Float.compare(PropertyStats.withTenant(b, who).happiness,
                        PropertyStats.withTenant(a, who).happiness);
            });
            for (Property p : empty) {
                if (y > height - 40f) break;
                String no = Actions.refusal(p, chosen);
                text(p.displayName() + ", " + p.tier().name.toLowerCase(), rx, y + 5f, cw - 440f);
                PropertyStats pst = PropertyStats.withTenant(p, chosen);
                if (no != null) {
                    text(no, traitColor(Boolean.FALSE), rx + cw - 430f, y + 5f, 270f);
                } else {
                    float h = pst.happiness;
                    text("Happiness " + Math.round(h),
                            traitColor(h >= 50f ? Boolean.TRUE : (h < 25f ? Boolean.FALSE : null)),
                            rx + cw - 430f, y + 5f, 270f);
                }
                tipColored(rx + cw - 430f, y + 5f, 270f, 18f, "Happiness there: " + Math.round(pst.happiness),
                        visibleLines(chosen, pst.happinessLines));
                button("movein:" + p.id + ":" + chosen.id, "Move in", rx + cw - 150f, y, 150f, 28f, no == null);
                y += 34f;
            }
        }

        // ---- Finders ----

        /**
         * 2.5.0 (the author's mock: "I want headhunters to display here like tenants do, with their own cards and tooltips
         * for what they do. Some greyed out if not contacted yet"): every headhunter in this game as a card with a
         * portrait, the hired ones first. One you have not hired is gray, and where to find them is in the tooltip of its
         * button: you hire them only by talking to them on their world.
         */
        private void buildFinders() {
            List<FinderDefs.Def> list = new ArrayList<>();
            for (FinderDefs.Def d : FinderDefs.all()) {
                Finders.State s = Finders.byFlag(d.id);
                if ((s != null && s.hired) || Finders.homeMarket(d) != null) list.add(d);
            }
            if (list.isEmpty()) {
                text("There are no headhunters in this sector.", Misc.getGrayColor(), 10f, TOP + 10f, width - 20f);
                return;
            }
            list.sort((a, b) -> Boolean.compare(!hiredFinder(a), !hiredFinder(b)));
            float w = Math.min(width - 16f, 920f);
            int perPage = Math.max(1, (int) ((height - TOP - 44f) / (FINDER_H + 6f)));
            int pages = Math.max(1, (list.size() + perPage - 1) / perPage);
            page = Math.max(0, Math.min(page, pages - 1));
            if (pages > 1) {
                float fy = height - 36f;
                button("prev", "<", 8f, fy, 40f, 28f, page > 0);
                label("Page " + (page + 1) + " of " + pages, Misc.getTextColor(), 52f, fy, LIST_W - 88f, 28f,
                        Alignment.MID, Fonts.DEFAULT_SMALL);
                button("next", ">", 8f + LIST_W - 40f, fy, 40f, 28f, page < pages - 1);
            }
            int first = page * perPage, last = Math.min(list.size(), first + perPage);
            for (int i = first; i < last; i++) finderCard(list.get(i), 8f, TOP + (i - first) * (FINDER_H + 6f), w);
        }

        private static final float FINDER_H = 66f;

        private boolean hiredFinder(FinderDefs.Def d) {
            Finders.State s = Finders.byFlag(d.id);
            return s != null && s.hired;
        }

        /** One headhunter's card: portrait, name and world, what they find, likely traits, and Search or where to hire. */
        private void finderCard(FinderDefs.Def d, float x, float y, float w) {
            Finders.State s = Finders.byFlag(d.id);
            boolean hired = s != null && s.hired;
            box(x, y, w, FINDER_H);
            portrait(s != null && s.person != null ? s.person.getPortraitSprite() : null, x + 6f, y + 6f, 54f);
            float tx = x + 68f, bw = 220f, hw = w - 80f - bw;
            com.fs.starfarer.api.campaign.econ.MarketAPI home = Finders.homeMarket(d);
            String head = d.name() + (home != null ? " - " + home.getName() : "");
            com.fs.starfarer.api.ui.LabelAPI nl = text(head, hired ? Misc.getHighlightColor() : Misc.getGrayColor(), tx,
                    y + 4f, hw);
            float nw = Math.min(hw, nl.computeTextWidth(head) + 4f);
            String letter = TenantRules.wealthLetter(landlordsector.data.TenantTraits.baseWealth(d.profile) + d.wealthShift);
            String wl = PropertyStats.graded("Wealth", letter);
            com.fs.starfarer.api.ui.LabelAPI wlab = text(wl, Misc.getGrayColor(), tx + nw + 14f, y + 4f,
                    Math.max(40f, hw - nw - 14f));
            if (hired) {
                wlab.setHighlight("[" + letter + "]");
                wlab.setHighlightColors(Misc.getHighlightColor());
            }
            text(d.perk, hired ? Misc.getTextColor() : Misc.getGrayColor(), tx, y + 23f, hw);
            tipColored(tx, y + 4f, hw, 38f, d.name(), landlordsector.ui.Tips.headhunter(d));
            // The traits they bring more often, as icons (names until every icon is in).
            List<Object[]> traits = new ArrayList<>();
            for (String id : d.traitBoost.keySet()) {
                landlordsector.data.TenantTraits.Def t = landlordsector.data.TenantTraits.get(id);
                if (t != null) traits.add(new Object[] {t.name, t.good, t.name, landlordsector.ui.Tips.tenantTrait(t),
                        traitIcon(t.id)});
            }
            if (tenantIconsReady()) traitRow(traits, tx, y + 43f, 18f, hw);
            else coloredRow(traits, tx, y + 44f, hw);
            float bx = x + w - 8f - bw;
            if (!hired) {
                button("hirefinder:" + d.id, "Hire on " + (home != null ? home.getName() : "their world"), bx, y + 8f,
                        bw, 28f, false);
                tip(bx, y + 8f, bw, 28f, d.name(), "Talk to " + d.name() + " in the comm directory of "
                        + (home != null ? home.getName() : "their world") + " to hire them for "
                        + Misc.getDGSCredits(d.hire) + ".");
            } else if (s.searching) {
                int days = Math.max(1, Math.round(s.daysLeft()));
                button("search:" + s.id, "Searching: " + days + (days == 1 ? " day left" : " days left"), bx, y + 8f,
                        bw, 28f, false);
            } else {
                button("search:" + s.id, "Search for " + Misc.getDGSCredits(d.search), bx, y + 8f, bw, 28f,
                        Actions.credits() >= d.search);
            }
            text(d.tenants + " tenants in " + Math.round(d.days) + " days", Misc.getGrayColor(), bx, y + 42f, bw);
        }

        // ---- Actions ----

        @Override
        protected void onAction(Object action) {
            String a = String.valueOf(action);
            String[] parts = a.split(":");
            String verb = parts[0];
            String keepPending = null;
            switch (verb) {
                case "mode":
                    mode = Mode.valueOf(parts[1]);
                    page = 0;
                    message = "";
                    break;
                case "sub":
                    sub = Sub.valueOf(parts[1]);
                    message = "";
                    break;
                case "prev":
                    page--;
                    break;
                case "next":
                    page++;
                    break;
                case "home":
                    selectedHome = parts[1];
                    message = "";
                    break;
                case "familypage":
                    if (!FamilyPage.open(parts[1])) {
                        note("If the Family page didn't open, its tab is at the top of the Manage screen.");
                    }
                    break;
                case "pool":
                    selectedPool = parts[1];
                    message = "";
                    break;
                case "finder":
                    selectedFinder = parts[1];
                    message = "";
                    break;
                case "search": {
                    String no = Finders.startSearch(Finders.byFlag(parts[1]));
                    if (no == null) good("The search has started.");
                    else bad(no);
                    break;
                }
                case "dismiss": {
                    Tenant t = findPool(parts[1]);
                    if (t != null) {
                        Portfolio.get().tenantPool().remove(t);
                        good("Dismissed " + t.name + ".");
                    }
                    selectedPool = null;
                    break;
                }
                case "movein": {
                    Property p = findHome(parts[1]);
                    Tenant t = findPool(parts[2]);
                    if (p != null && t != null) result(Actions.moveIn(p, t));
                    selectedPool = null;
                    break;
                }
                default:
                    keepPending = homeAction(verb, parts);
            }
            pendingSell = keepPending;
            rebuild();
        }

        /** Actions on one home. Returns the home id when a sale waits for its second click. */
        private String homeAction(String verb, String[] parts) {
            if (parts.length < 2) return null;
            Property pr = findHome(parts[1]);
            if (pr == null) return null;
            Tenant applicant = parts.length > 2 ? findApplicant(pr, parts[2]) : null;
            switch (verb) {
                case "nickname":
                    if (pr.tenant != null) {
                        message = "";
                        startTyping("nick:" + pr.id, pr.tenant.hasNickname() ? pr.tenant.name : "");
                    }
                    break;
                case "lower":
                    note(Actions.setRent(pr, pr.askingRent().lower()));
                    break;
                case "higher":
                    note(Actions.setRent(pr, pr.askingRent().higher()));
                    break;
                case "lease":
                    Actions.cycleLease(pr);
                    message = "";
                    break;
                case "answer":
                    if (parts.length > 2) {
                        try {
                            String what = landlordsector.Choices.answer(pr, Integer.parseInt(parts[2]),
                                    landlordsector.Choices.PLAYER, new java.util.Random());
                            message = what;
                            messageColor = Misc.getHighlightColor();
                        } catch (NumberFormatException ignored) {
                        }
                    }
                    break;
                case "repair":
                    result(Actions.repair(pr));
                    break;
                // 2.0.0: homes up for sale to the colony's families.
                case "pricedown":
                    landlordsector.Builds.stepPrice(pr, -1);
                    message = "";
                    break;
                case "priceup":
                    landlordsector.Builds.stepPrice(pr, 1);
                    message = "";
                    break;
                case "forsale":
                    saleResult(landlordsector.Builds.cannotPutUp(pr), landlordsector.Builds.putUpForSale(pr));
                    break;
                case "keep":
                    saleResult(landlordsector.Builds.cannotKeep(pr), landlordsector.Builds.keep(pr));
                    break;
                case "payoff":
                    result(Actions.payOff(pr));
                    break;
                case "sellfurnished":
                    if (("furnished:" + pr.id).equals(pendingSell)) {
                        result(Actions.sell(pr, true));
                        selectedHome = null;
                    } else {
                        message = "Click again to sell " + pr.displayName() + " with its furniture.";
                        messageColor = Misc.getHighlightColor();
                        return "furnished:" + pr.id;
                    }
                    break;
                case "build": {
                    landlordsector.data.Upgrades.Def d = landlordsector.data.Upgrades.get(parts[2]);
                    if (d != null) result(Actions.build(pr, d));
                    break;
                }
                case "remove":
                    result(Actions.remove(pr, installedAt(pr, parts[2])));
                    break;
                case "sell":
                    if (pr.id.equals(pendingSell)) {
                        result(Actions.sell(pr));
                        selectedHome = null;
                    } else {
                        message = "Click again to sell " + pr.displayName() + ". The price takes off a broker fee.";
                        messageColor = Misc.getHighlightColor();
                        return pr.id;
                    }
                    break;
                case "advertise":
                    Actions.toggleAdvertising(pr);
                    message = "";
                    break;
                case "screening":
                    Actions.toggleScreening(pr);
                    message = "";
                    break;
                case "service":
                    if (parts.length > 2) result(Actions.toggleService(pr, parts[2]));
                    break;
                case "screen":
                    if (applicant != null) result(Actions.screen(pr, applicant));
                    break;
                case "accept":
                    if (applicant != null) result(Actions.moveIn(pr, applicant));
                    break;
                case "reject":
                    if (applicant != null) result(Actions.reject(pr, applicant));
                    break;
                case "evict":
                    result(Actions.evict(pr));
                    break;
                case "declare":
                    result(landlordsector.Family.declareHome(pr));
                    sub = Sub.TENANT;
                    break;
                default:
                    break;
            }
            return null;
        }

        /** A put-up-for-sale or keep: {@code no} is why it could not (worked out before the action ran). */
        private void saleResult(String no, String said) {
            if (no != null) bad(no);
            else good(said);
        }

        private void note(String text) {
            message = text == null ? "" : text;
            messageColor = Misc.getHighlightColor();
        }

        private void result(String text) {
            boolean ok = text.startsWith("Sold") || text.startsWith("Repaired") || text.startsWith("Rebuilt")
                    || text.startsWith("Screened") || text.contains(" moved into ") || text.startsWith("Turned")
                    || text.startsWith("Evicted") || text.startsWith("Placed") || text.startsWith("Took back")
                    || text.startsWith("Built") || text.startsWith("Removed") || text.startsWith("Hired")
                    || text.startsWith("Cancelled") || text.startsWith("You moved") || text.contains(" is now your ");
            if (ok) good(text);
            else bad(text);
        }

        private void good(String text) {
            message = text;
            messageColor = Misc.getPositiveHighlightColor();
        }

        private void bad(String text) {
            message = text;
            messageColor = Misc.getNegativeHighlightColor();
        }
    }

    private static Property findHome(String id) {
        if (id == null) return null;
        for (Property pr : Portfolio.get().properties()) if (pr.id.equals(id)) return pr;
        return null;
    }

    private static Tenant findPool(String id) {
        if (id == null) return null;
        for (Tenant t : Portfolio.get().tenantPool()) if (t.id.equals(id)) return t;
        return null;
    }

    private static landlordsector.Installed installedAt(Property p, String index) {
        try {
            int i = Integer.parseInt(index);
            return i >= 0 && i < p.upgrades().size() ? p.upgrades().get(i) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Tenant findApplicant(Property p, String id) {
        for (Tenant t : p.applicants()) if (t.id.equals(id)) return t;
        return null;
    }
}
