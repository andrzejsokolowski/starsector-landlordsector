package landlordsector;

import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;

import landlordsector.data.HouseTraits;

/** A home the player owns. Saved in the portfolio. */
public class Property {

    public String id;
    public String marketId;
    /** The market's name when bought, shown if the market is gone. */
    public String marketName;
    public String tierId;
    public String climateId;
    public String artPath;
    /** Price inside the tier's base range, before the market multiplier. */
    public float basePrice;
    /** Random price wobble, starts at 1. */
    public float drift = 1f;
    /** 1 is new, 0 is ruined. */
    public float condition = 1f;
    public boolean condemned;
    public RentSetting setting = RentSetting.NORMAL;
    public float paidPrice;
    // ---- 1.14.0 mortgage (LLS-44, see Mortgage). All 0 for homes bought with cash and on older saves. ----
    /** What is still owed on the loan. */
    public float loanLeft;
    /** The fixed monthly payment. */
    public float loanPayment;
    public int loanMonthsLeft;
    /** Missed payments in a row. */
    public int loanMissed;
    /** Interest paid so far. */
    public float loanInterest;
    /** 1.15.0: bought below full condition (the flipping achievement). */
    public boolean boughtWorn;
    public long boughtAt;
    /** Rent paid last month. */
    public float lastRent;
    public float totalRent;
    // ---- 1.18.0 "Invested thus far" (Andrzej). Counted from 1.18.0 on; costsCounted is false on homes bought before.
    /** Credits spent on upgrades in this home. */
    public float spentUpgrades;
    /** Credits spent on repairs. */
    public float spentRepairs;
    /** Credits spent on tenants and services: screening, services, answers that cost money, eviction fees. */
    public float spentTenants;
    /** True when the home was bought with 1.18.0 or later, so every cost above was counted. */
    public boolean costsCounted;
    /** True when last month's rent was frozen because the owners were hostile. */
    public boolean frozen;

    // ---- 0.3.0. New fields must work at their zero value: older saves load them as 0, false or null. ----

    /** House trait ids (house_traits.json). */
    public List<String> traits;
    /** The tenant, or null while the home stands empty. */
    public Tenant tenant;
    /** People who answered the advert, waiting for an answer. */
    public List<Tenant> applicants;
    public boolean advertising;
    /** Monthly screening service: fewer bad traits among applicants. */
    public boolean screeningService;
    /** Decor added by tenants (new furniture, a garden) or taken away (graffiti). */
    public float decorBonus;
    /** The home's name, for example "Leafy Cottage". Named on load for homes from before 0.3.2. */
    public String name;
    /** 2.15.0 (the author: "You can't rename homes"): the name it came with while yours is in {@link #name}, or null. */
    public String firstName;
    /** Newest last. Each entry: flag (+, - or space), date, the colored part, the rest, split by tabs. */
    public List<String> log;
    public long lastEventAt;
    /** Share of this month's rent lost to late or skipped payments (0 to 1). */
    public float rentCut;

    // ---- 0.4.0 ----

    /** Placed furniture and renovations, built or being built. Null on older saves. */
    public List<Installed> upgrades;

    // ---- 0.5.0 ----

    /** The building the home sits next to (an industry id), "none", or null until rolled on load. */
    public String neighbor;
    /** When the tenant last had a tenant event (house events use lastEventAt). */
    public long lastTenantEventAt;

    /** 1.3.0: money your grown kids sent home and nobody has spent yet (repairs, furniture, upgrades). */
    public float homeFund;

    // ---- 2.0.0 construction. False, null and 0 on older saves. ----

    /** Up for sale to the families of your colony: no tenants, and it does not count against the home limit. */
    public boolean forSale;
    /** Built by your crews (only sold through the colony's families, never to a broker). */
    public boolean built;
    /** The sale price id (construction.json "prices"), null for Fair. */
    public String salePrice;
    /** When it went up for sale. */
    public long listedAt;

    /** The asking price for the colony's families: the value and furniture, times the sale price. */
    public float askingPrice() {
        return (value() + furnitureValue()) * landlordsector.data.BuildTable.price(salePrice).mult;
    }

    public List<Installed> upgrades() {
        if (upgrades == null) upgrades = new ArrayList<>();
        return upgrades;
    }

