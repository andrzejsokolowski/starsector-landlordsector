package landlordsector.data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

/** House traits from data/config/landlordsector/house_traits.json. */
public final class HouseTraits {

    public static final String PATH = "data/config/landlordsector/house_traits.json";

    /** One house trait. */
    public static final class Def {
        public String id;
        public String name;
        public boolean good;
        public float weight = 1f;
        public Set<String> anyCondition = Collections.emptySet();
        public Set<String> climates = Collections.emptySet();
        /** null: anywhere, true: stations only, false: planets only. */
        public Boolean station;
        public int minTier = 0;
        public int maxTier = 99;
        public float comfort, happiness, security;
        public float price = 1f;
        public float wear = 1f;
        public Set<String> tags = Collections.emptySet();
        public Set<String> conflicts = Collections.emptySet();
        /**
         * Market conditions this trait cancels for its one home, with the hazard each adds (Geothermal: the
         * cold, 25% hazard). Comfort and the home's price use the hazard without them.
         */
        public Map<String, Float> cancels = Collections.emptyMap();

        // ---- 0.4.0: the effects upgrades share with traits. ----

        public float decor, health;
        /** Home levels this changes, as written: {"heat":-1} cooler, {"air":1} cleaner (levels.json). */
        public Map<String, Float> levels = Collections.emptyMap();
        /** Effects only for tenants with kids: happiness, health. */
        public Map<String, Float> kids = Collections.emptyMap();
        /** Tenant event weight multipliers. */
        public Map<String, Float> events = Collections.emptyMap();

        // ---- 0.5.0 ----

        /** Environment score changes: {"noise":15} quieter, {"air":-15} dirtier (environment.json). */
        public Map<String, Float> env = Collections.emptyMap();
        /**
         * A mark left on the home (Graffiti, Dirty): never rolled for a home for sale unless it has a weight, and
         * repairs clean it off.
         */
        public boolean mark;

        // ---- 2.0.0 construction ----

        /**
         * Colony buildings (industry ids) the trait needs one of. With anyCondition too, either one is enough. Homes for
         * sale never roll these: only homes you build, where the colony's buildings are known.
         */
        public Set<String> anyIndustry = Collections.emptySet();
        /** Only on homes you build on your colonies (the author: traits from "player-only created stuff"). */
        public boolean builtOnly;
        /** Desirability points it adds on top of being a good or bad trait (upgrades may carry it too). */
        public float desire;

        public float kidsHappiness() {
            Float f = kids.get("happiness");
            return f == null ? 0f : f;
        }

        public float kidsHealth() {
            Float f = kids.get("health");
            return f == null ? 0f : f;
        }
    }

    private static Map<String, Def> defs = Collections.emptyMap();

    private HouseTraits() {
    }

