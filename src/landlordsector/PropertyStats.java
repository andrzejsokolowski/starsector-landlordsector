package landlordsector;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Industries;

import landlordsector.data.ConditionTable;
import landlordsector.data.Environment;
import landlordsector.data.HouseTraits;
import landlordsector.data.Levels;
import landlordsector.data.TenantTraits;

/** The stat sheet of one home, owned or for sale, worked out from its market right now. */
public final class PropertyStats {

    /** A line explaining part of a tenant's happiness. good: green, false: red, null: plain. */
    public static final class Note {
        public final String text;
        public final Boolean good;
        /** Parts of the text in their own color: {part, "+" / "-" / null, part, color, ...}. */
        public final String[] hl;

        Note(String text, Boolean good, String... hl) {
            this.text = text;
            this.good = good;
            this.hl = hl;
        }

        /** As a tooltip line: {text, color, part, color, ...}. */
        public String[] line() {
            String[] out = new String[2 + hl.length];
            out[0] = text;
            out[1] = good == null ? null : (good ? "+" : "-");
            System.arraycopy(hl, 0, out, 2, hl.length);
            return out;
        }
    }

    public float comfort;
    public float decor;
    /** The tenant's happiness, or the happiness an average tenant would have when there is none. */
    public float happiness;
    public float security;
    public float marketMult;
    /** S+, S, A, B, C, D, E or F. */
    public String grade = "F";
    /** Why the location got its grade, for example "size 6, stability 7, habitable, mild climate". */
    public String gradeReason = "";
    /**
     * What makes up the grade, for its tooltip: {text, "+" / "-" / null}. Every price factor, then every market
     * condition with its effects (Andrzej, 0.3.3: the conditions with details in a tooltip on the grade letter).
     */
    public final List<String[]> gradeLines = new ArrayList<>();
    /** What makes up each stat, for the tooltips on their bars: {text, "+" / "-" / null}. */
    public final List<String[]> comfortLines = new ArrayList<>();
    public final List<String[]> decorLines = new ArrayList<>();
    public final List<String[]> happinessLines = new ArrayList<>();
    public final List<String[]> securityLines = new ArrayList<>();
    /** The world, for example "Arid world" or "Station". */
    public String world = "";
    /** 0.4.0: the tenant's health, or an average tenant's when there is none. */
    public float health;
    public final List<String[]> healthLines = new ArrayList<>();
    /** 0.5.0: environment scores (Commute, Air, Noise) 0 to 100 by id, and what makes each up. */
    public final java.util.Map<String, Float> env = new java.util.LinkedHashMap<>();
    public final java.util.Map<String, List<String[]>> envLines = new java.util.LinkedHashMap<>();
    /** 0.5.0: "Next to Mining" or "Next to nothing", and what that building does. */
    public String nextTo = "Residential area";
    /** 0.6.0: the Area row, "Heavy Batteries" or "Residential". */
    public String area = "Residential";
    /** 1.5.0: the world's own housing from worlds.json (its name and line), or null on other markets. */
    public String loreName, loreLine;
    public Environment.Neighbor neighbor = Environment.of(null, null);
    public final List<String[]> neighborLines = new ArrayList<>();
    /** 0.4.0: home levels after traits and upgrades, 0 to 3, by level id, and what makes each up. */
    public final java.util.Map<String, Integer> levels = new java.util.LinkedHashMap<>();
    public final java.util.Map<String, List<String[]>> levelLines = new java.util.LinkedHashMap<>();
    /** Likes, dislikes and rent the tenant cannot afford. Empty without a tenant. */
    public final List<Note> notes = new ArrayList<>();

    private PropertyStats() {
    }

    /** The home with its own tenant (or none). Its traits and finished upgrades count alike (0.4.0). */
    public static PropertyStats of(Property p) {
        return of(p.tier(), p.market(), climate(p.climateId), p.condition, setting(p), p.features(), p.decorRaw(true),
                p.tenant, p.neighbor, p.id);
    }

    /** The home as it would be with this tenant moving in. */
    public static PropertyStats withTenant(Property p, Tenant t) {
        return of(p.tier(), p.market(), climate(p.climateId), p.condition, setting(p), p.features(), p.decorRaw(true), t,
                p.neighbor, p.id);
    }

    /** 1.2.0: the player's own home has no rent, so its rent setting does nothing. */
    private static RentSetting setting(Property p) {
        return p.playerHome ? RentSetting.NORMAL : p.setting();
    }

