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
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import com.fs.starfarer.api.campaign.econ.MonthlyReport.FDNode;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.ui.TooltipMakerAPI.TooltipCreator;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.util.Pair;

import landlordsector.data.Areas;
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

    /** Families that want a home on this colony (the author's table by size; "room" before 2.2.0). */
    public static int wanted(MarketAPI m) {
        return BuildTable.wanted(m.getSize());
    }

    /** Homes NPC families own here (bought from you, or from the free sales before 2.0.0). */
    public static int npcHomes(MarketAPI m) {
        List<Float> l = Portfolio.get().npcHomes().get(m.getId());
        return l == null ? 0 : l.size();
    }

    /** Your homes here up for sale (at "Not for sale" too). */
    public static List<Property> forSale(MarketAPI m) {
        List<Property> out = new ArrayList<>();
        for (Property p : Portfolio.get().properties()) if (p.forSale && m.getId().equals(p.marketId)) out.add(p);
        return out;
    }

    /** 2.2.0: your homes here that families can buy (up for sale, not at "Not for sale"). */
    public static int onMarket(MarketAPI m) {
        int n = 0;
        for (Property p : forSale(m)) if (!BuildTable.price(p.salePrice).keep) n++;
        return n;
    }

    /** Your homes here that someone lives in (a tenant, you, your family). */
    public static int lived(MarketAPI m) {
        int n = 0;
        for (Property p : Portfolio.get().properties()) {
            if (!p.forSale && m.getId().equals(p.marketId) && (p.tenant != null || p.playerHome)) n++;
        }
        return n;
    }

    /** Homes ordered here and not finished (not area upgrades). */
    public static int queued(MarketAPI m) {
        int n = 0;
        for (Order o : Portfolio.get().construction().orders()) if (!o.isArea() && m.getId().equals(o.marketId)) n++;
        return n;
    }

    /** Every home here: the families', yours, and those being built. */
    public static int homesOn(MarketAPI m) {
        return npcHomes(m) + Portfolio.get().countAt(m.getId()) + queued(m);
    }

    public static int families(MarketAPI m) {
        return Portfolio.get().construction().families(m.getId());
    }

    /** Families who would still need a home if every one here were taken: the families wanted minus the homes lived in. */
    public static int familyTarget(MarketAPI m) {
        return Math.max(0, wanted(m) - npcHomes(m) - lived(m));
    }

    /** Growth from housing on this colony (the author: a shortage lowers it, homes to spare raise it). */
    public static float growth(MarketAPI m) {
        if (!canBuildOn(m)) return 0f;
        return BuildTable.growth(onMarket(m), families(m), wanted(m), m.getSize(), Settings.housingShortage());
    }

    // ---- 2.2.0 housing slots ----

    /**
     * Homes that fit next to this building (or in the residential area): the colony size's number times the building's
     * slots weight (the author: "the city center is a premium place with limited housing", "spaceport has way more
     * slots as workers are needed there").
     */
    public static int slots(MarketAPI m, String neighbor) {
        String id = Surroundings.current(m, neighbor);
        Collection<String> tags = Environment.NOTHING.equals(id) ? null : Surroundings.buildings(m).get(id);
        // 2.3.0: Taller buildings there make room for more.
        float more = 1f + Areas.slots(areasAt(m, id));
        return BuildTable.slots(m.getSize(), Environment.slotsOf(id, tags) * more);
    }

    /** 2.3.0: the area upgrades built next to this building (or in the residential area) on this colony. */
    public static List<String> areasAt(MarketAPI m, String neighbor) {
        if (m == null) return java.util.Collections.emptyList();
        return Portfolio.get().construction().areas(m.getId(), Surroundings.current(m, neighbor));
    }

    /**
     * Homes that take up a slot there: yours (for sale, kept, lived in), those being built, and those families bought
     * from you. A home next to a building that is gone counts in the residential area.
     */
    public static int slotsUsed(MarketAPI m, String neighbor) {
        String id = Surroundings.current(m, neighbor);
        int n = 0;
        for (Property p : Portfolio.get().properties()) {
            if (m.getId().equals(p.marketId) && id.equals(Surroundings.current(m, p.neighbor))) n++;
        }
        for (Order o : Portfolio.get().construction().orders()) {
            if (!o.isArea() && m.getId().equals(o.marketId) && id.equals(Surroundings.current(m, o.neighbor))) n++;
        }
        Map<String, Integer> npc = Portfolio.get().construction().npcSlots().get(m.getId());
        if (npc != null) {
            for (Map.Entry<String, Integer> e : npc.entrySet()) {
                if (e.getValue() != null && id.equals(Surroundings.current(m, e.getKey()))) n += e.getValue();
            }
        }
        return n;
    }

    /** Homes that still fit next to this building. */
    public static int slotsFree(MarketAPI m, String neighbor) {
        return Math.max(0, slots(m, neighbor) - slotsUsed(m, neighbor));
    }

    /** Homes that fit on the whole colony, next to every building and in the residential area. */
    public static int totalSlots(MarketAPI m) {
        int n = 0;
        for (String nb : neighbors(m)) n += slots(m, nb);
        return n;
    }

    /** "in the residential area" or "next to the city center", for messages. */
    public static String placeName(MarketAPI m, String neighbor) {
        String id = Surroundings.current(m, neighbor);
        return Environment.NOTHING.equals(id) ? "in the residential area" : "next to " + Surroundings.name(m, id);
    }

    // ---- 2.2.0 colony appeal ----

    /** One part of a colony's appeal: a name for the tooltip and its value multiplier. */
    public static final class Factor {
        public final String name;
        public final float mult;

        Factor(String name, float mult) {
            this.name = name;
            this.mult = mult;
        }
    }

    /**
     * What makes your colony's homes worth more or less (the author: homes "grow in value over time ... as our colony
     * gets more desirable due to people, industries (workplaces), and other stuff like an abundant amount of
     * resources"): its working industries and the goods it is short of. Empty on markets that are not yours. Size,
     * stability, hazard and pollution count on every market already.
     */
    public static List<Factor> appeal(MarketAPI m) {
        List<Factor> out = new ArrayList<>();
        if (m == null || !MarketRules.isOwn(m)) return out;
        int industries = 0;
        boolean known = false;
        Set<String> short_ = new HashSet<>();
        try {
            for (Industry ind : m.getIndustries()) {
                if (ind == null) continue;
                if (ind.isIndustry() && ind.isFunctional()) industries++;
                List<Pair<String, Integer>> deficit = ind.getAllDeficit();
                if (deficit == null) continue;
                known = true;
                for (Pair<String, Integer> d : deficit) {
                    if (d != null && d.one != null && d.two != null && d.two > 0) short_.add(d.one);
                }
            }
        } catch (Throwable ignored) {
            // A stand-in market without industry objects: nothing counts.
        }
        float w = BuildTable.workplaceMult(industries);
        if (Math.abs(w - 1f) > 0.001f) {
            out.add(new Factor("Workplaces (" + industries + (industries == 1 ? " industry)" : " industries)"), w));
        }
        if (known) {
            float s = BuildTable.supplyMult(short_.size());
            out.add(new Factor(short_.isEmpty() ? "No shortages" : "Short of " + short_.size()
                    + (short_.size() == 1 ? " good" : " goods"), s));
        }
        return out;
    }

    /** The colony appeal multiplier: 1 on markets that are not yours. */
    public static float appealMult(MarketAPI m) {
        float v = 1f;
        for (Factor f : appeal(m)) v *= f.mult;
        return v;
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
        /**
         * 2.2.0 (the author: "if I click studio, then shack, then studio again, the image for studio should be
         * randomized again"): the picture's roll, and the id the finished home gets (its commute rolls by it). Rolled
         * again on every size click and after every order. A null id is a plain preview.
         */
        public long seed = new Random().nextLong();
        public String homeId;

        /** A new picture, and a new id when the game is running. */
        public void reroll() {
            seed = new Random().nextLong();
            homeId = Portfolio.get().newId();
        }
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
        p.id = plan.homeId != null ? plan.homeId : "lls_plan";
        p.marketId = m.getId();
        p.marketName = m.getName();
        Tier t = TierTable.get(plan.tierId);
        if (t == null) t = TierTable.all().get(0);
        p.tierId = t.id;
        Climate c = Climate.of(m);
        p.climateId = c.id;
        p.artPath = Art.pick(t.id, PlanetType.of(m), new Random(plan.seed));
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
        // 2.3.0: a company that has built many homes for you gives a discount.
        BuilderDefs.Level lv = level(company.id);
        float loyal = lv != null ? lv.cost : 1f;
        if (lv != null) factor(c, company.name + " (" + lv.name + ")", loyal);
        float rules = RuleHooks.buildCostMult();
        factor(c, "Rules", rules);
        c.home = base * hazard * hostile * land * finish.mult * company.cost * loyal * rules;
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

    /**
     * Days of work a planned home needs, before speed: the size's days, more for each upgrade and a better finish
     * (2.2.0), times Rule Book's build time rule.
     */
    public static float work(Plan plan) {
        return BuildTable.work(plan.tierId, plan.upgrades.size(), BuildTable.finish(plan.finish))
                * Math.max(0.05f, RuleHooks.buildTimeMult());
    }

    /** What makes up the days of work, for the tooltip (the speed lines follow them). */
    public static List<String[]> workLines(Plan plan) {
        List<String[]> out = new ArrayList<>();
        Tier t = TierTable.get(plan.tierId);
        String name = t != null ? t.name : plan.tierId;
        out.add(new String[] {name + ": " + Math.round(BuildTable.days(plan.tierId)) + " days of work", null});
        int n = plan.upgrades.size();
        if (n > 0) {
            String more = "+" + Math.round(BuildTable.upgradeDays * n * 100f) + "%";
            out.add(new String[] {n + (n == 1 ? " upgrade: " : " upgrades: ") + more, null, more, "-"});
        }
        BuildTable.Option f = BuildTable.finish(plan.finish);
        if (Math.abs(f.days - 1f) > 0.005f) {
            String x = "x" + PropertyStats.two(f.days);
            out.add(new String[] {f.name + " finish: " + x, null, x, f.days > 1f ? "-" : "+"});
        }
        float rules = RuleHooks.buildTimeMult();
        if (Math.abs(rules - 1f) > 0.005f) {
            String x = "x" + PropertyStats.two(rules);
            out.add(new String[] {"Rules: " + x, null, x, rules > 1f ? "-" : "+"});
        }
        out.add(new String[] {"Each upgrade adds " + Math.round(BuildTable.upgradeDays * 100f) + "% to the work.",
                null});
        return out;
    }

    /** Days of work done a day on the residential area of this colony by this company. */
    public static float speed(MarketAPI m, String companyId) {
        return speed(m, companyId, Environment.NOTHING);
    }

    /**
     * Days of work done a day on this colony by this company, next to this building: the colony's industries, the
     * company's speed and (2.2.0) the building next door (a megaport brings in materials fast).
     */
    public static float speed(MarketAPI m, String companyId, String neighbor) {
        BuilderDefs.Def d = BuilderDefs.get(companyId);
        float s = d != null ? d.speed : 1f;
        // 2.3.0: loyal companies work faster.
        BuilderDefs.Level lv = d != null ? level(d.id) : null;
        if (lv != null) s *= lv.speed;
        return (1f + BuildTable.speedBonus(Surroundings.buildings(m))) * s * Surroundings.neighbor(m, neighbor).build
                * colonyBuildSpeed(m);
    }

    /** 2.4.0: Industrial Evolution's edict that doubles building speed on a colony (a market condition). */
    public static final String INDEVO_FAST_BUILD = "IndEvo_edict_fastBuild";
    /** 2.4.0: AoTD Seats of Power, whose Rapid Industrialization policy builds industries 50% faster. */
    public static final String AOTD_SOP = "aotd_sop";

    /**
     * 2.4.0 (the author: the IndEvo edict and the AoTD order that make industries build faster "can also build homes"
     * that fast): Mandated Overtime on the colony doubles the speed, Rapid Industrialization adds the 50% it gives
     * industries.
     */
    public static List<Factor> colonySpeed(MarketAPI m) {
        List<Factor> out = new ArrayList<>();
        if (m == null) return out;
        if (Tenants.conditions(m).contains(INDEVO_FAST_BUILD)) {
            String name = "Edict: Mandated Overtime";
            try {
                com.fs.starfarer.api.campaign.econ.MarketConditionAPI c = m.getCondition(INDEVO_FAST_BUILD);
                if (c != null && c.getName() != null) name = c.getName();
            } catch (Throwable ignored) {
                // A stand-in market: the plain name.
            }
            out.add(new Factor(name, 2f));
        }
        try {
            if (MarketRules.isOwn(m) && Global.getSettings().getModManager().isModEnabled(AOTD_SOP)
                    && AotdPolicies.enabled(AotdPolicies.RAPID)) {
                out.add(new Factor("Rapid Industrialization", 1.5f));
            }
        } catch (Throwable ignored) {
            // Seats of Power missing or changed: no bonus.
        }
        return out;
    }

    /** The colony's own building speed multiplier (1 without the edict and the policy). */
    public static float colonyBuildSpeed(MarketAPI m) {
        float v = 1f;
        for (Factor f : colonySpeed(m)) v *= f.mult;
        return v;
    }

    // ---- 2.3.0 company loyalty ----

    /** The loyalty level this company (builders.json id, "local") has reached with you, or null. */
    public static BuilderDefs.Level level(String companyId) {
        String id = companyId == null ? BuilderDefs.LOCAL : companyId;
        return BuilderDefs.level(Portfolio.get().construction().companyHomes(id));
    }

    /**
     * 2.5.0 (the author: "override the uaf rules to make it buildable only with the crew"): true when the company that
     * unlocks this industry works for you at its unlock level (the Auroran builders at Trusted: the Interplanetary
     * Confectionery).
     */
    public static boolean unlocked(String industryId) {
        BuilderDefs.Def d = BuilderDefs.unlocking(industryId);
        if (d == null || !Builders.isHired(d.id)) return false;
        return BuilderDefs.levelIndex(Portfolio.get().construction().companyHomes(d.id)) >= d.unlockLevel;
    }

    /** Why that industry can't be built yet: "Needs Auroran Civic Engineering working for you at Trusted (15 homes)." */
    public static String unlockReason(String industryId) {
        BuilderDefs.Def d = BuilderDefs.unlocking(industryId);
        if (d == null) return "Needs a building company that holds the permit.";
        List<BuilderDefs.Level> lv = BuilderDefs.levels();
        BuilderDefs.Level need = d.unlockLevel - 1 < lv.size() ? lv.get(d.unlockLevel - 1) : null;
        String level = need != null ? " at " + need.name + " (" + need.homes + " homes built for you)" : "";
        return "Needs " + d.name + " working for you" + level + ".";
    }

    /** "10% cheaper, 10% faster, 15% fewer flaws" for a level. */
    public static String levelPerk(BuilderDefs.Level l) {
        List<String> parts = new ArrayList<>();
        if (l.cost < 0.995f) parts.add(Math.round((1f - l.cost) * 100f) + "% cheaper");
        if (l.speed > 1.005f) parts.add(Math.round((l.speed - 1f) * 100f) + "% faster");
        if (l.badTraits < 0.995f) parts.add(Math.round((1f - l.badTraits) * 100f) + "% fewer flaws");
        return parts.isEmpty() ? "no change" : String.join(", ", parts);
    }

    /** "Trusted, 17 homes built: 10% cheaper, 10% faster. 13 more homes to Loyal." for the Crews tab. */
    public static String loyaltyLine(String companyId) {
        String id = companyId == null ? BuilderDefs.LOCAL : companyId;
        int homes = Portfolio.get().construction().companyHomes(id);
        BuilderDefs.Level lv = BuilderDefs.level(homes);
        BuilderDefs.Level next = BuilderDefs.nextLevel(homes);
        String now = (lv != null ? lv.name + ", " : "") + homes + (homes == 1 ? " home" : " homes") + " built for you"
                + (lv != null ? ": " + levelPerk(lv) + "." : ".");
        if (next == null) return now;
        int more = next.homes - homes;
        return now + " " + more + (more == 1 ? " more home to " : " more homes to ") + next.name + ".";
    }

    /** What speeds the work up on this colony, for the tooltip. */
    public static List<String[]> speedLines(MarketAPI m, String companyId, String neighbor) {
        List<String[]> out = new ArrayList<>();
        float total = 0f;
        for (Map.Entry<String, Collection<String>> e : Surroundings.buildings(m).entrySet()) {
            float v = BuildTable.buildingSpeed(e.getKey(), e.getValue());
            if (v <= 0f) continue;
            total += v;
            String num = "+" + Math.round(v * 100f) + "%";
            out.add(new String[] {industryName(m, e.getKey()) + ": " + num + " speed", null, num, "+"});
        }
        if (total > BuildTable.speedMax) {
            out.add(new String[] {"Industries speed it up by " + Math.round(BuildTable.speedMax * 100f) + "% at most.",
                    null});
        }
        BuilderDefs.Def d = BuilderDefs.get(companyId);
        if (d != null && Math.abs(d.speed - 1f) > 0.005f) {
            String x = "x" + PropertyStats.two(d.speed);
            out.add(new String[] {d.name + ": " + x + " speed", null, x, d.speed > 1f ? "+" : "-"});
        }
        BuilderDefs.Level lv = d != null ? level(d.id) : null;
        if (lv != null && Math.abs(lv.speed - 1f) > 0.005f) {
            String x = "x" + PropertyStats.two(lv.speed);
            out.add(new String[] {d.name + " (" + lv.name + "): " + x + " speed", null, x, "+"});
        }
        float b = Surroundings.neighbor(m, neighbor).build;
        if (Math.abs(b - 1f) > 0.005f) {
            String x = "x" + PropertyStats.two(b);
            out.add(new String[] {"Building " + placeName(m, neighbor) + ": " + x + " speed", null, x,
                    b > 1f ? "+" : "-"});
        }
        for (Factor f : colonySpeed(m)) {
            String x = "x" + PropertyStats.two(f.mult);
            out.add(new String[] {f.name + ": " + x + " speed", null, x, "+"});
        }
        if (total <= 0f) out.add(new String[] {"Mining, Refining and the industries speed up building.", null});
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
        // 2.2.0: each building has its own room for homes.
        if (slotsFree(m, plan.neighbor) <= 0) {
            int n = slots(m, plan.neighbor);
            return "No room left " + placeName(m, plan.neighbor) + ": it has room for " + n
                    + (n == 1 ? " home." : " homes.") + " Pick another place.";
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
        o.work = work(plan);
        o.orderedAt = Global.getSector().getClock().getTimestamp();
        // 2.2.0: the home looks as planned and keeps the planned id (its commute). The next plan gets a new one.
        o.artPath = preview(m, plan).artPath;
        o.homeId = plan.homeId;
        if (plan.homeId != null) plan.reroll();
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
        return "Cancelled: " + o.label() + " on " + o.marketName + ". " + Misc.getDGSCredits(back) + " back"
                + (o.started() ? " (half: the work had started)." : ".");
    }

    /** Days until this order is done, counting the homes before it in the crew's queue. */
    public static float daysLeft(Order target) {
        Construction c = Portfolio.get().construction();
        float days = 0f;
        for (Order o : c.queue(target.crew)) {
            MarketAPI m = Global.getSector().getEconomy().getMarket(o.marketId);
            float speed = m != null ? speed(m, o.companyId, o.neighbor) : 1f;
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
                    + " of the " + o.label().toLowerCase() + "'s price came back.", "Building stopped", false);
        }
        for (int crew = 0; crew < c.crews; crew++) {
            List<Order> q = c.queue(crew);
            if (q.isEmpty()) continue;
            Order o = q.get(0);
            MarketAPI m = Global.getSector().getEconomy().getMarket(o.marketId);
            if (m == null) continue;
            o.done += speed(m, o.companyId, o.neighbor);
            if (o.done < o.work) continue;
            c.orders().remove(o);
            if (o.isArea()) {
                finishArea(o, m);
                continue;
            }
            Property p = finish(o, m, random);
            Notify.news("Built: " + p.displayName() + ". " + builtLine(p), "Built:", true);
        }
    }

    // ---- 2.3.0 area upgrades ----

    /** The area upgrades that make sense next to this building (built or not). */
    public static List<Areas.Def> areaChoices(MarketAPI m, String neighbor) {
        List<Areas.Def> out = new ArrayList<>();
        Environment.Neighbor n = Surroundings.neighbor(m, neighbor);
        for (Areas.Def d : Areas.all()) if (Areas.fits(d, n)) out.add(d);
        return out;
    }

    /** True when this area upgrade is ordered there and not finished. */
    public static boolean areaQueued(MarketAPI m, String neighbor, String areaId) {
        String id = Surroundings.current(m, neighbor);
        for (Order o : Portfolio.get().construction().orders()) {
            if (areaId.equals(o.areaId) && m.getId().equals(o.marketId) && id.equals(Surroundings.current(m, o.neighbor))) {
                return true;
            }
        }
        return false;
    }

    /** Days of work an area upgrade needs, before speed. */
    public static float areaWork(String areaId) {
        Areas.Def d = Areas.get(areaId);
        return (d != null ? d.days : 60f) * Math.max(0.05f, RuleHooks.buildTimeMult());
    }

    /** The price of an area upgrade on this colony with this crew's company, with its parts for the tooltip. */
    public static Cost areaCost(MarketAPI m, String areaId, int crew) {
        Cost c = new Cost();
        Areas.Def d = Areas.get(areaId);
        if (d == null) return c;
        BuilderDefs.Def company = BuilderDefs.get(Portfolio.get().construction().companyOf(crew));
        if (company == null) company = BuilderDefs.local();
        c.lines.add(new String[] {d.name + ": " + Misc.getDGSCredits(d.cost), null});
        float size = Pricing.sizeMult(m.getSize());
        factor(c, "Colony size " + m.getSize(), size);
        float hazard = BuildTable.hazardMult(m.getHazardValue());
        factor(c, "Hazard " + Math.round(m.getHazardValue() * 100f) + "%", hazard);
        factor(c, company.name, company.cost);
        BuilderDefs.Level lv = level(company.id);
        float loyal = lv != null ? lv.cost : 1f;
        if (lv != null) factor(c, company.name + " (" + lv.name + ")", loyal);
        float rules = RuleHooks.buildCostMult();
        factor(c, "Rules", rules);
        c.home = d.cost * size * hazard * company.cost * loyal * rules;
        c.total = c.home;
        return c;
    }

    /** Null when this area upgrade can be ordered next to this building now, or why not. */
    public static String cannotOrderArea(MarketAPI m, String neighbor, String areaId, int crew) {
        if (!canBuildOn(m)) return "You can only build on your own colonies, size 3 and up.";
        Areas.Def d = Areas.get(areaId);
        if (d == null) return "Pick an area upgrade.";
        String place = placeName(m, neighbor);
        if (!Areas.fits(d, Surroundings.neighbor(m, neighbor))) return d.name + " would do nothing " + place + ".";
        if (areasAt(m, neighbor).contains(areaId)) return d.name + ": already built " + place + ".";
        if (areaQueued(m, neighbor, areaId)) return d.name + ": already ordered " + place + ".";
        Construction c = Portfolio.get().construction();
        if (crew < 0 || crew >= c.crews) return "Pick a crew.";
        float cost = areaCost(m, areaId, crew).total;
        if (Actions.credits() < cost) return "Not enough credits: it costs " + Misc.getDGSCredits(cost) + ".";
        return null;
    }

    /** Orders an area upgrade: pays for it and puts it in the crew's queue like a home. */
    public static String orderArea(MarketAPI m, String neighbor, String areaId, int crew) {
        String no = cannotOrderArea(m, neighbor, areaId, crew);
        if (no != null) return no;
        Construction c = Portfolio.get().construction();
        Cost cost = areaCost(m, areaId, crew);
        Actions.spend(cost.total);
        Order o = new Order();
        o.id = c.newOrderId();
        o.crew = crew;
        o.marketId = m.getId();
        o.marketName = m.getName();
        o.tierId = TierTable.all().get(0).id;
        o.neighbor = Surroundings.current(m, neighbor);
        o.areaId = areaId;
        o.companyId = c.companyOf(crew);
        o.cost = cost.total;
        o.work = areaWork(areaId);
        o.orderedAt = Global.getSector().getClock().getTimestamp();
        c.orders().add(o);
        try {
            Global.getSoundPlayer().playUISound("ui_upgrade_industry", 1f, 1f);
        } catch (Throwable ignored) {
        }
        int queue = c.queue(crew).size();
        return "Ordered: " + o.label() + " " + placeName(m, neighbor) + " on " + m.getName() + " for "
                + Misc.getDGSCredits(cost.total) + ". " + (queue == 1 ? "Crew " + (crew + 1) + " starts on it at once."
                        : "It is number " + queue + " in crew " + (crew + 1) + "'s queue.");
    }

    /** A finished area upgrade: every home next to that building gets it from now on. */
    public static void finishArea(Order o, MarketAPI m) {
        String place = Surroundings.current(m, o.neighbor);
        Portfolio.get().construction().addArea(m.getId(), place, o.areaId);
        Notify.news("Done: " + o.label() + " " + placeName(m, place) + " on " + m.getName() + ".", "Done:", true);
    }

    /** What happens to a finished home, for the message. */
    private static String builtLine(Property p) {
        if (!p.forSale) return "It is yours: rent it out or move in from the Real estate page.";
        if (BuildTable.price(p.salePrice).keep) {
            return "It waits for you, not for sale: keep it once you have room for another home.";
        }
        return "It is up for sale at " + BuildTable.price(p.salePrice).name + ".";
    }

    /** The finished home: yours, up for sale, with its house traits rolled. Public for the headless check. */
    public static Property finish(Order o, MarketAPI m, Random random) {
        Tier t = o.tier();
        Climate climate = Climate.of(m);
        BuilderDefs.Def company = BuilderDefs.get(o.companyId);
        if (company == null) company = BuilderDefs.local();
        BuildTable.Option finish = BuildTable.finish(o.finish);
        Property p = new Property();
        // 2.2.0: the id and picture the plan showed (a used or missing id gets a new one).
        p.id = o.homeId != null && Portfolio.get().property(o.homeId) == null ? o.homeId : Portfolio.get().newId();
        p.marketId = m.getId();
        p.marketName = m.getName();
        p.tierId = t.id;
        p.climateId = climate.id;
        if (o.artPath != null) {
            p.artPath = o.artPath;
        } else {
            List<String> pictures = new ArrayList<>();
            for (Property h : Portfolio.get().properties()) if (m.getId().equals(h.marketId)) pictures.add(h.artPath);
            p.artPath = Art.pick(t.id, PlanetType.of(m), random, pictures);
        }
        p.basePrice = basePrice(t);
        p.condition = 1f;
        landlordsector.data.Worlds.Def world = landlordsector.data.Worlds.get(m.getId());
        Set<String> industries = new HashSet<>(Surroundings.buildings(m).keySet());
        BuilderDefs.Level lv = level(company.id);
        float bad = finish.badTraits * company.badTraits * (lv != null ? lv.badTraits : 1f) * RuleHooks.buildFlawMult();
        p.traits = HouseTraits.rollBuilt(Tenants.conditions(m), industries, climate.id, climate == Climate.STATION,
                t.index, world != null ? world.traits : null, company.traitBoost, bad,
                finish.goodRolls + company.goodRolls, random);
        // 2.5.0: a company's own mark (every home the Sephiran builders make is Sephiran).
        if (company.signature != null && HouseTraits.get(company.signature) != null
                && !p.traits.contains(company.signature)) {
            p.traits.add(company.signature);
        }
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
        Portfolio.get().properties().add(p);
        // 2.3.0: the company has built one more home for you; a new loyalty level is news.
        Construction c = Portfolio.get().construction();
        int before = BuilderDefs.levelIndex(c.companyHomes(company.id));
        c.companyHomes().merge(company.id, 1, Integer::sum);
        BuilderDefs.Level reached = BuilderDefs.level(c.companyHomes(company.id));
        if (reached != null && BuilderDefs.levelIndex(c.companyHomes(company.id)) > before) {
            Notify.news(company.name + " reached " + reached.name + ": " + reached.homes + " homes built for you. Now "
                    + levelPerk(reached) + ".", company.name, true);
        }
        // 2.2.0 (the author: "Not for automatic sale - You can claim that house and even put your family inside it"):
        // a home ordered at Not for sale is yours when done, empty, if the home limit allows; else it waits for you.
        if (BuildTable.price(o.salePrice).keep && cannotKeep(p) == null) {
            p.forSale = false;
            p.addLog("Built by " + company.name + " for " + Misc.getDGSCredits(o.cost) + ". Yours to rent out or live"
                    + " in.", true, "Built");
        } else {
            p.addLog("Built by " + company.name + " for " + Misc.getDGSCredits(o.cost) + ". " + (BuildTable.price(
                    p.salePrice).keep ? "Not for sale: it waits until you keep it." : "Up for sale at "
                    + BuildTable.price(p.salePrice).name + "."), true, "Built");
        }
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
        // 2.2.0: putting a home up for sale means selling it, so "Not for sale" goes back to Fair.
        if (BuildTable.price(p.salePrice).keep) p.salePrice = "fair";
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

    /** The monthly chance this home sells, at its price (none at "Not for sale"). */
    public static float saleChance(Property p) {
        return BuildTable.saleChance(Desirability.of(p), BuildTable.price(p.salePrice));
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
            int fam = Math.min(target, c.families(id) + BuildTable.arrivalsFor(wanted(m)));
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
                // 2.2.0: the family's home keeps its place next to its building.
                c.npcSlots(id).merge(Surroundings.current(m, p.neighbor), 1, Integer::sum);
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
        c.npcSlots().entrySet().removeIf(e -> !Portfolio.get().npcHomes().containsKey(e.getKey()));
        c.lastSold = sold;
        c.lastSales = sales;
        return new float[] {sales, tax};
    }
}