    /** House traits and finished upgrades: everything whose effects count (0.4.0). */
    public List<String> features() {
        return features(true);
    }

    /**
     * Features with or without the furniture. Without furniture (what the home is worth on its own) also leaves out
     * the services, which stop when the home is sold (0.6.0).
     */
    public List<String> features(boolean withFurniture) {
        List<String> out = new ArrayList<>(traits());
        for (Installed i : upgrades()) {
            if (!i.ready() || (i.furniture && !withFurniture)) continue;
            out.add(i.id);
        }
        if (withFurniture) out.addAll(services());
        // 2.3.0: the area upgrades next to its building (a park, a school) count like its own traits.
        out.addAll(Builds.areasAt(market(), neighbor));
        return out;
    }

    // ---- 0.6.0 ----

    /** Services hired for this home (services.json ids). Null on older saves. */
    public List<String> services;

    // ---- 1.2.0 family ----

    /** The player lives here: no rent, no adverts, and a partner may move in with them. */
    public boolean playerHome;
    /** 1.16.0 (LLS-46): the last repair warning sent for your home (0 none, 1 below 25%, 2 below 10%). */
    public int careWarned;
    /** 1.16.0 (LLS-46): when your home with family in it was condemned (0: not condemned): 30 days to repair. */
    public long condemnedAt;
    /** When the player last docked at this home's market (for their kids). */
    public long lastVisit;
    /** The player's children living here. Null on older saves. */
    public List<Child> children;

    public List<Child> children() {
        if (children == null) children = new ArrayList<>();
        return children;
    }

    /** The player's partner living here, or null. */
    public Tenant partner() {
        return tenant != null && tenant.isPartner() ? tenant : null;
    }

    public List<String> services() {
        if (services == null) services = new ArrayList<>();
        return services;
    }

    public boolean hasService(String id) {
        return services().contains(id) || (landlordsector.data.Services.SCREENING.equals(id) && screeningService);
    }

    public int furnitureCount() {
        int n = 0;
        for (Installed i : upgrades()) if (i.furniture) n++;
        return n;
    }

    /** Upgrade ids built in this home, not furniture. */
    public List<String> renovationIds() {
        List<String> out = new ArrayList<>();
        for (Installed i : upgrades()) if (!i.furniture) out.add(i.id);
        return out;
    }

    /** True when this piece of furniture is placed here (a home holds one of each, 0.5.0). */
    public boolean hasFurniture(String id) {
        for (Installed i : upgrades()) if (i.furniture && i.id.equals(id)) return true;
        return false;
    }

    public boolean has(String upgradeId) {
        for (Installed i : upgrades()) if (i.id.equals(upgradeId)) return true;
        return false;
    }

    /** True for a home on a station. */
    public boolean onStation() {
        return Climate.STATION.id.equals(climateId);
    }

    /** What the furniture in it would sell for, at the items' base prices. */
    public float furnitureValue() {
        float v = 0f;
        for (Installed i : upgrades()) {
            if (!i.furniture) continue;
            try {
                landlordsector.data.Upgrades.Def d = landlordsector.data.Upgrades.get(i.id);
                String item = d != null ? d.itemId() : landlordsector.data.Upgrades.ITEM_PREFIX + i.id;
                v += Global.getSettings().getSpecialItemSpec(item).getBasePrice();
            } catch (Throwable ignored) {
                // An item from a mod that is gone is worth nothing.
            }
        }
        return v;
    }

    public List<String> traits() {
        if (traits == null) traits = new ArrayList<>();
        return traits;
    }

    public List<Tenant> applicants() {
        if (applicants == null) applicants = new ArrayList<>();
        return applicants;
    }

    public List<String> log() {
        if (log == null) log = new ArrayList<>();
        return log;
    }

    public boolean isRented() {
        return tenant != null && !condemned && !playerHome;
    }

    public float decor() {
        return decor(true);
    }

    /** Decor with or without the furniture (a home sold empty is valued without it). */
    public float decor(boolean withFurniture) {
        return Pricing.clamp(decorRaw(withFurniture), 0f, 100f);
    }