    /** A home for sale: new, at Normal rent, no tenant. */
    public static PropertyStats of(Listing l, MarketAPI market) {
        Tier t = TierTable.get(l.tierId);
        if (t == null) t = TierTable.all().get(0);
        List<String> features = l.features();
        float decor = t.decor;
        for (String id : features) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d != null) decor += d.decor;
        }
        return of(t, market, climate(l.climateId), l.condition(), RentSetting.NORMAL, features, decor, null,
                l.neighbor, l.id);
    }

    public static PropertyStats of(Tier tier, MarketAPI m, Climate climate, float condition, RentSetting setting,
            List<String> houseTraits, float decor, Tenant tenant) {
        return of(tier, m, climate, condition, setting, houseTraits, decor, tenant, null);
    }

    public static PropertyStats of(Tier tier, MarketAPI m, Climate climate, float condition, RentSetting setting,
            List<String> houseTraits, float decor, Tenant tenant, String neighborId) {
        return of(tier, m, climate, condition, setting, houseTraits, decor, tenant, neighborId, null);
    }

    /** homeId (1.0.1): the home's own id, for the scores each home rolls (the commute). */
    public static PropertyStats of(Tier tier, MarketAPI m, Climate climate, float condition, RentSetting setting,
            List<String> houseTraits, float decor, Tenant tenant, String neighborId, String homeId) {
        PropertyStats s = new PropertyStats();
        s.decor = Pricing.clamp(decor, 0f, 100f);
        float tierDecor = Pricing.clamp(tier.decor, 0f, 100f);
        // Andrzej, 0.5.0: "Studio baseline decor", not "Comes with a studio".
        s.decorLines.add(new String[] {tier.name + " baseline decor: " + Math.round(tierDecor), null});
        float featureDecor = 0f;
        for (String id : houseTraits) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d == null || d.decor == 0f) continue;
            featureDecor += d.decor;
            s.decorLines.add(effect(d.name, d.decor, d.good));
        }
        float extra = decor - tierDecor - featureDecor;
        if (Math.abs(extra) >= 0.5f) s.decorLines.add(effect("Added by tenants and events", extra, null));
        if (decor < -0.5f) s.decorLines.add(new String[] {"Decor can't go below 0.", null});
        s.decorLines.add(new String[] {"Decor raises the home's value and makes tenants happier. A bare home makes"
                + " them unhappy.", null});
        float traitComfort = 0f, traitHappy = 0f, traitSecurity = 0f;
        List<String[]> traitComfortLines = new ArrayList<>(), traitHappyLines = new ArrayList<>(),
                traitSecurityLines = new ArrayList<>();
        for (String id : houseTraits) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d == null) continue;
            traitComfort += d.comfort;
            traitHappy += d.happiness;
            traitSecurity += d.security;
            if (d.comfort != 0f) traitComfortLines.add(effect(d.name, d.comfort, d.good));
            if (d.happiness != 0f) traitHappyLines.add(effect(d.name, d.happiness, d.good));
            if (d.security != 0f) traitSecurityLines.add(effect(d.name, d.security, d.good));
        }
        if (m == null) {
            s.comfort = Pricing.clamp(tier.comfort * 0.5f + traitComfort, 0f, 100f);
            s.happiness = Pricing.happiness(s.comfort, s.decor, setting.happiness, condition);
            s.world = "Lost";
            s.gradeReason = "the colony is gone";
            health(s, houseTraits, condition, tenant);
            return s;
        }
        Set<String> conds = Tenants.conditions(m);
        s.neighbor = Surroundings.neighbor(m, neighborId);
        s.nextTo = Surroundings.nextTo(m, neighborId);
        s.area = Surroundings.area(m, neighborId);
        levels(s, m, conds, houseTraits);
        environment(s, m, conds, houseTraits, climate == Climate.STATION, homeId);
        float condComfort = 0f, condHappy = 0f, condSecurity = 0f;
        List<String[]> condComfortLines = new ArrayList<>(), condHappyLines = new ArrayList<>(),
                condSecurityLines = new ArrayList<>(), condPriceLines = new ArrayList<>();
        for (ConditionTable.Effect e : MarketRules.effects(m)) {
            condComfort += e.comfort;
            condHappy += e.happiness;
            condSecurity += e.security;
            String name = conditionName(m, e.id);
            if (Math.abs(e.price - 1f) > 0.001f) {
                condPriceLines.add(new String[] {name + ": x" + two(e.price), null, "x" + two(e.price),
                        e.price > 1f ? "+" : "-"});
            }
            if (Math.abs(e.comfort) >= 0.5f) condComfortLines.add(effect(name, e.comfort, null));
            if (Math.abs(e.happiness) >= 0.5f) condHappyLines.add(effect(name, e.happiness, null));
            if (Math.abs(e.security) >= 0.5f) condSecurityLines.add(effect(name, e.security, null));
        }

        boolean habitable = conds.contains(Conditions.HABITABLE);
        boolean mild = conds.contains(Conditions.MILD_CLIMATE);
        boolean pollution = conds.contains(Conditions.POLLUTION);
        boolean pirates = conds.contains(Conditions.PIRATE_ACTIVITY);
        // 1.15.1: active, disrupted or sleeper Luddic Path cells count 1, 0.5 or 0.
        float pathers = conds.contains(Conditions.PATHER_CELLS) ? PatherCells.threat(m) : 0f;
        float hazard = m.getHazardValue();

        // Comfort. A trait like Geothermal takes the cold (or the heat) of the world off this one home.
        float offset = HouseTraits.hazardOffset(houseTraits, conds);
        float homeHazard = hazard - offset;
        float unworn = Pricing.comfort(tier.comfort, climate, habitable, mild, pollution, homeHazard, 1f);
        float worn = Pricing.comfort(tier.comfort, climate, habitable, mild, pollution, homeHazard, condition);
        s.comfort = Pricing.clamp(worn + condComfort + traitComfort, 0f, 100f);
        s.comfortLines.add(new String[] {tier.name + ": " + Math.round(tier.comfort), null});
        float hz = Pricing.clamp((1f - homeHazard) * 20f, -40f, 12f);
        if (Math.abs(hz) >= 0.5f) s.comfortLines.add(effect("Hazard " + Math.round(homeHazard * 100f) + "%", hz, null));
        for (String id : houseTraits) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d == null) continue;
            for (java.util.Map.Entry<String, Float> c : d.cancels.entrySet()) {
                if (!conds.contains(c.getKey())) continue;
                String cn = conditionName(m, c.getKey());
                s.comfortLines.add(new String[] {d.name + ": cancels " + cn + " (hazard -"
                        + Math.round(c.getValue() * 100f) + "%)", null, d.name, d.good ? "+" : "-"});
            }
        }
        if (mild) s.comfortLines.add(effect("Mild climate", 5f, null));
        if (habitable) s.comfortLines.add(effect("Habitable world", 5f, null));
        if (pollution) s.comfortLines.add(effect("Pollution", -10f, null));
        if (climate == Climate.STATION) s.comfortLines.add(effect("Station life", -5f, null));
        if (unworn - worn >= 0.5f) {
            s.comfortLines.add(effect("Wear (condition " + Math.round(condition * 100f) + "%)", worn - unworn, null));
        }
        s.comfortLines.addAll(condComfortLines);
        s.comfortLines.addAll(traitComfortLines);
        s.comfortLines.add(new String[] {"Makes tenants happier.", null});

        // Security.
        float stab = m.getStabilityValue();
        float mil = military(m), def = defenses(m);
        s.security = Pricing.clamp(Pricing.security(stab, mil, def, pirates, pathers) + condSecurity + traitSecurity
                + s.neighbor.security, 0f, 100f);
        s.securityLines.add(effect("Stability " + Math.round(stab), Pricing.clamp(stab, 0f, 10f) * 6f, null));
        if (mil > 0f) s.securityLines.add(effect(industryName(m, MILITARY), mil, null));
        if (def > 0f) s.securityLines.add(effect(industryName(m, DEFENSES), def, null));
        if (pirates) s.securityLines.add(effect(conditionName(m, Conditions.PIRATE_ACTIVITY), -15f, null));
        if (pathers > 0f) {
            s.securityLines.add(effect(conditionName(m, Conditions.PATHER_CELLS), -Pricing.patherSecurity(pathers), null));
        }
        s.securityLines.addAll(condSecurityLines);
        if (Math.abs(s.neighbor.security) >= 0.5f) s.securityLines.add(effect(s.nextTo, s.neighbor.security, null));
        s.securityLines.addAll(traitSecurityLines);
        s.securityLines.add(new String[] {"Fewer break-ins, muggings and raid damage. Every tenant feels better in a"
                + " safe home.", null});

        // Happiness of the home, then the tenant's own part.
        float safe = Pricing.securityHappiness(s.security, false);
        float home = Pricing.happiness(s.comfort, s.decor, setting.happiness, condition) + condHappy + traitHappy
                + safe + s.neighbor.happiness;
        s.happiness = Pricing.clamp(home, 0f, 100f);
        s.happinessLines.add(new String[] {"Base: 50", null});
        s.happinessLines.add(effect("Comfort " + Math.round(s.comfort), (s.comfort - 50f) * 0.4f, null));
        s.happinessLines.add(effect("Decor " + Math.round(s.decor), Pricing.decorHappiness(s.decor), null));
        if (Math.abs(safe) >= 0.5f) {
            s.happinessLines.add(effect("Security " + Math.round(s.security) + (safe > 0f ? " (feels safe)"
                    : " (feels unsafe)"), safe, null));
        }
        if (setting.happiness != 0f) s.happinessLines.add(effect(setting.label + " rent", setting.happiness, null));
        s.happinessLines.add(effect("Condition " + Math.round(condition * 100f) + "%",
                (Pricing.clamp(condition, 0f, 1f) - 0.5f) * 40f, null));
        s.happinessLines.addAll(condHappyLines);
        if (Math.abs(s.neighbor.happiness) >= 0.5f) s.happinessLines.add(effect(s.nextTo, s.neighbor.happiness, null));
        s.happinessLines.addAll(traitHappyLines);
        // Environment (0.5.0): a short commute, clean air and a quiet street make tenants happier.
        for (Environment.Score sc : Environment.scores()) {
            float v = envEffect(sc, s.env.getOrDefault(sc.id, sc.neutral), sc.happiness);
            if (Math.abs(v) < 0.5f) continue;
            home += v;
            s.happinessLines.add(effect(graded(sc.name, Environment.letter(s.env.get(sc.id))), v, null));
        }
        // Home levels (0.4.0): every step of heat, cold or radiation costs happiness.
        for (Levels.Def ld : Levels.all()) {
            int lvl = s.levels.getOrDefault(ld.id, 0);
            float cost = TenantRules.levelCost(ld.happiness, lvl, 1f);
            if (Math.abs(cost) < 0.5f) continue;
            home += cost;
            s.happinessLines.add(effect(Levels.label(ld, lvl), cost, null));
        }
        s.happiness = Pricing.clamp(home, 0f, 100f);
        if (tenant != null) {
            s.happiness = tenantHappiness(s, home, tenant, setting, houseTraits, tier, safe, m);
            for (Note n : s.notes) s.happinessLines.add(n.line());
        }
        // 1.17.0: Rule Book's Grumpy Tenants / Happy Tenants (RuleHooks), not for your partner at home. The line
        // carries the rule's name.
        if (tenant == null || !tenant.isPartner()) {
            float ruled = RuleHooks.happiness(s.happiness);
            if (Math.abs(ruled - s.happiness) >= 0.5f) s.happinessLines.add(effect(RuleHooks.happinessLabel(),
                    ruled - s.happiness, null));
            s.happiness = ruled;
        }
        // Andrzej, 0.5.0: "Don't spoil the effects of high tenant happiness - make a general description".
        s.happinessLines.add(new String[] {tenant != null && tenant.isPartner() ? "A happy " + Family.noun(tenant)
                + " makes home a good place to come back to. An unhappy one may end things."
                : "A happy tenant looks after your home, and good things happen more often."
                + " An unhappy one causes trouble and may move out.", null});
        health(s, houseTraits, condition, tenant);

        // Location: only what sets the price (Andrzej, 0.3.6: security and the rest have their own tooltips).
        s.marketMult = Surroundings.homeMult(m, neighborId);
        s.grade = Pricing.grade(s.marketMult);
        float bare = Pricing.planetMult(hazard, false, false, false);
        factor(s, "Market size " + m.getSize(), Pricing.sizeMult(m.getSize()));
        factor(s, "Stability " + Math.round(stab), Pricing.stabilityMult(stab));
        factor(s, "Hazard " + Math.round(hazard * 100f) + "%", bare);
        if (habitable) factor(s, "Habitable world", Pricing.planetMult(hazard, true, false, false) / bare);
        if (mild) factor(s, "Mild climate", Pricing.planetMult(hazard, false, true, false) / bare);
        if (pollution) factor(s, "Pollution", Pricing.planetMult(hazard, false, false, true) / bare);
        if (pirates) factor(s, conditionName(m, Conditions.PIRATE_ACTIVITY), Pricing.dangerMult(true, false));
        if (pathers > 0f) factor(s, conditionName(m, Conditions.PATHER_CELLS), Pricing.dangerMult(false, pathers));
        s.gradeLines.addAll(condPriceLines);
        // 2.2.0: your colony's workplaces and supplies (Builds.appeal).
        for (Builds.Factor f : Builds.appeal(m)) factor(s, f.name, f.mult);
        if (Math.abs(s.neighbor.price - 1f) > 0.001f) factor(s, s.nextTo, s.neighbor.price);
        // 2.3.0: area upgrades built there (a park, a tram line).
        for (String id : Builds.areasAt(m, neighborId)) {
            landlordsector.data.Areas.Def a = landlordsector.data.Areas.get(id);
            if (a != null && Math.abs(a.price - 1f) > 0.001f) factor(s, a.near, a.price);
        }
        String total = "Location multiplier: x" + two(s.marketMult);
        if (s.marketMult <= Pricing.MULT_MIN + 0.001f || s.marketMult >= Pricing.MULT_MAX - 0.001f) {
            total += " (the limit)";
        }
        s.gradeLines.add(new String[] {total, null});

        s.world = worldName(m);
        landlordsector.data.Worlds.Def lore = landlordsector.data.Worlds.get(m.getId());
        if (lore != null) {
            s.loreName = lore.name;
            s.loreLine = lore.line;
        }
        return s;
    }

    /** "Barren-Desert World", "Station". */
    public static String worldName(MarketAPI m) {
        Climate climate = Climate.of(m);
        PlanetAPI planet = m.getPlanetEntity();
        if (climate == Climate.STATION || planet == null) return "Station";
        String name = planet.getTypeNameWithWorld();
        return name == null || name.isEmpty() ? climate.label : name;
    }

    private static float tenantHappiness(PropertyStats s, float home, Tenant t, RentSetting setting,
            List<String> houseTraits, Tier tier, float safe, MarketAPI m) {
        Set<String> tags = HouseTraits.tags(houseTraits);
        // 0.5.0: the neighbour's tags count for this home, the colony's for every home on it (police, spying).
        Set<String> nextTags = s.neighbor.tags;
        Set<String> colony = Surroundings.colonyTags(m);
        tags.addAll(nextTags);
        tags.addAll(colony);
        int liked = 0, disliked = 0;
        // 1.15.2: each thing a trait likes or hates counts once. Leafy carries garden and plants, and a Gardener
        // likes both: that is one +8, not two (found in Landlordsector Renewed, LLS-47).
        Set<String> counted = new java.util.HashSet<>();
        for (String id : t.traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d == null) continue;
            String dc = d.good == null ? null : (d.good ? "+" : "-");
            if (d.happiness != 0f) {
                String num = signed(d.happiness);
                s.notes.add(new Note(d.name + ": " + num, null, d.name, dc, num, d.happiness > 0f ? "+" : "-"));
            }
            counted.clear();
            for (String tag : d.likes) {
                if (!tags.contains(tag)) continue;
                HouseTraits.Def h = traitWithTag(tag, houseTraits);
                String hn = h != null ? h.name : source(m, s, tag);
                if (!counted.add(hn)) continue;
                liked++;
                s.notes.add(new Note(d.name + ": likes " + what(h, hn) + " (+" + Math.round(TenantRules.LIKE) + ")", null,
                        d.name, dc, "likes", "+", hn, h == null ? null : (h.good ? "+" : "-")));
            }
            counted.clear();
            for (String tag : d.dislikes) {
                if (!tags.contains(tag)) continue;
                HouseTraits.Def h = traitWithTag(tag, houseTraits);
                String hn = h != null ? h.name : source(m, s, tag);
                if (!counted.add(hn)) continue;
                disliked++;
                s.notes.add(new Note(d.name + ": hates " + what(h, hn) + " (-" + Math.round(TenantRules.DISLIKE) + ")",
                        null, d.name, dc, "hates", "-", hn, h == null ? null : (h.good ? "+" : "-")));
            }
        }
        // Home levels bother some tenants more or less (0.4.0): Loves heat does not mind heat, Quiet hates noise.
        float levelExtra = 0f;
        for (String id : t.traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d == null) continue;
            String dc = d.good == null ? null : (d.good ? "+" : "-");
            for (java.util.Map.Entry<String, Float> e : d.levels.entrySet()) {
                Environment.Score sc = Environment.score(e.getKey());
                if (sc != null) {
                    // 0.5.0: Works from home does not care about the commute, Quiet minds the noise twice.
                    float base = envEffect(sc, s.env.getOrDefault(sc.id, sc.neutral), sc.happiness);
                    float extra = base * (e.getValue() - 1f);
                    if (Math.abs(extra) < 0.5f) continue;
                    levelExtra += extra;
                    String num = signed(extra);
                    s.notes.add(new Note(d.name + ": " + sc.name + (e.getValue() < 1f ? " matters less to them"
                            : " matters more to them") + " (" + num + ")", null, d.name, dc, num, extra > 0f ? "+" : "-"));
                    continue;
                }
                Levels.Def ld = Levels.get(e.getKey());
                if (ld == null) continue;
                float extra = ld.happiness * s.levels.getOrDefault(ld.id, 0) * (e.getValue() - 1f);
                if (Math.abs(extra) < 0.5f) continue;
                levelExtra += extra;
                String num = signed(extra);
                s.notes.add(new Note(d.name + ": " + ld.name + (extra > 0f ? " bothers them less" : " bothers them more")
                        + " (" + num + ")", null, d.name, dc, num, extra > 0f ? "+" : "-"));
            }
        }
        // Kids' upgrades count only for families (0.4.0).
        if (t.hasKids()) {
            for (String id : houseTraits) {
                HouseTraits.Def h = HouseTraits.get(id);
                if (h == null || Math.abs(h.kidsHappiness()) < 0.5f) continue;
                levelExtra += h.kidsHappiness();
                String num = signed(h.kidsHappiness());
                s.notes.add(new Note(h.name + ": the kids " + (h.kidsHappiness() > 0f ? "love it" : "hate it") + " ("
                        + num + ")", null, h.name, "+", num, h.kidsHappiness() > 0f ? "+" : "-"));
            }
        }
        float flip = 0f;
        if (t.isPartner()) {
            // 1.2.0: your partner pays no rent, but misses you (Andrzej: "Last visited: X days ago").
            int days = Math.round(Family.daysSince(t.lastVisit));
            float away = Family.visitPenalty(days);
            String when = days <= 0 ? "today" : (days == 1 ? "yesterday" : days + " days ago");
            String num = away >= 0.5f ? " (-" + Math.round(away) + ")" : "";
            s.notes.add(new Note("Last visited: " + when + num, away >= 0.5f ? Boolean.FALSE : null));
            if (t.mood >= 5f) s.notes.add(new Note("In a good mood (+" + Math.round(t.mood) + ")", true));
            if (t.mood <= -5f) s.notes.add(new Note("In a bad mood (" + Math.round(t.mood) + ")", false));
            // 1.8.0 (Andrzej): babies and toddlers wear your spouse out, a child less so, a teen helps or burdens.
            for (Object[] b : Kids.burden(t)) {
                float v = (Float) b[1];
                levelExtra += v;
                s.notes.add(new Note(b[0] + " (" + signed(v) + ")", v > 0f));
            }
            // 1.16.0 (LLS-46, from Landlordsector Renewed): +30 for the first 6 months, fading out by a cycle.
            float love = Math.round(Partners.newLove(t));
            if (love >= 1f) {
                levelExtra += love;
                s.notes.add(new Note("New relationship energy (+" + Math.round(love) + ")", true));
            }
            return TenantRules.tenantHappiness(home, t.traitHappiness() + levelExtra, liked, disliked, away, t.mood);
        }
        int shift = t.homeShift();
        float price = TenantRules.pricePenalty(tier.index, setting, t.wealth, shift);
        float beneath = TenantRules.beneathPenalty(tier.index, t.wealth, shift, setting);
        String first = t.firstName();
        String want = "Desired home size: " + desiredTier(t.wealth, shift) + ". ";
        String here = article(tier.name.toLowerCase());
        if (price > 0f) {
            String text;
            if (tier.index > Math.max(TenantRules.fitTier(t.wealth), TenantRules.desiredTier(t.wealth, shift))) {
                text = want + first + " thinks " + here + " is too big"
                        + (TenantRules.settingShift(setting) > 0f ? " at " + setting.label + " rent" : "")
                        + (price >= TenantRules.CANT_AFFORD ? " and can't pay for it" : "");
            } else {
                text = first + " thinks " + setting.label + " rent is too high";
            }
            s.notes.add(new Note(text + " (-" + Math.round(price) + ")", false));
        }
        if (beneath > 0f) {
            s.notes.add(new Note(want + first + " thinks " + here + " is too small (-" + Math.round(beneath) + ")",
                    false));
        }
        // 1.12.0 (LLS-33): a lease makes a tenant feel settled; the longer, the more.
        float settled = Leases.happiness(t);
        if (settled >= 0.5f) {
            flip += settled;
            s.notes.add(new Note((t.openEnded ? "Has an open-ended lease" : "Signed a " + t.leaseMonths + "-month lease")
                    + " (+" + Math.round(settled) + ")", true));
        }
        if (t.mood >= 5f) s.notes.add(new Note("In a good mood (+" + Math.round(t.mood) + ")", true));
        if (t.mood <= -5f) s.notes.add(new Note("In a bad mood (" + Math.round(t.mood) + ")", false));
        return TenantRules.tenantHappiness(home, t.traitHappiness() + flip + levelExtra, liked, disliked,
                price + beneath, t.mood);
    }

    /**
     * Home levels (0.4.0): what the place gives (conditions, buildings, market size), then what traits and upgrades
     * change, each as a tooltip line naming its source.
     */
    private static void levels(PropertyStats s, MarketAPI m, Set<String> conds, List<String> houseTraits) {
        for (Levels.Def ld : Levels.all()) {
            List<String[]> lines = new ArrayList<>();
            float v = 0f;
            for (java.util.Map.Entry<String, Float> e : ld.conditions.entrySet()) {
                if (!conds.contains(e.getKey())) continue;
                v += e.getValue();
                lines.add(levelLine(conditionName(m, e.getKey()), ld, e.getValue(), false));
            }
            for (java.util.Map.Entry<String, Float> e : ld.industries.entrySet()) {
                if (!m.hasIndustry(e.getKey())) continue;
                v += e.getValue();
                lines.add(levelLine(industryName(m, new String[] {e.getKey()}), ld, e.getValue(), false));
            }
            int size = Levels.sizeLevel(ld, m.getSize());
            if (size != 0) {
                v += size;
                lines.add(levelLine("Market size " + m.getSize(), ld, size, false));
            }
            for (String id : houseTraits) {
                HouseTraits.Def d = HouseTraits.get(id);
                if (d == null) continue;
                Float w = d.levels.get(ld.id);
                if (w == null || w == 0f) continue;
                v += Levels.severity(ld, w);
                lines.add(levelLine(d.name, ld, w, true));
            }
            int lvl = Levels.clamp(v);
            s.levels.put(ld.id, lvl);
            String per = "";
            if (ld.happiness != 0f) per += Math.round(-ld.happiness) + " happiness";
            if (ld.health != 0f) per += (per.isEmpty() ? "" : " and ") + Math.round(-ld.health) + " health";
            if (!per.isEmpty()) lines.add(new String[] {"Each step costs the tenant " + per + ".", null});
            // 0.7.1 (Andrzej): no "Nothing here changes it." line when nothing changes the level.
            s.levelLines.put(ld.id, lines);
        }
    }

    /**
     * 1.0.1: a home's level of heat, cold or radiation from its world and its house traits alone, before upgrades
     * and furniture.
     */
    public static int baseLevel(MarketAPI m, List<String> features, Levels.Def ld) {
        if (m == null || ld == null) return 0;
        float v = Levels.fromPlace(ld, Tenants.conditions(m), m.getSize(), m::hasIndustry);
        if (features != null) {
            for (String id : features) {
                if (landlordsector.data.Upgrades.get(id) != null) continue;
                HouseTraits.Def d = HouseTraits.get(id);
                if (d == null) continue;
                Float w = d.levels.get(ld.id);
                if (w != null && w != 0f) v += Levels.severity(ld, w);
            }
        }
        return Levels.clamp(v);
    }

    /**
     * 1.0.1 (Andrzej: "No point having heated floors as a selling point on a hot planet"): true when an upgrade made
     * to lower heat, cold or radiation goes into a home where no tenant could want it. Such upgrades are not offered
     * and add nothing to the value. An upgrade that also does something else (Better insulation is quieter too)
     * stays. 1.2.1 (Andrzej: "a temperature of 0 should still keep the upgrade for heated floors - There are tenants
     * who would like it ... Only when noone can see any reason to (like very hot world + heated floors)"): warming
     * goes only where it is very hot (Heat 2 or more), cooling only where it is very cold; radiation shielding only
     * where there is no radiation at all, since no tenant wants radiation.
     */
    public static boolean noUse(landlordsector.data.Upgrades.Def u, MarketAPI m, List<String> features) {
        if (u == null || m == null) return false;
        HouseTraits.Def fx = u.effects;
        if (!fx.env.isEmpty() || fx.happiness != 0f || fx.health != 0f || fx.security != 0f || !fx.events.isEmpty()
                || !fx.kids.isEmpty() || !fx.cancels.isEmpty() || fx.wear != 1f
                || !u.fixes.isEmpty()) {
            return false;
        }
        boolean lowers = false;
        for (java.util.Map.Entry<String, Float> e : u.effects.levels.entrySet()) {
            Levels.Def ld = Levels.get(e.getKey());
            if (ld == null || !Levels.helps(ld, e.getValue())) continue;
            lowers = true;
            if (baseLevel(m, features, ld) > 0) return false;
            String opposite = "cold".equals(ld.id) ? "heat" : ("heat".equals(ld.id) ? "cold" : null);
            if (opposite != null && baseLevel(m, features, Levels.get(opposite)) < 2) return false;
        }
        return lowers;
    }

    /** "Very hot: Heat +2" from the place, or "Air conditioning: Heat -1" from a trait or upgrade, colored by help. */
    private static String[] levelLine(String source, Levels.Def ld, float amount, boolean written) {
        float sev = written ? Levels.severity(ld, amount) : amount;
        float shown = written ? amount : (ld.better ? -amount : amount);
        String change = Levels.change(ld, shown);
        return new String[] {source + ": " + change, null, change, sev < 0f ? "+" : "-"};
    }

    /**
     * Health (0.4.0): a base, minus what each home level and a worn home cost, plus traits and upgrades (kids'
     * effects only for families). Tenant traits change how much each level costs them.
     */
    private static void health(PropertyStats s, List<String> houseTraits, float condition, Tenant t) {
        float h = Levels.baseHealth();
        s.healthLines.add(new String[] {"Base: " + Math.round(h), null});
        float costMult = t != null ? t.healthCost() : 1f;
        for (Levels.Def ld : Levels.all()) {
            int lvl = s.levels.getOrDefault(ld.id, 0);
            float mult = (t != null ? t.levelMult(ld.id) : 1f) * costMult;
            float cost = TenantRules.levelCost(ld.health, lvl, mult);
            if (Math.abs(cost) < 0.5f) continue;
            h += cost;
            s.healthLines.add(effect(Levels.label(ld, lvl), cost, null));
        }
        for (Environment.Score sc : Environment.scores()) {
            if (!s.env.containsKey(sc.id)) continue;
            float mult = t != null ? t.levelMult(sc.id) : 1f;
            float v = envEffect(sc, s.env.get(sc.id), sc.health) * mult;
            if (v < 0f) v *= costMult;
            if (Math.abs(v) < 0.5f) continue;
            h += v;
            s.healthLines.add(effect(graded(sc.name, Environment.letter(s.env.get(sc.id))), v, null));
        }
        if (Math.abs(s.neighbor.health) >= 0.5f) {
            h += s.neighbor.health;
            s.healthLines.add(effect(s.nextTo, s.neighbor.health, null));
        }
        float worn = TenantRules.wornHealth(condition, Levels.wornHealth()) * costMult;
        if (Math.abs(worn) >= 0.5f) {
            h += worn;
            s.healthLines.add(effect("Worn home (condition " + Math.round(condition * 100f) + "%)", worn, null));
        }
        boolean kids = t != null && t.hasKids();
        for (String id : houseTraits) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d == null) continue;
            if (d.health != 0f) {
                h += d.health;
                s.healthLines.add(effect(d.name, d.health, d.good));
            }
            if (kids && d.kidsHealth() != 0f) {
                h += d.kidsHealth();
                s.healthLines.add(effect(d.name + " (kids)", d.kidsHealth(), d.good));
            }
        }
        if (t != null) {
            for (String id : t.traits()) {
                TenantTraits.Def d = TenantTraits.get(id);
                if (d == null) continue;
                String dc = d.good == null ? null : (d.good ? "+" : "-");
                if (d.health != 0f) {
                    h += d.health;
                    s.healthLines.add(new String[] {d.name + ": " + signed(d.health), null, d.name, dc, signed(d.health),
                            d.health > 0f ? "+" : "-"});
                }
                if (d.healthCost != 1f) {
                    s.healthLines.add(new String[] {d.name + ": health losses x" + two(d.healthCost), null, d.name,
                            dc});
                }
                for (java.util.Map.Entry<String, Float> e : d.levels.entrySet()) {
                    Levels.Def ld = Levels.get(e.getKey());
                    if (ld == null || ld.health == 0f || s.levels.getOrDefault(ld.id, 0) == 0) continue;
                    // The level's own line above already counts this multiplier.
                    s.healthLines.add(new String[] {d.name + ": " + ld.name + " costs x" + two(e.getValue()), null,
                            d.name, dc});
                }
            }
        }
        s.health = Pricing.clamp(h, 0f, 100f);
        s.healthLines.add(new String[] {"Healthy tenants rarely fall ill. Poor health brings sickness, missed rent,"
                + " hospital stays or worse.", null});
    }

    /**
     * Environment (0.5.0): Commute, Air and Noise from 0 to 100. Each starts at its base, then the station, the
     * market's conditions, the building next door, the house traits and upgrades move it.
     */
    private static void environment(PropertyStats s, MarketAPI m, Set<String> conds, List<String> houseTraits,
            boolean station, String homeId) {
        for (Environment.Score sc : Environment.scores()) {
            List<String[]> lines = new ArrayList<>();
            float v = Environment.start(sc, homeId, s.neighbor);
            if (sc.rollMin >= 0f && homeId != null) {
                // 1.0.1: where the home sits on the colony, from the outskirts (0) to the center (50). 1.2.1 wording
                // (Andrzej: "Say normally: commute: +32 from proximity to city center").
                lines.add(new String[] {sc.name + ": +" + Math.round(v) + " from proximity to city center", null});
            } else {
                lines.add(new String[] {"Base: " + Math.round(v), null});
            }
            if (station && sc.station != 0f) {
                v += sc.station;
                lines.add(envLine("Station life", sc, sc.station));
            }
            for (java.util.Map.Entry<String, Float> e : sc.conditions.entrySet()) {
                if (!conds.contains(e.getKey()) || e.getValue() == 0f) continue;
                v += e.getValue();
                lines.add(envLine(conditionName(m, e.getKey()), sc, e.getValue()));
            }
            float n = s.neighbor.score(sc.id);
            if (n != 0f) {
                v += n;
                lines.add(envLine(s.nextTo, sc, n));
            }
            for (String id : houseTraits) {
                HouseTraits.Def d = HouseTraits.get(id);
                if (d == null) continue;
                Float w = d.env.get(sc.id);
                if (w == null || w == 0f) continue;
                v += w;
                lines.add(envLine(d.name, sc, w));
            }
            v = Environment.clamp(v);
            // 0.6.0 (Andrzej): a building anywhere on the colony can lift every home (the AoTD Maglev: S+ commute).
            for (java.util.Map.Entry<String, Float> o : Environment.overridesFor(sc.id,
                    Surroundings.buildings(m).keySet()).entrySet()) {
                if (v >= o.getValue()) continue;
                v = o.getValue();
                // 1.5.3 (Andrzej: the Maglev's "+35" is pointless when it sets the whole colony to S+): the lines
                // that led below the colony's floor no longer matter, only the building that sets it.
                lines.clear();
                lines.add(new String[] {industryName(m, new String[] {o.getKey()}) + " on this colony: "
                        + graded(sc.name, Environment.letter(v)), null, graded(sc.name, Environment.letter(v)), "+"});
            }
            s.env.put(sc.id, v);
            // Andrzej, 0.6.0: no "a better grade is better", only what it affects.
            String what = sc.happiness != 0f && sc.health != 0f ? "tenant health and happiness"
                    : (sc.health != 0f ? "tenant health" : "tenant happiness");
            lines.add(new String[] {sc.name + " affects " + what + ".", null});
            s.envLines.put(sc.id, lines);
        }
        Environment.Neighbor nb = s.neighbor;
        for (Environment.Score sc : Environment.scores()) {
            float d = nb.score(sc.id);
            if (d != 0f) s.neighborLines.add(new String[] {Environment.change(sc, d), d > 0f ? "+" : "-"});
        }
        if (Math.abs(nb.price - 1f) > 0.001f) {
            s.neighborLines.add(new String[] {"Location x" + two(nb.price), nb.price > 1f ? "+" : "-"});
        }
        if (nb.happiness != 0f) {
            s.neighborLines.add(new String[] {signed(nb.happiness) + " tenant happiness", nb.happiness > 0f ? "+" : "-"});
        }
        if (nb.security != 0f) {
            s.neighborLines.add(new String[] {signed(nb.security) + " security", nb.security > 0f ? "+" : "-"});
        }
        if (s.neighborLines.isEmpty()) s.neighborLines.add(new String[] {"Nothing nearby changes this home.", null});
        s.neighborLines.add(new String[] {"Every home sits next to one building on its colony, or in a residential"
                + " area.", null});
    }

    /** "Mining nearby: Louder (-25)", colored by help. */
    private static String[] envLine(String source, Environment.Score sc, float v) {
        String change = Environment.change(sc, v);
        return new String[] {source + ": " + change, null, change, v >= 0f ? "+" : "-"};
    }

    /** What a score does to happiness or health: per point away from its neutral value. */
    public static float envEffect(Environment.Score sc, float score, float perPoint) {
        return (score - sc.neutral) * perPoint;
    }

    /** Who carries a tag the tenant likes or hates: the building next door or one on the colony. */
    private static String source(MarketAPI m, PropertyStats s, String tag) {
        if (s.neighbor.tags.contains(tag)) return "the " + s.area + " nearby";
        String c = Surroundings.colonySource(m, tag);
        return c != null ? c + " on this colony" : tag;
    }

    /**
     * 0.6.0 (Andrzej: Lead lining showed "Radiation -2" on a world with no radiation): the levels an upgrade would
     * lower that this home does not have without it, as "No radiation in this home: no effect here." lines.
     */
    public static List<String[]> uselessHere(Property p, landlordsector.data.Upgrades.Def d) {
        List<String[]> out = new ArrayList<>();
        if (d.effects.levels.isEmpty() || p.market() == null) return out;
        List<String> without = new ArrayList<>(p.features());
        without.remove(d.id);
        PropertyStats s = of(p.tier(), p.market(), climate(p.climateId), p.condition, p.setting(), without,
                p.decorRaw(true), null, p.neighbor);
        for (java.util.Map.Entry<String, Float> e : d.effects.levels.entrySet()) {
            Levels.Def ld = Levels.get(e.getKey());
            if (ld == null || !Levels.helps(ld, e.getValue())) continue;
            if (s.levels.getOrDefault(ld.id, 0) == 0) {
                out.add(new String[] {"No " + ld.name.toLowerCase() + " in this home: no effect here.", null});
            }
        }
        return out;
    }

    /** The tier this tenant wants, capitalized ("Villa", "Small house"). */
    public static String desiredTier(int wealth, int shift) {
        List<Tier> tiers = TierTable.all();
        return tiers.get(Math.min(tiers.size() - 1, TenantRules.desiredTier(wealth, shift))).name;
    }

    /** "Wealth: [B]", "Location: [A]" (Andrzej, 0.3.8). */
    public static String graded(String name, String letter) {
        return name + ": [" + letter + "]";
    }

    /**
     * What makes up a home's value, for the Value row's tooltip (Andrzej, 0.3.8): the base value, the location
     * multiplier, the market trend, the traits, decor and condition, then the value.
     */
    public static List<String[]> valueLines(Tier tier, float basePrice, String grade, float locationMult,
            float drift, float traitMult, float decor, float condition, boolean condemned, float value) {
        List<String[]> out = new ArrayList<>();
        out.add(new String[] {"Base value of this " + tier.name.toLowerCase() + ": "
                + com.fs.starfarer.api.util.Misc.getDGSCredits(basePrice), null});
        out.add(mult(graded("Location", grade) + " multiplier", locationMult));
        if (Math.abs(drift - 1f) > 0.005f) out.add(mult("Market trend", drift));
        if (Math.abs(traitMult - 1f) > 0.005f) out.add(mult("House traits", traitMult));
        float dm = Pricing.decorValueMult(decor);
        if (Math.abs(dm - 1f) > 0.005f) out.add(mult("Decor " + Math.round(decor), dm));
        if (condemned) {
            out.add(mult("Condemned: only the land", TierTable.economy().landValue));
        } else if (condition < 0.995f) {
            out.add(mult("Condition " + Math.round(condition * 100f) + "%",
                    0.7f + 0.3f * Pricing.clamp(condition, 0f, 1f)));
        }
        out.add(new String[] {"Value: " + com.fs.starfarer.api.util.Misc.getDGSCredits(value), "g"});
        return out;
    }

    private static String[] mult(String name, float v) {
        String x = "x" + two(v);
        return new String[] {name + ": " + x, null, x, v > 1.005f ? "+" : (v < 0.995f ? "-" : null)};
    }

    /** "a shack", "an estate". */
    public static String article(String word) {
        return ("aeiou".indexOf(Character.toLowerCase(word.charAt(0))) >= 0 ? "an " : "a ") + word;
    }

    /** "Fortified: +10", the number green or red; the name in its own color when it has one. */
    private static String[] effect(String name, float v, Boolean nameGood) {
        String num = signed(v);
        String c = v > 0.001f ? "+" : (v < -0.001f ? "-" : null);
        if (nameGood == null) return new String[] {name + ": " + num, null, num, c};
        return new String[] {name + ": " + num, null, name, nameGood ? "+" : "-", num, c};
    }

    private static String signed(float v) {
        int r = Math.round(v);
        return (r > 0 ? "+" : "") + r;
    }

    private static final String[] MILITARY = {Industries.HIGHCOMMAND, Industries.MILITARYBASE, Industries.PATROLHQ};
    private static final String[] DEFENSES = {Industries.HEAVYBATTERIES, Industries.GROUNDDEFENSES};

    private static String industryName(MarketAPI m, String[] ids) {
        for (String id : ids) {
            if (!m.hasIndustry(id)) continue;
            try {
                String n = m.getIndustry(id).getCurrentName();
                if (n != null && !n.isEmpty()) return n;
            } catch (Throwable ignored) {
                // A stand-in market without industry objects.
            }
            return id;
        }
        return "";
    }

    private static String conditionName(MarketAPI m, String id) {
        try {
            MarketConditionAPI mc = m.getCondition(id);
            if (mc != null && mc.getName() != null) return mc.getName();
        } catch (Throwable ignored) {
            // A stand-in market without condition objects.
        }
        return id;
    }

    /** "Leafy homes" for a house trait, "the Aquarium" for an upgrade (0.4.0). */
    private static String what(HouseTraits.Def h, String name) {
        if (h == null) return name;
        return !HouseTraits.isTrait(h.id) ? "the " + name : name + " homes";
    }

    /** The house trait that carries this tag. */
    private static HouseTraits.Def traitWithTag(String tag, List<String> houseTraits) {
        for (String id : houseTraits) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d != null && d.tags.contains(tag)) return d;
        }
        return null;
    }

    private static void factor(PropertyStats s, String what, float mult) {
        String sign = mult > 1.001f ? "+" : (mult < 0.999f ? "-" : null);
        String x = "x" + two(mult);
        s.gradeLines.add(new String[] {what + ": " + x, null, x, sign});
    }

    static String two(float v) {
        return String.valueOf(Math.round(v * 100f) / 100f);
    }

    private static float military(MarketAPI m) {
        if (m.hasIndustry(Industries.HIGHCOMMAND)) return 30f;
        if (m.hasIndustry(Industries.MILITARYBASE)) return 20f;
        if (m.hasIndustry(Industries.PATROLHQ)) return 10f;
        return 0f;
    }

    private static float defenses(MarketAPI m) {
        if (m.hasIndustry(Industries.HEAVYBATTERIES)) return 15f;
        if (m.hasIndustry(Industries.GROUNDDEFENSES)) return 10f;
        return 0f;
    }

    static Climate climate(String id) {
        for (Climate c : Climate.values()) if (c.id.equals(id)) return c;
        return Climate.HOSTILE;
    }
}