    public static void load(JSONObject json) {
        Map<String, Def> map = new LinkedHashMap<>();
        JSONArray arr = json.optJSONArray("traits");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject t = arr.optJSONObject(i);
                if (t == null || t.optString("id", "").isEmpty()) continue;
                Def d = new Def();
                d.id = t.optString("id");
                d.name = t.optString("name", d.id);
                d.good = t.optBoolean("good", true);
                d.weight = (float) t.optDouble("weight", 1);
                d.anyCondition = strings(t.optJSONArray("anyCondition"));
                d.climates = strings(t.optJSONArray("climates"));
                d.station = t.has("station") && !t.isNull("station") ? t.optBoolean("station") : null;
                d.minTier = t.optInt("minTier", 0);
                d.maxTier = t.optInt("maxTier", 99);
                d.anyIndustry = strings(t.optJSONArray("anyIndustry"));
                d.builtOnly = t.optBoolean("builtOnly", false);
                effects(t, d);
                d.conflicts = strings(t.optJSONArray("conflicts"));
                map.put(d.id, d);
            }
        }
        defs = map;
    }

    /** Reads the effects house traits and upgrades share (0.4.0). */
    public static void effects(JSONObject t, Def d) {
        d.comfort = (float) t.optDouble("comfort", 0);
        d.decor = (float) t.optDouble("decor", 0);
        d.happiness = (float) t.optDouble("happiness", 0);
        d.health = (float) t.optDouble("health", 0);
        d.security = (float) t.optDouble("security", 0);
        d.price = (float) t.optDouble("price", 1);
        d.wear = (float) t.optDouble("wear", 1);
        d.tags = strings(t.optJSONArray("tags"));
        d.cancels = numbers(t.optJSONObject("cancels"), 0f);
        d.levels = numbers(t.optJSONObject("levels"), 0f);
        d.kids = numbers(t.optJSONObject("kids"), 0f);
        d.events = numbers(t.optJSONObject("events"), 1f);
        d.env = numbers(t.optJSONObject("env"), 0f);
        d.mark = t.optBoolean("mark", false);
        d.desire = (float) t.optDouble("desire", 0);
    }

    /** A JSON object of numbers, in order. */
    public static Map<String, Float> numbers(JSONObject o, float fallback) {
        if (o == null || o.length() == 0) return Collections.emptyMap();
        Map<String, Float> m = new LinkedHashMap<>();
        for (java.util.Iterator<?> it = o.keys(); it.hasNext();) {
            String k = String.valueOf(it.next());
            m.put(k, (float) o.optDouble(k, fallback));
        }
        return m;
    }

    public static Set<String> strings(JSONArray a) {
        if (a == null) return Collections.emptySet();
        Set<String> s = new HashSet<>();
        for (int i = 0; i < a.length(); i++) {
            String v = a.optString(i, "");
            if (!v.isEmpty()) s.add(v);
        }
        return s;
    }

    /** Whether the trait with this display name is good (true), bad (false) or unknown (null). */
    public static Boolean byName(String name) {
        for (Def d : defs.values()) if (d.name.equals(name)) return d.good;
        return null;
    }

    /** A house trait, or the effects of an upgrade with this id (upgrades count wherever traits do, 0.4.0). */
    public static Def get(String id) {
        Def d = defs.get(id);
        if (d != null) return d;
        d = Upgrades.effects(id);
        if (d != null) return d;
        d = Services.effects(id);
        // 2.3.0: area upgrades (a park next to the building) count like a trait of every home there.
        return d != null ? d : Areas.effects(id);
    }

    /** True for a real house trait, not an upgrade. */
    public static boolean isTrait(String id) {
        return defs.containsKey(id);
    }

    public static Collection<Def> all() {
        return defs.values();
    }

    /** True when the trait can appear on a home of this tier on a market like this. */
    public static boolean fits(Def d, Set<String> conditions, String climateId, boolean station, int tier) {
        // 2.0.0: traits that need a colony building, or only come with homes you build, are never on homes for sale.
        if (d.builtOnly || !d.anyIndustry.isEmpty()) return false;
        return fits(d, conditions, null, climateId, station, tier);
    }

    /**
     * 2.0.0: the same for a home built on a colony with these buildings ({@code industries}; null for a home for
     * sale). A trait naming conditions and buildings fits when the colony has any one of them.
     */
    public static boolean fits(Def d, Set<String> conditions, Set<String> industries, String climateId,
            boolean station, int tier) {
        if (tier < d.minTier || tier > d.maxTier) return false;
        if (d.station != null && d.station != station) return false;
        if (!d.climates.isEmpty() && !d.climates.contains(climateId)) return false;
        if (!d.anyCondition.isEmpty() || !d.anyIndustry.isEmpty()) {
            boolean any = false;
            for (String c : d.anyCondition) if (conditions.contains(c)) any = true;
            if (industries != null) for (String c : d.anyIndustry) if (industries.contains(c)) any = true;
            if (!any) return false;
        }
        return true;
    }

    /**
     * 2.0.0: the house traits of a home you built. Rolled like a home for sale (0 to 3), with the traits only built
     * homes get, never a mark (Graffiti, Dirty). {@code boost} multiplies named traits (the builder's), {@code badMult}
     * multiplies bad traits (0: none), and {@code goodRolls} adds that many good traits on top.
     */
    public static List<String> rollBuilt(Set<String> conditions, Set<String> industries, String climateId,
            boolean station, int tier, Map<String, Float> worldMult, Map<String, Float> boost, float badMult,
            int goodRolls, Random random) {
        float r0 = random.nextFloat();
        int count = r0 < 0.2f ? 0 : (r0 < 0.55f ? 1 : (r0 < 0.85f ? 2 : 3));
        List<String> out = new ArrayList<>();
        for (int n = 0; n < count + goodRolls; n++) {
            boolean goodOnly = n >= count;
            Def pick = pickBuilt(out, conditions, industries, climateId, station, tier, worldMult, boost,
                    goodOnly ? 0f : badMult, goodOnly, random);
            if (pick != null) out.add(pick.id);
        }
        return out;
    }

    private static Def pickBuilt(List<String> have, Set<String> conditions, Set<String> industries, String climateId,
            boolean station, int tier, Map<String, Float> worldMult, Map<String, Float> boost, float badMult,
            boolean goodOnly, Random random) {
        float total = 0f;
        List<Def> pool = new ArrayList<>();
        List<Float> weights = new ArrayList<>();
        for (Def d : defs.values()) {
            if (d.mark || have.contains(d.id) || (goodOnly && !d.good)) continue;
            Float wm = worldMult != null ? worldMult.get(d.id) : null;
            Float bm = boost != null ? boost.get(d.id) : null;
            float w = d.weight * (wm != null ? wm : 1f) * (bm != null ? bm : 1f) * (d.good ? 1f : badMult);
            boolean lore = wm != null && wm >= 1f;
            boolean ok = lore ? fitsLore(d, station, tier) : fits(d, conditions, industries, climateId, station, tier);
            if (w <= 0f || !ok) continue;
            boolean clash = false;
            for (String o : have) {
                Def od = defs.get(o);
                if (d.conflicts.contains(o) || (od != null && od.conflicts.contains(d.id))) clash = true;
            }
            if (clash) continue;
            pool.add(d);
            weights.add(w);
            total += w;
        }
        if (pool.isEmpty() || total <= 0f) return null;
        float r = random.nextFloat() * total;
        for (int k = 0; k < pool.size(); k++) {
            r -= weights.get(k);
            if (r <= 0f) return pool.get(k);
        }
        return pool.get(pool.size() - 1);
    }

    /** A world trait boosted this much is on every home of that world (0.8.1). */
    public static final float MARK_MULT = 10f;

    /** The size and planet-or-station rules only (0.8.1, for traits a world's lore boosts). */
    public static boolean fitsLore(Def d, boolean station, int tier) {
        if (tier < d.minTier || tier > d.maxTier) return false;
        return d.station == null || d.station == station;
    }

    /** 0 to 3 traits (Andrzej, 2026-11-12): none 20, one 35, two 30, three 15 percent of the time. */
    public static List<String> roll(Set<String> conditions, String climateId, boolean station, int tier,
            Random random) {
        return roll(conditions, climateId, station, tier, null, random);
    }

    /**
     * The same, with the world's own trait weights (0.8.1, worlds.json "traits"): each named trait's weight is
     * multiplied, 0 keeps it out. Null or empty: the plain weights.
     */
    public static List<String> roll(Set<String> conditions, String climateId, boolean station, int tier,
            Map<String, Float> worldMult, Random random) {
        float r0 = random.nextFloat();
        int count = r0 < 0.2f ? 0 : (r0 < 0.55f ? 1 : (r0 < 0.85f ? 2 : 3));
        List<String> out = new ArrayList<>();
        // A world's mark (boosted 10 times or more: Underground in Sindria's hive cities) is on every home it fits,
        // on top of the rolled traits.
        if (worldMult != null) {
            for (Map.Entry<String, Float> e : worldMult.entrySet()) {
                Def d = defs.get(e.getKey());
                if (d != null && e.getValue() >= MARK_MULT && fitsLore(d, station, tier)) out.add(d.id);
            }
            count += out.size();
        }
        for (int n = 0; n < count; n++) {
            float total = 0f;
            List<Def> pool = new ArrayList<>();
            List<Float> weights = new ArrayList<>();
            for (Def d : defs.values()) {
                Float wm = worldMult != null ? worldMult.get(d.id) : null;
                float w = d.weight * (wm != null ? wm : 1f);
                // A trait the world's lore boosts (Underground on Sindria) needs no condition or climate of its own:
                // the lore is the reason. Its size and planet-or-station rules still hold.
                boolean lore = wm != null && wm >= 1f;
                boolean ok = lore ? fitsLore(d, station, tier) : fits(d, conditions, climateId, station, tier);
                if (out.contains(d.id) || w <= 0f || !ok) continue;
                boolean clash = false;
                for (String o : out) {
                    Def od = defs.get(o);
                    if (d.conflicts.contains(o) || (od != null && od.conflicts.contains(d.id))) clash = true;
                }
                if (clash) continue;
                pool.add(d);
                weights.add(w);
                total += w;
            }
            if (pool.isEmpty() || total <= 0f) break;
            float r = random.nextFloat() * total;
            for (int k = 0; k < pool.size(); k++) {
                Def d = pool.get(k);
                r -= weights.get(k);
                if (r <= 0f) {
                    out.add(d.id);
                    break;
                }
            }
        }
        return out;
    }

    /** Hazard these traits take off one home on a market with these conditions. */
    public static float hazardOffset(List<String> traitIds, Set<String> conditions) {
        float off = 0f;
        if (traitIds == null) return off;
        for (String id : traitIds) {
            Def d = get(id);
            if (d == null) continue;
            for (Map.Entry<String, Float> e : d.cancels.entrySet()) {
                if (conditions.contains(e.getKey())) off += e.getValue();
            }
        }
        return off;
    }

    /** Every tag of these traits. */
    public static Set<String> tags(List<String> traitIds) {
        Set<String> s = new HashSet<>();
        if (traitIds == null) return s;
        for (String id : traitIds) {
            Def d = get(id);
            if (d != null) s.addAll(d.tags);
        }
        return s;
    }

    public static int size() {
        return defs.size();
    }
}