    /** Decor before it is kept between 0 and 100, for the stat sheet's breakdown (0.6.0). */
    public float decorRaw(boolean withFurniture) {
        float d = tier().decor + decorBonus;
        for (String id : features(withFurniture)) {
            HouseTraits.Def def = HouseTraits.get(id);
            if (def != null) d += def.decor;
        }
        return d;
    }

    /** Price multiplier of the house traits and finished renovations. */
    public float traitPrice() {
        MarketAPI m = market();
        List<String> f = features(false);
        float price = MarketRules.traitPrice(f, m);
        // 1.17.0: a renovation bought below its full price (Rule Book's Flat-Pack Furniture) raises the value by
        // that share of its percent only, so buying, renovating and selling never makes money from nothing.
        for (Installed i : upgrades()) {
            if (i.furniture || i.paid == null || i.paid >= 1f) continue;
            landlordsector.data.Upgrades.Def u = landlordsector.data.Upgrades.get(i.id);
            HouseTraits.Def d = HouseTraits.get(i.id);
            if (d == null || d.price <= 0f || d.price == 1f || PropertyStats.noUse(u, m, f)) continue;
            price *= (1f + (d.price - 1f) * Math.max(0f, i.paid)) / d.price;
        }
        return price;
    }

    /** Wear multiplier of the house traits, upgrades and the tenant. */
    public float wearMult() {
        float m = 1f;
        for (String id : features()) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d != null) m *= d.wear;
        }
        return tenant != null ? m * tenant.wearMult() : m * TenantRules.VACANT_WEAR;
    }

    /** Adds a plain dated line to the home's log. */
    public void addLog(String text) {
        addLog(text, null, "");
    }

    /**
     * Adds a dated line to the home's log, keeping the last 25.
     *
     * @param good green (true), red (false) or plain (null)
     * @param colored the start of the text that is shown in that color
     */
    public void addLog(String text, Boolean good, String colored) {
        addLog(text, good, colored, null);
    }

    /**
     * 2.13.0: the same, with what the event did ({@link Effects}), kept as a fifth part "+Decor +2|-Condition -3%".
     */
    public void addLog(String text, Boolean good, String colored, List<String> effects) {
        String date = "";
        try {
            date = Global.getSector().getClock().getShortDate();
        } catch (Throwable ignored) {
        }
        String flag = good == null ? " " : (good ? "+" : "-");
        String c = colored == null || !text.startsWith(colored) ? "" : colored;
        log().add(flag + "	" + date + "	" + c + "	" + text.substring(c.length())
                + (effects == null || effects.isEmpty() ? "" : "	" + String.join("|", effects)));
        while (log().size() > 25) log().remove(0);
    }

    public Tier tier() {
        Tier t = TierTable.get(tierId);
        return t != null ? t : TierTable.all().get(0);
    }

    /** The rent setting (2.12.0: leases are gone, so a change counts at once). */
    public RentSetting setting() {
        if (setting == null) setting = RentSetting.NORMAL;
        return setting;
    }

    // ---- 1.12.0 ----

    /** Leases, removed in 2.12.0. Unused: kept so older saves load. */
    public int leaseTerm;
    public boolean leaseSet;
    /** A question waiting for the player's answer (LLS-32), or null. */
    public Decision decision;
    /** Outcomes still to come from earlier answers. Null on older saves. */
    public List<Decision> later;

    public List<Decision> later() {
        if (later == null) later = new ArrayList<>();
        return later;
    }

    /** The market, or null when it is gone. */
    public MarketAPI market() {
        MarketAPI m = Global.getSector().getEconomy().getMarket(marketId);
        if (m == null || m.isPlanetConditionMarketOnly() || !m.isInEconomy()) return null;
        return m;
    }

    public boolean renamed() {
        return firstName != null;
    }

    /** Gives the home your own name, or its first one back with an empty text. */
    public void rename(String text) {
        String n = text == null ? "" : text.trim();
        String first = firstName != null ? firstName : shortName();
        if (n.isEmpty() || n.equals(first)) {
            if (firstName != null) name = firstName;
            firstName = null;
            return;
        }
        firstName = first;
        name = n;
    }

    /** "Leafy Cottage", or the tier name for an unnamed home. */
    public String shortName() {
        return name != null && !name.isEmpty() ? name : tier().name;
    }

    /** "Leafy Cottage on Jangala", or the tier name for an unnamed home. */
    public String displayName() {
        MarketAPI m = market();
        return shortName() + " on " + (m != null ? m.getName() : marketName);
    }

    /** Value at full condition, at today's market, with the decor bonus. */
    public float fullValue() {
        return fullValue(true);
    }

    public float fullValue(boolean withFurniture) {
        float v = valueBeforeUpgrades(withFurniture);
        MarketAPI m = market();
        List<String> f = features(false);
        float flat = 0f;
        // 1.17.0: the flat value of a renovation follows the share of its price that was paid (Installed.paid).
        for (Installed i : upgrades()) {
            if (i.furniture || PropertyStats.noUse(landlordsector.data.Upgrades.get(i.id), m, f)) continue;
            float one = landlordsector.data.Upgrades.flatValue(java.util.Collections.singletonList(i.id), v);
            flat += i.paid == null ? one : one * Math.max(0f, Math.min(1f, i.paid));
        }
        return v + flat;
    }

    /** The full value without the flat value some upgrades add (0.5.0). */
    public float valueBeforeUpgrades(boolean withFurniture) {
        MarketAPI m = market();
        float mult = m != null ? Surroundings.homeMult(m, neighbor) : Pricing.MULT_MIN;
        return basePrice * mult * drift * Pricing.decorValueMult(decor(withFurniture)) * traitPrice();
    }

    public PropertyStats stats() {
        return PropertyStats.of(this);
    }

    public float value() {
        return Pricing.value(fullValue(), condition, condemned, TierTable.economy().landValue);
    }

    /** Next month's rent at today's numbers (1.12.3: rent pays no tariff). */
    /**
     * 1.18.0 (Andrzej: "dynamically update the rent value if you switch from normal to greedy, free"): the rent a
     * tenant pays at this setting, with or without a tenant now. 0 for your own home, a condemned one or a lost colony.
     */
    public float rentAt(RentSetting s) {
        MarketAPI m = market();
        if (m == null || playerHome || condemned || s == null) return 0f;
        return Pricing.rent(fullValue(), tier().rentShare, s.rentMult, condition,
                Settings.rentMult() * RuleHooks.rentMult());
    }

    /** 1.18.0: everything paid for this home: price, upgrades, repairs, tenants and services, mortgage interest. */
    public float invested() {
        return paidPrice + spentUpgrades + spentRepairs + spentTenants + loanInterest;
    }

    public float expectedRent() {
        MarketAPI m = market();
        if (m == null || !isRented() || MarketRules.hostile(m)) return 0f;
        float gross = Pricing.rent(fullValue(), tier().rentShare, setting().rentMult, condition,
                Settings.rentMult() * RuleHooks.rentMult());
        return gross;
    }

    public float repairCost() {
        int marks = 0;
        for (String id : traits()) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d != null && d.mark) marks++;
        }
        if (condition >= 0.999f && !condemned && marks == 0) return 0f;
        // 0.5.0: cleaning off a mark (Graffiti, Dirty) costs 1% of the value, at least 100.
        float clean = marks * Math.max(100f, fullValue() * 0.01f);
        return (Pricing.repairCost(fullValue(), condition, TierTable.economy().repairFullCost) + clean)
                * RuleHooks.repairMult();
    }

    /** True when repairs would clean off Graffiti or dirt (0.5.0). */
    public boolean hasMarks() {
        for (String id : traits()) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d != null && d.mark) return true;
        }
        return false;
    }

    /** What a sale pays after the broker fee, furniture left in. */
    public float saleValue() {
        return saleValue(true);
    }

    /**
     * What a sale pays after the broker fee (1.12.3: no tariff on sales). Sold empty, the furniture comes back to the player and
     * its decor no longer counts; sold furnished, the buyer also pays for the furniture (0.4.0).
     */
    public float saleValue(boolean furnished) {
        float v = Pricing.value(fullValue(furnished), condition, condemned, TierTable.economy().landValue);
        float pay = v * Math.max(0f, 1f - TierTable.economy().brokerFee);
        return furnished ? pay + furnitureValue() : pay;
    }
}
