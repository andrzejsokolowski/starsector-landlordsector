package landlordsector.data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 2.0.0 construction numbers from data/config/landlordsector/construction.json, and the plain math on them (room,
 * Desirability, sale chance, growth), so RulesCheck can test it without the game.
 */
public final class BuildTable {

    public static final String PATH = "data/config/landlordsector/construction.json";

    /** A finish (Basic, Careful, Fine) or a sale price (Bargain to Greedy): an id, a name and its numbers. */
    public static final class Option {
        public String id, name;
        /** Finishes: cost multiplier. Prices: share of the value. */
        public float mult = 1f;
        /** Finishes: bad trait chance multiplier. */
        public float badTraits = 1f;
        /** Finishes: extra good trait rolls. */
        public int goodRolls;
        /** Prices: Desirability points for buyers. */
        public float desire;
    }

    private static final TreeMap<Integer, Integer> room = new TreeMap<>();
    private static final Map<String, Float> days = new LinkedHashMap<>();
    private static final Map<String, Float> speedIds = new LinkedHashMap<>();
    private static final Map<String, Float> speedTags = new LinkedHashMap<>();
    private static final TreeMap<Integer, Integer> peak = new TreeMap<>();
    private static final List<Float> crewPrices = new ArrayList<>();
    private static final List<Option> finishes = new ArrayList<>();
    private static final List<Option> prices = new ArrayList<>();
    private static float[] curve = {15, 61, 92, 82, 53, 7};

    public static float buildShare = 0.5f, hazardCost = 0.75f, hazardFloor = 0.75f;
    public static float hostileRange = 10f, hostileCost = 0.05f, hostileMax = 0.5f, upgradeShare = 0.5f;
    public static float speedMax = 0.6f;
    public static int beyond = 3;
    public static float location = 15f, locationMax = 30f, goodTrait = 5f, badTrait = -8f, markTrait = -3f;
    public static float env = 0.1f, level = -4f, upgrade = 3f, furniture = 2f, comfort = 0.2f, decor = 0.1f;
    public static float statMax = 10f, condition = 20f;
    public static float saleChance = 0.35f, salePower = 1.5f, arrivals = 0.1f;
    public static float growthMax = 5f, growthScale = 0.5f, growthMinGap = 4f;
    public static int shortageFromSize = 4;

    private BuildTable() {
    }

    public static void load(JSONObject j) {
        room.clear();
        JSONObject r = j.optJSONObject("room");
        if (r != null) for (String k : keys(r)) room.put(Integer.parseInt(k), r.optInt(k, 0));
        buildShare = num(j, "buildShare", buildShare);
        hazardCost = num(j, "hazardCost", hazardCost);
        hazardFloor = num(j, "hazardFloor", hazardFloor);
        hostileRange = num(j, "hostileRange", hostileRange);
        hostileCost = num(j, "hostileCost", hostileCost);
        hostileMax = num(j, "hostileMax", hostileMax);
        upgradeShare = num(j, "upgradeShare", upgradeShare);
        floats(j.optJSONObject("days"), days);
        floats(j.optJSONObject("speedIds"), speedIds);
        floats(j.optJSONObject("speedTags"), speedTags);
        speedMax = num(j, "speedMax", speedMax);
        crewPrices.clear();
        JSONArray cp = j.optJSONArray("crewPrices");
        if (cp != null) for (int i = 0; i < cp.length(); i++) crewPrices.add((float) cp.optDouble(i, 0));
        options(j.optJSONArray("finishes"), finishes, true);
        options(j.optJSONArray("prices"), prices, false);
        JSONObject d = j.optJSONObject("desire");
        if (d != null) {
            JSONArray c = d.optJSONArray("curve");
            if (c != null && c.length() > 0) {
                curve = new float[c.length()];
                for (int i = 0; i < c.length(); i++) curve[i] = (float) c.optDouble(i, 0);
            }
            beyond = d.optInt("beyond", beyond);
            peak.clear();
            JSONObject p = d.optJSONObject("peak");
            if (p != null) for (String k : keys(p)) peak.put(Integer.parseInt(k), p.optInt(k, 2));
            location = num(d, "location", location);
            locationMax = num(d, "locationMax", locationMax);
            goodTrait = num(d, "goodTrait", goodTrait);
            badTrait = num(d, "badTrait", badTrait);
            markTrait = num(d, "markTrait", markTrait);
            env = num(d, "env", env);
            level = num(d, "level", level);
            upgrade = num(d, "upgrade", upgrade);
            furniture = num(d, "furniture", furniture);
            comfort = num(d, "comfort", comfort);
            decor = num(d, "decor", decor);
            statMax = num(d, "statMax", statMax);
            condition = num(d, "condition", condition);
        }
        saleChance = num(j, "saleChance", saleChance);
        salePower = num(j, "salePower", salePower);
        arrivals = num(j, "arrivals", arrivals);
        growthMax = num(j, "growthMax", growthMax);
        growthScale = num(j, "growthScale", growthScale);
        growthMinGap = num(j, "growthMinGap", growthMinGap);
        shortageFromSize = j.optInt("shortageFromSize", shortageFromSize);
    }

