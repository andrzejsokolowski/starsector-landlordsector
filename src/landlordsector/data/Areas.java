package landlordsector.data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 2.3.0 area upgrades from data/config/landlordsector/areas.json (the author: "I would make the area upgrades, hell yea.
 * Schools, parks, etc"): a park, school, clinic and the rest, built once next to a building on your colony. Each carries
 * the effects of a house trait for every home there; its value bonus goes into the location (price) instead.
 */
public final class Areas {

    public static final String PATH = "data/config/landlordsector/areas.json";

    /** One area upgrade. */
    public static final class Def {
        public String id, name, near;
        public float cost, days;
        /** Multiplies the location of every home there. */
        public float price = 1f;
        /** More room for homes there: 0.5 is 50% more. */
        public float slots;
        /** "loud", "dirty", "far" or null (see the file). */
        public String only;
        /** What it does to each home there, named {@link #near} in tooltips. Its own price is always 1. */
        public final HouseTraits.Def effects = new HouseTraits.Def();
    }

    private static Map<String, Def> defs = Collections.emptyMap();

    private Areas() {
    }

    public static void load(JSONObject json) {
        Map<String, Def> map = new LinkedHashMap<>();
        JSONArray arr = json.optJSONArray("areas");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || o.optString("id", "").isEmpty()) continue;
                Def d = new Def();
                d.id = o.optString("id");
                d.name = o.optString("name", d.id);
                d.near = o.optString("near", d.name);
                d.cost = (float) Math.max(0, o.optDouble("cost", 100000));
                d.days = (float) Math.max(1, o.optDouble("days", 60));
                d.price = (float) Math.max(0.1, o.optDouble("price", 1));
                d.slots = (float) Math.max(0, o.optDouble("slots", 0));
                d.only = o.has("only") && !o.isNull("only") ? o.optString("only") : null;
                d.effects.id = d.id;
                d.effects.name = d.near;
                HouseTraits.effects(o, d.effects);
                d.effects.good = true;
                // The value bonus is in the location (price above), not counted again as a trait.
                d.effects.price = 1f;
                map.put(d.id, d);
            }
        }
        defs = map;
    }

    public static Def get(String id) {
        return id == null ? null : defs.get(id);
    }

    public static HouseTraits.Def effects(String id) {
        Def d = get(id);
        return d == null ? null : d.effects;
    }

    public static Collection<Def> all() {
        return defs.values();
    }

    /**
     * True when this upgrade makes sense next to this neighbour: sound walls where it is loud, air scrubbers where the
     * air is dirty, a tram line anywhere but the city center.
     */
    public static boolean fits(Def d, Environment.Neighbor n) {
        if (d.only == null) return true;
        switch (d.only) {
            case "loud": return n != null && n.noise < 0f;
            case "dirty": return n != null && n.air < 0f;
            case "far": return n == null || !n.central;
            default: return true;
        }
    }

    /** Location multiplier of these upgrades together. */
    public static float price(Collection<String> ids) {
        float p = 1f;
        if (ids == null) return p;
        for (String id : ids) {
            Def d = get(id);
            if (d != null) p *= d.price;
        }
        return p;
    }

    /** Extra room for homes from these upgrades (0.5 is 50% more). */
    public static float slots(Collection<String> ids) {
        float s = 0f;
        if (ids == null) return s;
        for (String id : ids) {
            Def d = get(id);
            if (d != null) s += d.slots;
        }
        return s;
    }

    /** The ids among these that are area upgrades. */
    public static List<String> only(Collection<String> ids) {
        List<String> out = new ArrayList<>();
        if (ids != null) for (String id : ids) if (defs.containsKey(id)) out.add(id);
        return out;
    }

    public static int size() {
        return defs.size();
    }
}
