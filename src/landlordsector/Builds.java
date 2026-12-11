package landlordsector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;
import com.fs.starfarer.api.util.Misc;

import landlordsector.data.BuildTable;
import landlordsector.data.BuilderDefs;
import landlordsector.data.Environment;
import landlordsector.data.HouseTraits;
import landlordsector.data.Upgrades;

/**
 * 2.0.0 construction (author, 2026-12-11: "now it's time to become a construction simulator as well"). On your own
 * colonies the property agent sells nothing: you plan homes on the Construction page of the Manage screen and your
 * build crews build them one at a time. A finished home is up for sale to the colony's families, who buy by its
 * Desirability and the price you ask, or you keep it to rent out. Each of the strings returned is shown to the player.
 */
public final class Builds {

    private Builds() {
    }

    // ---- Colonies ----

    /** True on a colony of yours that can have homes (size 3 and up). */
    public static boolean canBuildOn(MarketAPI m) {
        return m != null && MarketRules.isOwn(m) && MarketRules.isEligible(m);
    }

    /** Your colonies that can have homes, by name. */
    public static List<MarketAPI> colonies() {
        List<MarketAPI> out = new ArrayList<>();
        for (MarketAPI m : Global.getSector().getEconomy().getMarketsCopy()) if (canBuildOn(m)) out.add(m);
        out.sort((a, b) -> String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(b.getName())));
        return out;
    }

    public static int room(MarketAPI m) {
        return BuildTable.room(m.getSize());
    }

    /** Homes NPC families own here (bought from you, or from the free sales before 2.0.0). */
    public static int npcHomes(MarketAPI m) {
        List<Float> l = Portfolio.get().npcHomes().get(m.getId());
        return l == null ? 0 : l.size();
    }

    /** Your homes here up for sale. */
    public static List<Property> forSale(MarketAPI m) {
        List<Property> out = new ArrayList<>();
        for (Property p : Portfolio.get().properties()) if (p.forSale && m.getId().equals(p.marketId)) out.add(p);
        return out;
    }

    /** Your homes here that someone lives in (a tenant, you, your family). */
    public static int lived(MarketAPI m) {
        int n = 0;
        for (Property p : Portfolio.get().properties()) {
            if (!p.forSale && m.getId().equals(p.marketId) && (p.tenant != null || p.playerHome)) n++;
        }
        return n;
    }

    /** Homes ordered here and not finished. */
    public static int queued(MarketAPI m) {
        int n = 0;
        for (Order o : Portfolio.get().construction().orders()) if (m.getId().equals(o.marketId)) n++;
        return n;
    }

    /** Every home here: the families', yours, and those being built. */
    public static int homesOn(MarketAPI m) {
        return npcHomes(m) + Portfolio.get().countAt(m.getId()) + queued(m);
    }

    public static int families(MarketAPI m) {
        return Portfolio.get().construction().families(m.getId());
    }

    /** Families who would still need a home if every one here were taken: the room left for families. */
    public static int familyTarget(MarketAPI m) {
        return Math.max(0, room(m) - npcHomes(m) - lived(m));
    }

    /** Growth from housing on this colony (the author: a shortage lowers it, homes to spare raise it). */
    public static float growth(MarketAPI m) {
        if (!canBuildOn(m)) return 0f;
        return BuildTable.growth(forSale(m).size(), families(m), room(m), m.getSize(), Settings.housingShortage());
    }

    // ---- What a home costs and takes ----

    /** One home being planned on the Construction page. */
    public static final class Plan {
        public String tierId = "studio";
        public String neighbor = Environment.NOTHING;
        public String finish = "basic";
        public String salePrice = "fair";
        public int crew;
        public final List<String> upgrades = new ArrayList<>();
        public final List<String> furniture = new ArrayList<>();
    }

    /** The middle of the size's price range (tiers.json): every home you build starts from it. */
    public static float basePrice(Tier t) {
        return (t.min + t.max) * 0.5f;
    }

    /**
     * The home as planned, not in your portfolio: for the stat sheet, its value and Desirability. It has no house
     * traits yet (they roll when it is finished).
     */
    public static Property preview(MarketAPI m, Plan plan) {
        Property p = new Property();
        p.id = "lls_plan";
        p.marketId = m.getId();
        p.marketName = m.getName();
        Tier t = TierTable.get(plan.tierId);
        if (t == null) t = TierTable.all().get(0);
        p.tierId = t.id;
        Climate c = Climate.of(m);
        p.climateId = c.id;
        p.artPath = Art.pick(t.id, PlanetType.of(m), new Random((m.getId() + t.id).hashCode()));
        p.basePrice = basePrice(t);
        p.traits = new ArrayList<>();
        p.neighbor = plan.neighbor;
        for (String id : plan.upgrades) {
            Installed i = Installed.done(id);
            i.paid = RuleHooks.renovationPaid();
            p.upgrades().add(i);
        }
        for (String id : plan.furniture) {
            Installed i = Installed.done(id);
            i.furniture = true;
            p.upgrades().add(i);
        }
        p.forSale = true;
        p.built = true;
        p.salePrice = plan.salePrice;
        p.name = t.name;
        return p;
    }

    /** Markets hostile to you within hostileRange light years of this colony. */
    public static int hostilesNear(MarketAPI m) {
        int n = 0;
        try {
            for (MarketAPI o : Global.getSector().getEconomy().getMarketsCopy()) {
                if (o == m || o.isHidden() || !o.isInEconomy() || o.getFaction() == null) continue;
                if (!o.getFaction().isHostileTo(Factions.PLAYER)) continue;
                float ly = Misc.getDistanceLY(m.getLocationInHyperspace(), o.getLocationInHyperspace());
                if (ly <= BuildTable.hostileRange) n++;
            }
        } catch (Throwable ignored) {
            // A stand-in market without a place in hyperspace: nobody nearby.
        }
        return n;
    }

    /** The price of a planned home and what makes it up, for the tooltip. */
    public static final class Cost {
        public float home, upgrades, total;
        public final List<String[]> lines = new ArrayList<>();
    }

    public static Cost cost(MarketAPI m, Plan plan) {
        Cost c = new Cost();
        Tier t = TierTable.get(plan.tierId);
        if (t == null) t = TierTable.all().get(0);
        BuilderDefs.Def company = BuilderDefs.get(Portfolio.get().construction().companyOf(plan.crew));
        if (company == null) company = BuilderDefs.local();
        BuildTable.Option finish = BuildTable.finish(plan.finish);
        float base = basePrice(t) * BuildTable.buildShare;
        c.lines.add(new String[] {t.name + ": " + Misc.getDGSCredits(base), null});
        float hazard = BuildTable.hazardMult(m.getHazardValue());
        factor(c, "Hazard " + Math.round(m.getHazardValue() * 100f) + "%", hazard);
        int hostiles = hostilesNear(m);
        float hostile = BuildTable.hostileMult(hostiles);
        factor(c, hostiles + (hostiles == 1 ? " hostile market" : " hostile markets") + " within "
                + Math.round(BuildTable.hostileRange) + " light years", hostile);
        float land = Surroundings.neighbor(m, plan.neighbor).price;
        factor(c, "Land: " + Surroundings.nextTo(m, plan.neighbor), land);
        factor(c, finish.name + " finish", finish.mult);
        factor(c, company.name, company.cost);
        float rules = RuleHooks.buildCostMult();
        factor(c, "Rules", rules);
        c.home = base * hazard * hostile * land * finish.mult * company.cost * rules;
        Property preview = preview(m, plan);
        float value = preview.valueBeforeUpgrades(false);
        for (String id : plan.upgrades) {
            Upgrades.Def d = Upgrades.get(id);
            if (d == null) continue;
            float u = Upgrades.renovationCost(d, value) * BuildTable.upgradeShare * RuleHooks.renovationMult();
            c.upgrades += u;
            c.lines.add(new String[] {d.name + ": +" + Misc.getDGSCredits(u), null});
        }
        c.total = c.home + c.upgrades;
        c.lines.add(new String[] {"Upgrades built with the home cost " + Math.round(BuildTable.upgradeShare * 100f)
                + "% of their usual price.", null});
        return c;
    }

    private static void factor(Cost c, String name, float mult) {
        if (Math.abs(mult - 1f) < 0.005f) return;
        String x = "x" + PropertyStats.two(mult);
        c.lines.add(new String[] {name + ": " + x, null, x, mult > 1f ? "-" : "+"});
    }

    /** Days of work a home of this size needs, before speed. */
    public static float work(String tierId) {
        return BuildTable.days(tierId) * Math.max(0.05f, RuleHooks.buildTimeMult());
    }

    /** Days of work done a day on this colony by this company: the colony's industries and the company's speed. */
    public static float speed(MarketAPI m, String companyId) {
        BuilderDefs.Def d = BuilderDefs.get(companyId);
        float s = d != null ? d.speed : 1f;
        return (1f + BuildTable.speedBonus(Surroundings.buildings(m))) * s;
    }

    /** What speeds the work up on this colony, for the tooltip. */
    public static List<String[]> speedLines(MarketAPI m, String companyId) {
        List<String[]> out = new ArrayList<>();
        float total = 0f;
        for (Map.Entry<String, Collection<String>> e : Surroundings.buildings(m).entrySet()) {
            float v = BuildTable.buildingSpeed(e.getKey(), e.getValue());
            if (v <= 0f) continue;
            total += v;
            String num = "+" + Math.round(v * 100f) + "%";
            out.add(new String[] {industryName(m, e.getKey()) + ": " + num, null, num, "+"});
        }
        if (total > BuildTable.speedMax) {
            out.add(new String[] {"Industries speed it up by " + Math.round(BuildTable.speedMax * 100f) + "% at most.",
                    null});
        }
        BuilderDefs.Def d = BuilderDefs.get(companyId);
        if (d != null && Math.abs(d.speed - 1f) > 0.005f) {
            String x = "x" + PropertyStats.two(d.speed);
            out.add(new String[] {d.name + ": " + x, null, x, d.speed > 1f ? "+" : "-"});
        }
        if (out.isEmpty()) out.add(new String[] {"Mining, Refining and the industries speed up building.", null});
        return out;
    }

    private static String industryName(MarketAPI m, String id) {
        try {
            com.fs.starfarer.api.campaign.econ.Industry ind = m.getIndustry(id);
            if (ind != null && ind.getCurrentName() != null) return ind.getCurrentName();
        } catch (Throwable ignored) {
            // A stand-in market.
        }
        return id;
    }

    /** The buildings a planned home can go next to: "none" (a residential area) first, then the colony's. */
    public static List<String> neighbors(MarketAPI m) {
        List<String> out = new ArrayList<>();
        out.add(Environment.NOTHING);
        for (Map.Entry<String, Collection<String>> e : Surroundings.buildings(m).entrySet()) {
            if (Environment.pickable(e.getKey(), e.getValue())) out.add(e.getKey());
        }
        return out;
    }

    /** Upgrades a home of this size can be built with (not the ones only for your own home, not one-time jobs). */
    public static List<Upgrades.Def> upgradeChoices(MarketAPI m, Tier t) {
        List<Upgrades.Def> out = new ArrayList<>();
        boolean station = Climate.of(m) == Climate.STATION;
        for (Upgrades.Def d : Upgrades.of(Upgrades.Kind.RENOVATION)) {
            if (d.homeOnly || d.oneTime || !d.needs.isEmpty()) continue;
            if (!Upgrades.fits(d, t.index, station, new ArrayList<>())) continue;
            out.add(d);
        }
        return out;
    }

    /** 2.1.1: true when this upgrade would do nothing in a new home on this colony (PropertyStats.noUse). */
    public static boolean useless(MarketAPI m, Upgrades.Def d) {
        return PropertyStats.noUse(d, m, new ArrayList<>());
    }

    // ---- Ordering ----

    /** Null when this home can be ordered now, or the reason it cannot. */
    public static String cannotOrder(MarketAPI m, Plan plan) {
        if (!canBuildOn(m)) return "You can only build on your own colonies, size 3 and up.";
        Tier t = TierTable.get(plan.tierId);
        if (t == null) return "Pick a size.";
        if (m.getSize() < t.minSize) {
            return "A size " + m.getSize() + " colony is too small for " + PropertyStats.article(t.name.toLowerCase())
                    + ". It needs size " + t.minSize + ".";
        }
        int roomHere = room(m);
        if (homesOn(m) >= roomHere) {
            return "No room left: a size " + m.getSize() + " colony has room for " + roomHere
                    + (roomHere == 1 ? " home." : " homes.");
        }
        Construction c = Portfolio.get().construction();
        if (plan.crew < 0 || plan.crew >= c.crews) return "Pick a crew.";
        Property preview = preview(m, plan);
        List<String> chosen = new ArrayList<>();
        for (String id : plan.upgrades) {
            Upgrades.Def d = Upgrades.get(id);
            if (d == null) return "An upgrade is missing.";
            String clash = Upgrades.clash(d, chosen);
            if (clash != null) {
                Upgrades.Def o = Upgrades.get(clash);
                return d.name + " does not go with " + (o != null ? o.name : clash) + ".";
            }
            // 2.1.1: as on the Upgrades tab, never pay for an upgrade that would do nothing here (cooling on a cold world).
            if (useless(m, d)) return d.name + " would do nothing on " + m.getName() + ".";
            chosen.add(id);
        }
        if (plan.furniture.size() > t.slots) {
            String a = PropertyStats.article(t.name.toLowerCase());
            return Character.toUpperCase(a.charAt(0)) + a.substring(1) + " has room for " + t.slots
                    + (t.slots == 1 ? " piece of furniture." : " pieces of furniture.");
        }
        Set<String> seen = new HashSet<>();
        for (String id : plan.furniture) {
            Upgrades.Def d = Upgrades.get(id);
            if (d == null || !d.furniture()) return "That is not furniture.";
            if (!seen.add(id)) return "A home holds one of each piece of furniture.";
            if (Portfolio.get().furnitureCount(id) <= 0) return "You have no " + d.name + " in your furniture storage.";
            if (!Upgrades.fits(d, preview)) return d.name + " does not fit " + PropertyStats.article(
                    t.name.toLowerCase()) + ".";
        }
        float cost = cost(m, plan).total;
        if (Actions.credits() < cost) return "Not enough credits: it costs " + Misc.getDGSCredits(cost) + ".";
        return null;
    }

    /** Orders the home: pays for it, takes its furniture from your storage and puts it in the crew's queue. */
    public static String order(MarketAPI m, Plan plan) {
        String no = cannotOrder(m, plan);
        if (no != null) return no;
        Construction c = Portfolio.get().construction();
        Cost cost = cost(m, plan);
        Actions.spend(cost.total);
        for (String id : plan.furniture) Portfolio.get().addFurniture(id, -1);
        Order o = new Order();
        o.id = c.newOrderId();
        o.crew = plan.crew;
        o.marketId = m.getId();
        o.marketName = m.getName();
        o.tierId = plan.tierId;
        o.neighbor = plan.neighbor;
        o.finish = plan.finish;
        o.salePrice = plan.salePrice;
        o.companyId = c.companyOf(plan.crew);
        o.upgrades().addAll(plan.upgrades);
        o.furniture().addAll(plan.furniture);
        o.cost = cost.total;
        o.upgradeCost = cost.upgrades;
        o.upgradePaid = RuleHooks.renovationPaid();
        o.work = work(plan.tierId);
        o.orderedAt = Global.getSector().getClock().getTimestamp();
        c.orders().add(o);
        try {
            Global.getSoundPlayer().playUISound("ui_upgrade_industry", 1f, 1f);
        } catch (Throwable ignored) {
        }
        int place = c.queue(plan.crew).size();
        String where = o.tier().name + " on " + m.getName();
        return "Ordered: " + where + " for " + Misc.getDGSCredits(cost.total) + ". "
                + (place == 1 ? "Crew " + (plan.crew + 1) + " starts on it at once."
                        : "It is number " + place + " in crew " + (plan.crew + 1) + "'s queue.");
    }

    /** Cancels an order: the full price back before work starts, half once it has (furniture always comes back). */
    public static String cancel(Order o) {
        Construction c = Portfolio.get().construction();
        if (o == null || !c.orders().remove(o)) return "That order is gone.";
        float back = o.started() ? o.cost * 0.5f : o.cost;
        Global.getSector().getPlayerFleet().getCargo().getCredits().add(back);
        for (String id : o.furniture()) Portfolio.get().addFurniture(id, 1);
        return "Cancelled: " + o.tier().name + " on " + o.marketName + ". " + Misc.getDGSCredits(back) + " back"
                + (o.started() ? " (half: the work had started)." : ".");
    }

    /** Days until this order is done, counting the homes before it in the crew's queue. */
    public static float daysLeft(Order target) {
        Construction c = Portfolio.get().construction();
        float days = 0f;
        for (Order o : c.queue(target.crew)) {
            MarketAPI m = Global.getSector().getEconomy().getMarket(o.marketId);
            float speed = m != null ? speed(m, o.companyId) : 1f;
            days += Math.max(0f, o.work - o.done) / Math.max(0.05f, speed);
            if (o == target) break;
        }
        return days;
    }

    // ---- Crews ----

    /** Buys another crew. */
    public static String hireCrew() {
        Construction c = Portfolio.get().construction();
        float price = BuildTable.crewPrice(c.crews);
        if (price < 0f) return "You have the most crews there are: " + c.crews + ".";
        if (Actions.credits() < price) return "Not enough credits: a new crew costs " + Misc.getDGSCredits(price) + ".";
        Actions.spend(price);
        c.crews++;
        c.crewCompany();
        return "Hired crew " + c.crews + " for " + Misc.getDGSCredits(price) + ". The local builders work it until you"
                + " pick a company.";
    }

    /** Null when this company can work this crew now, or why not. */
    public static String cannotAssign(int crew, String companyId) {
        Construction c = Portfolio.get().construction();
        if (crew < 0 || crew >= c.crews) return "No such crew.";
        BuilderDefs.Def d = BuilderDefs.get(companyId);
        if (d == null || !Builders.isHired(companyId)) return "That company does not work for you.";
        if (companyId.equals(c.companyOf(crew))) return null;
        if (!c.queue(crew).isEmpty()) return "Crew " + (crew + 1) + " is still building. Change its company when its"
                + " queue is empty.";
        if (!d.isLocal()) {
            for (int i = 0; i < c.crews; i++) {
                if (i != crew && companyId.equals(c.companyOf(i))) return d.name + " already works crew " + (i + 1) + ".";
            }
        }
        return null;
    }

    public static String assign(int crew, String companyId) {
        String no = cannotAssign(crew, companyId);
        if (no != null) return no;
        Portfolio.get().construction().crewCompany().set(crew, companyId);
        BuilderDefs.Def d = BuilderDefs.get(companyId);
        return d.name + " works crew " + (crew + 1) + " now.";
    }

    // ---- Every day ----

    /** Work on the first home in every queue; finished homes go up for sale; orders on lost colonies stop. */
    public static void daily(Random random) {
        Construction c = Portfolio.get().construction();
        Iterator<Order> it = c.orders().iterator();
        while (it.hasNext()) {
            Order o = it.next();
            MarketAPI m = Global.getSector().getEconomy().getMarket(o.marketId);
            if (canBuildOn(m)) continue;
            it.remove();
            // The author (22): the work stops and half the money comes back; it very rarely happens.
            float back = o.cost * 0.5f;
            Global.getSector().getPlayerFleet().getCargo().getCredits().add(back);
            for (String id : o.furniture()) Portfolio.get().addFurniture(id, 1);
            Notify.news("Building stopped: " + o.marketName + " is no longer your colony. " + Misc.getDGSCredits(back)
                    + " of the " + o.tier().name.toLowerCase() + "'s price came back.", "Building stopped", false);
        }
        for (int crew = 0; crew < c.crews; crew++) {
            List<Order> q = c.queue(crew);
            if (q.isEmpty()) continue;
            Order o = q.get(0);
            MarketAPI m = Global.getSector().getEconomy().getMarket(o.marketId);
            if (m == null) continue;
            o.done += speed(m, o.companyId);
            if (o.done < o.work) continue;
            c.orders().remove(o);
            Property p = finish(o, m, random);
            Notify.news("Built: " + p.displayName() + ". It is up for sale at " + BuildTable.price(p.salePrice).name
                    + ".", "Built:", true);
        }
    }

    /** The finished home: yours, up for sale, with its house traits rolled. Public for the headless check. */
    public static Property finish(Order o, MarketAPI m, Random random) {
        Tier t = o.tier();
        Climate climate = Climate.of(m);
        BuilderDefs.Def company = BuilderDefs.get(o.companyId);
        if (company == null) company = BuilderDefs.local();
        BuildTable.Option finish = BuildTable.finish(o.finish);
        Property p = new Property();
        p.id = Portfolio.get().newId();
        p.marketId = m.getId();
        p.marketName = m.getName();
        p.tierId = t.id;
        p.climateId = climate.id;
        List<String> pictures = new ArrayList<>();
        for (Property h : Portfolio.get().properties()) if (m.getId().equals(h.marketId)) pictures.add(h.artPath);
        p.artPath = Art.pick(t.id, PlanetType.of(m), random, pictures);
        p.basePrice = basePrice(t);
        p.condition = 1f;
        landlordsector.data.Worlds.Def world = landlordsector.data.Worlds.get(m.getId());
        Set<String> industries = new HashSet<>(Surroundings.buildings(m).keySet());
        float bad = finish.badTraits * company.badTraits * RuleHooks.buildFlawMult();
        p.traits = HouseTraits.rollBuilt(Tenants.conditions(m), industries, climate.id, climate == Climate.STATION,
                t.index, world != null ? world.traits : null, company.traitBoost, bad,
                finish.goodRolls + company.goodRolls, random);
        p.neighbor = o.neighbor;
        for (String id : o.upgrades()) {
            Installed i = Installed.done(id);
            // 1.17.0's rule for cheap renovations: one bought at 10% adds 10% of its value.
            i.paid = o.upgradePaid;
            p.upgrades().add(i);
        }
        for (String id : o.furniture()) {
            Installed i = Installed.done(id);
            i.furniture = true;
            p.upgrades().add(i);
        }
        p.name = landlordsector.data.Names.make(t.id, p.features(), random);
        p.paidPrice = o.cost;
        p.costsCounted = true;
        long now = Global.getSector().getClock().getTimestamp();
        p.boughtAt = now;
        p.built = true;
        p.forSale = true;
        p.listedAt = now;
        p.salePrice = o.salePrice;
        p.advertising = false;
        p.addLog("Built by " + company.name + " for " + Misc.getDGSCredits(o.cost) + ". Up for sale at "
                + BuildTable.price(p.salePrice).name + ".", true, "Built");
        Portfolio.get().properties().add(p);
        return p;
    }

    // ---- For sale or kept ----

    /** Null when this home can go up for sale to its colony's families, or why not. */
    public static String cannotPutUp(Property p) {
        if (p.forSale) return "It is already up for sale.";
        MarketAPI m = p.market();
        if (m == null) return "The colony is gone.";
        if (!canBuildOn(m)) return "Only homes on your own colonies can be sold to their families.";
        if (p.playerHome || p.partner() != null || !p.children().isEmpty()) return "You live there.";
        if (p.tenant != null) return p.tenant.name + " lives there. Wait until the home is empty.";
        if (Mortgage.has(p)) return "Pay off the mortgage first.";
        return null;
    }

    public static String putUpForSale(Property p) {
        String no = cannotPutUp(p);
        if (no != null) return no;
        p.forSale = true;
        p.advertising = false;
        p.applicants().clear();
        p.listedAt = Global.getSector().getClock().getTimestamp();
        p.addLog("Up for sale at " + BuildTable.price(p.salePrice).name + ".");
        return p.displayName() + " is up for sale. The colony's families buy by its Desirability and your price.";
    }

    /** Null when this home can come off the market to be rented out, or why not (the home limit). */
    public static String cannotKeep(Property p) {
        if (!p.forSale) return "It is not up for sale.";
        int cap = Settings.maxProperties();
        if (cap > 0 && Portfolio.get().keptCount() >= cap) {
            return "You already keep " + cap + " homes, the most your settings allow. Homes for sale don't count.";
        }
        return null;
    }

    public static String keep(Property p) {
        String no = cannotKeep(p);
        if (no != null) return no;
        p.forSale = false;
        p.advertising = true;
        p.addLog("Taken off the market. Advertising for tenants.");
        return p.displayName() + " is off the market. You are advertising for tenants.";
    }

    /** Sets the sale price one step up (dir 1) or down (-1). */
    public static void stepPrice(Property p, int dir) {
        p.salePrice = BuildTable.priceStep(p.salePrice, dir).id;
    }

    /** The monthly chance this home sells, at its price. */
    public static float saleChance(Property p) {
        return BuildTable.saleChance(Desirability.of(p), BuildTable.price(p.salePrice).desire);
    }

    // ---- Every month ----

    /**
     * The month's end on your colonies: families arrive, buy homes up for sale, and the homes NPC families own pay
     * property tax. The money goes through the income report. Returns {sales, tax}.
     */
    public static float[] month(MonthlyReport report, FDNode root, TooltipCreator tip, List<String> news,
            Random random) {
        Economy eco = TierTable.economy();
        Construction c = Portfolio.get().construction();
        float sales = 0f, tax = 0f;
        int sold = 0;
        for (MarketAPI m : colonies()) {
            String id = m.getId();
            int target = familyTarget(m);
            int fam = Math.min(target, c.families(id) + BuildTable.arrivalsFor(room(m)));
            List<Property> homes = forSale(m);
            Map<Property, Float> chance = new java.util.IdentityHashMap<>();
            for (Property p : homes) chance.put(p, saleChance(p));
            // The homes families want most go first: with few families, they take those.
            homes.sort((a, b) -> Float.compare(chance.get(b), chance.get(a)));
            float soldHere = 0f;
            for (Property p : homes) {
                if (fam <= 0) break;
                if (p.condemned || random.nextFloat() >= chance.get(p)) continue;
                float pay = p.askingPrice();
                Choices.cancel(p);
                Portfolio.get().properties().remove(p);
                Portfolio.get().npcHomes(id).add(p.value());
                fam--;
                sold++;
                soldHere += pay;
                news.add("Sold: " + p.displayName() + " to a family for " + Misc.getDGSCredits(pay) + ".");
            }
            c.families().put(id, fam);
            if (soldHere > 0f) {
                FDNode n = report.getNode(root, "sales_" + id);
                n.name = "Home sales on " + m.getName();
                n.income += soldHere;
                n.tooltipCreator = tip;
            }
            float t = 0f;
            for (Float v : Portfolio.get().npcHomes(id)) t += v * eco.propertyTax;
            if (t > 0f) {
                FDNode n = report.getNode(root, "tax_" + id);
                n.name = "Property tax on " + m.getName();
                n.income += t;
                n.tooltipCreator = tip;
            }
            sales += soldHere;
            tax += t;
        }
        // 2.1.1: a home for sale on a colony that is no longer yours has no families to buy it: it comes off the
        // market (it counts against the home limit again, and a broker can sell it like any home elsewhere).
        for (Property p : Portfolio.get().properties()) {
            MarketAPI m = p.market();
            if (!p.forSale || m == null || canBuildOn(m)) continue;
            p.forSale = false;
            p.advertising = true;
            p.addLog("Off the market: " + m.getName() + " is no longer your colony. Advertising for tenants.");
            news.add("Off the market: " + p.displayName() + ". " + m.getName() + " is no longer your colony.");
        }
        // Colonies you lost keep no NPC homes or families for you.
        Portfolio.get().npcHomes().entrySet().removeIf(e -> {
            MarketAPI m = Global.getSector().getEconomy().getMarket(e.getKey());
            return m == null || !MarketRules.isOwn(m) || e.getValue().isEmpty();
        });
        c.families().entrySet().removeIf(e -> !canBuildOn(Global.getSector().getEconomy().getMarket(e.getKey())));
        c.lastSold = sold;
        c.lastSales = sales;
        return new float[] {sales, tax};
    }
}