    // ---- Room, work and crews ----

    /** Homes a colony of this size has room for (the author's table): 0 below the first size, the last above it. */
    public static int room(int size) {
        Map.Entry<Integer, Integer> e = room.floorEntry(size);
        return e == null ? 0 : e.getValue();
    }

    /** Days of work for a home of this size, before speed. */
    public static float days(String tierId) {
        Float d = days.get(tierId);
        return d == null ? 60f : d;
    }

    /** The speed a colony's buildings add (0.3 is 30% faster), from their ids and tags, at most speedMax. */
    public static float speedBonus(Map<String, ? extends Collection<String>> buildings) {
        float total = 0f;
        for (Map.Entry<String, ? extends Collection<String>> e : buildings.entrySet()) {
            total += buildingSpeed(e.getKey(), e.getValue());
        }
        return Math.min(speedMax, total);
    }

    /** What one building adds to the speed: by its id, else its best tag, else 0. */
    public static float buildingSpeed(String id, Collection<String> tags) {
        Float v = speedIds.get(id);
        if (v != null) return v;
        float best = 0f;
        if (tags != null) for (String t : tags) best = Math.max(best, speedTags.getOrDefault(t, 0f));
        return best;
    }

    /** The most crews you can have. */
    public static int maxCrews() {
        return 1 + crewPrices.size();
    }

    /** The price of the next crew when you have {@code have}, or -1 at the most. */
    public static float crewPrice(int have) {
        int i = have - 1;
        return i >= 0 && i < crewPrices.size() ? crewPrices.get(i) : -1f;
    }

    // ---- Cost ----

    /** The hazard's share of the cost: 1 at 100%, more above (300%: 2.5), less below, never under the floor. */
    public static float hazardMult(float hazard) {
        return Math.max(hazardFloor, 1f + (hazard - 1f) * hazardCost);
    }

    /** Hostile markets nearby: hostileCost each, at most hostileMax. */
    public static float hostileMult(int hostiles) {
        return 1f + Math.min(hostileMax, Math.max(0, hostiles) * hostileCost);
    }

    // ---- Options ----

    public static List<Option> finishes() {
        return Collections.unmodifiableList(finishes);
    }

    public static List<Option> prices() {
        return Collections.unmodifiableList(prices);
    }

    public static Option finish(String id) {
        return find(finishes, id, 0);
    }

    /** The sale price, Fair when unknown or null. */
    public static Option price(String id) {
        return find(prices, id, Math.min(1, prices.size() - 1));
    }

    /** The next price up or down from this one, or the same at the end. */
    public static Option priceStep(String id, int dir) {
        int i = prices.indexOf(price(id));
        int n = Math.max(0, Math.min(prices.size() - 1, i + dir));
        return prices.get(n);
    }

    private static Option find(List<Option> list, String id, int fallback) {
        for (Option o : list) if (o.id.equals(id)) return o;
        if (list.isEmpty()) {
            Option o = new Option();
            o.id = "fair";
            o.name = "Fair";
            return o;
        }
        return list.get(Math.max(0, fallback));
    }

