package landlordsector.data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/** 2.0.0 building companies from data/config/landlordsector/builders.json, and the local builders. */
public final class BuilderDefs {

    public static final String PATH = "data/config/landlordsector/builders.json";
    /** The local builders every colony has: no hiring, any number of crews. */
    public static final String LOCAL = "local";

    /** One building company. */
    public static final class Def {
        public String id, name, first, last, gender, pitch, perk;
        public List<String> markets = Collections.emptyList();
        public List<String> names = Collections.emptyList();
        public float hire, cost = 1f, speed = 1f, badTraits = 1f;
        public int goodRolls;
        public Map<String, Float> traitBoost = Collections.emptyMap();

        public boolean isLocal() {
            return LOCAL.equals(id);
        }

        /** The person you talk to: "Selene Achterberg". */
        public String personName() {
            return ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
        }
    }

    private static Map<String, Def> defs = Collections.emptyMap();
    private static Def local = localDef(null);

    private BuilderDefs() {
    }

    public static void load(JSONObject json) {
        local = localDef(json.optJSONObject("local"));
        Map<String, Def> map = new LinkedHashMap<>();
        JSONArray arr = json.optJSONArray("builders");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject f = arr.optJSONObject(i);
                if (f == null || f.optString("id", "").isEmpty() || LOCAL.equals(f.optString("id"))) continue;
                Def d = new Def();
                d.id = f.optString("id");
                d.name = f.optString("name", d.id);
                d.first = f.optString("first", "");
                d.last = f.optString("last", "");
                d.gender = f.optString("gender", "any");
                d.pitch = f.optString("pitch", "");
                d.perk = f.optString("perk", "");
                d.markets = strings(f.optJSONArray("markets"));
                d.names = strings(f.optJSONArray("names"));
                d.hire = (float) f.optDouble("hire", 100000);
                d.cost = (float) Math.max(0.05, f.optDouble("cost", 1));
                d.speed = (float) Math.max(0.05, f.optDouble("speed", 1));
                d.badTraits = (float) Math.max(0, f.optDouble("badTraits", 1));
                d.goodRolls = Math.max(0, f.optInt("goodRolls", 0));
                d.traitBoost = TenantTraits.floats(f.optJSONObject("traitBoost"));
                map.put(d.id, d);
            }
        }
        defs = map;
    }

    /** 2.2.0: the local builders have numbers too (the author: slower and sloppier than any company). */
    private static Def localDef(JSONObject o) {
        Def d = new Def();
        d.id = LOCAL;
        d.name = o != null ? o.optString("name", "Local builders") : "Local builders";
        d.perk = o != null ? o.optString("perk", "") : "";
        if (o != null) {
            d.cost = (float) Math.max(0.05, o.optDouble("cost", 1));
            d.speed = (float) Math.max(0.05, o.optDouble("speed", 1));
            d.badTraits = (float) Math.max(0, o.optDouble("badTraits", 1));
            d.goodRolls = Math.max(0, o.optInt("goodRolls", 0));
        }
        return d;
    }

    private static List<String> strings(JSONArray a) {
        if (a == null) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            String s = a.optString(i, "");
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }

    /** A company, the local builders for "local", null when unknown. */
    public static Def get(String id) {
        if (id == null || LOCAL.equals(id)) return local;
        return defs.get(id);
    }

    public static Def local() {
        return local;
    }

    /** The companies you can hire (not the local builders). */
    public static Collection<Def> all() {
        return defs.values();
    }
}
