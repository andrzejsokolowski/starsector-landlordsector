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
    /** The local builders every colony has: no hiring, one thing at a time on each colony (2.7.0). */
    public static final String LOCAL = "local";

    /** One building company. */
    public static final class Def {
        public String id, name, first, last, gender, pitch, perk;
        public List<String> markets = Collections.emptyList();
        public List<String> names = Collections.emptyList();
        public float hire, cost = 1f, speed = 1f, badTraits = 1f;
        public int goodRolls;
        public Map<String, Float> traitBoost = Collections.emptyMap();
        /** 2.5.0: hired by asking this person (a person id from another mod) instead of a person of its own, or null. */
        public String via;
        /** 2.5.0: the relationship with {@link #via} needed to hire them (0.66 is 66). */
        public float minRel;
        /** 2.5.0: a house trait every home this company builds has, or null. */
        public String signature;
        /** 2.5.0: an industry only this company lets you build, from loyalty level {@link #unlockLevel}, or null. */
        public String unlocks;
        public int unlockLevel = 2;

        public boolean isLocal() {
            return LOCAL.equals(id);
        }

        /** The person you talk to: "Selene Achterberg". */
        public String personName() {
            return ((first == null ? "" : first) + " " + (last == null ? "" : last)).trim();
        }
    }

    /** 2.3.0 a loyalty level: reached after {@link #homes} homes built for you. */
    public static final class Level {
        public int homes;
        public String name;
        public float cost = 1f, speed = 1f, badTraits = 1f;
    }

    private static Map<String, Def> defs = Collections.emptyMap();
    private static Def local = localDef(null);
    private static List<Level> levels = Collections.emptyList();

    private BuilderDefs() {
    }

    public static void load(JSONObject json) {
        local = localDef(json.optJSONObject("local"));
        List<Level> lv = new ArrayList<>();
        JSONArray la = json.optJSONArray("loyalty");
        if (la != null) {
            for (int i = 0; i < la.length(); i++) {
                JSONObject o = la.optJSONObject(i);
                if (o == null) continue;
                Level l = new Level();
                l.homes = Math.max(1, o.optInt("homes", 5));
                l.name = o.optString("name", "Level " + (i + 1));
                l.cost = (float) Math.max(0.05, o.optDouble("cost", 1));
                l.speed = (float) Math.max(0.05, o.optDouble("speed", 1));
                l.badTraits = (float) Math.max(0, o.optDouble("badTraits", 1));
                lv.add(l);
            }
        }
        lv.sort((a, b) -> Integer.compare(a.homes, b.homes));
        levels = lv;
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
                d.via = text(f, "via");
                d.minRel = (float) f.optDouble("minRel", 0);
                d.signature = text(f, "signature");
                d.unlocks = text(f, "unlocks");
                d.unlockLevel = Math.max(1, f.optInt("unlockLevel", 2));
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

    /** A string field, null when missing, empty or JSON null (org.json's optString would give "null"). */
    private static String text(JSONObject o, String key) {
        if (!o.has(key) || o.isNull(key)) return null;
        String s = o.optString(key, "");
        return s.isEmpty() ? null : s;
    }

    /** 2.5.0: the company you hire by asking this person (Sephira Conclave's Berrec), or null. */
    public static Def byVia(String personId) {
        if (personId == null) return null;
        for (Def d : defs.values()) if (personId.equals(d.via)) return d;
        return null;
    }

    /** 2.5.0: the company that unlocks this industry, or null. */
    public static Def unlocking(String industryId) {
        if (industryId == null) return null;
        for (Def d : defs.values()) if (industryId.equals(d.unlocks)) return d;
        return null;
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

    /** 2.3.0 the loyalty levels, fewest homes first. */
    public static List<Level> levels() {
        return Collections.unmodifiableList(levels);
    }

    /** The level index (1 is the first) a company with this many homes built has reached; 0 before the first. */
    public static int levelIndex(int homes) {
        int n = 0;
        for (Level l : levels) if (homes >= l.homes) n++;
        return n;
    }

    /** The level reached with this many homes, or null before the first. */
    public static Level level(int homes) {
        int i = levelIndex(homes);
        return i == 0 ? null : levels.get(i - 1);
    }

    /** The next level after this many homes, or null at the top. */
    public static Level nextLevel(int homes) {
        int i = levelIndex(homes);
        return i >= levels.size() ? null : levels.get(i);
    }
}