    // ---- Desirability ----

    /** The home size families on a colony of this size want most (0 shack to 5 estate). */
    public static int peakTier(int colonySize) {
        Map.Entry<Integer, Integer> e = peak.floorEntry(colonySize);
        if (e == null) e = peak.firstEntry();
        return e == null ? 2 : e.getValue();
    }

    /**
     * Desirability from the home's size alone (the author's curve, shifted so its top sits on the size this colony wants
     * most). A size past the curve's end falls by a third each step.
     */
    public static float sizeDesire(int tier, int colonySize) {
        int top = 0;
        for (int i = 1; i < curve.length; i++) if (curve[i] > curve[top]) top = i;
        int at = tier - (peakTier(colonySize) - top);
        if (at >= 0 && at < curve.length) return curve[at];
        float v = at < 0 ? curve[0] : curve[curve.length - 1];
        int steps = at < 0 ? -at : at - curve.length + 1;
        for (int i = 0; i < steps; i++) v /= beyond;
        return v;
    }

    /** Points from the location multiplier: location per doubling, at most locationMax either way. */
    public static float locationDesire(float marketMult) {
        if (marketMult <= 0f) return -locationMax;
        float v = (float) (Math.log(marketMult) / Math.log(2)) * location;
        return Math.max(-locationMax, Math.min(locationMax, v));
    }

    /** A stat (comfort above 50, decor) as points: per point, at most statMax either way. */
    public static float statDesire(float value, float perPoint) {
        return Math.max(-statMax, Math.min(statMax, value * perPoint));
    }

    /** The monthly chance a home sells, from its Desirability and the price's points. */
    public static float saleChance(float desirability, float priceDesire) {
        float d = Math.max(0f, Math.min(100f, desirability + priceDesire)) / 100f;
        return saleChance * (float) Math.pow(d, salePower);
    }

    /** Months a sale takes on average at this chance, 0 when it never sells. */
    public static float monthsToSell(float chance) {
        return chance <= 0.0001f ? 0f : 1f / chance;
    }

    /** Families arriving a month on a colony with this much room. */
    public static int arrivalsFor(int roomHere) {
        return Math.max(1, Math.round(roomHere * arrivals));
    }

    /**
     * Growth from housing: homes for sale above the families looking raise it, a shortage lowers it (not below
     * shortageFromSize, not when {@code shortageOn} is false). Full effect at a gap of growthScale of the room.
     */
    public static float growth(int forSale, int families, int roomHere, int colonySize, boolean shortageOn) {
        int gap = forSale - families;
        if (gap == 0) return 0f;
        if (gap < 0 && (!shortageOn || colonySize < shortageFromSize)) return 0f;
        float full = Math.max(growthMinGap, roomHere * growthScale);
        float g = gap / full * growthMax;
        return Math.max(-growthMax, Math.min(growthMax, g));
    }

    // ---- Reading ----

    private static void options(JSONArray a, List<Option> out, boolean finish) {
        out.clear();
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optString("id", "").isEmpty()) continue;
            Option op = new Option();
            op.id = o.optString("id");
            op.name = o.optString("name", op.id);
            op.mult = (float) o.optDouble(finish ? "cost" : "mult", 1);
            op.badTraits = (float) o.optDouble("badTraits", 1);
            op.goodRolls = o.optInt("goodRolls", 0);
            op.desire = (float) o.optDouble("desire", 0);
            out.add(op);
        }
    }

    private static void floats(JSONObject o, Map<String, Float> out) {
        out.clear();
        if (o == null) return;
        for (String k : keys(o)) out.put(k, (float) o.optDouble(k, 0));
    }

    private static List<String> keys(JSONObject o) {
        List<String> out = new ArrayList<>();
        for (java.util.Iterator<?> it = o.keys(); it.hasNext();) out.add(String.valueOf(it.next()));
        return out;
    }

    private static float num(JSONObject o, String key, float fallback) {
        return o.has(key) && !o.isNull(key) ? (float) o.optDouble(key, fallback) : fallback;
    }
}
