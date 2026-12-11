package landlordsector;

import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.campaign.econ.MarketAPI;

import landlordsector.data.BuildTable;
import landlordsector.data.Environment;
import landlordsector.data.HouseTraits;
import landlordsector.data.Levels;

/**
 * 2.0.0 (the author: "a one-number-measure for all the different markers our mod has"): how much the families of a colony
 * want a home, 0 to 100. Only buyers use it. The home's size against what the colony wants most, the place, the house
 * traits, Commute, Air and Noise, heat, cold and radiation, upgrades, furniture, comfort, decor and condition.
 */
public final class Desirability {

    /** The score and what makes it up, as tooltip lines ({text, color, part, color}). */
    public static final class Result {
        public float score;
        public final List<String[]> lines = new ArrayList<>();
    }

    private Desirability() {
    }

    public static float of(Property p) {
        return explain(p).score;
    }

    /** The home's Desirability with every part of it, for the tooltip. */
    public static Result explain(Property p) {
        Result r = new Result();
        MarketAPI m = p.market();
        if (m == null) {
            r.lines.add(new String[] {"The colony is gone.", null});
            return r;
        }
        if (p.condemned) {
            r.lines.add(new String[] {"Condemned: nobody wants it until it is repaired.", "-"});
            return r;
        }
        PropertyStats st = p.stats();
        float total = 0f;
        int size = m.getSize();
        float base = BuildTable.sizeDesire(p.tier().index, size);
        total += base;
        Tier want = TierTable.all().get(Math.max(0, Math.min(TierTable.all().size() - 1, BuildTable.peakTier(size))));
        r.lines.add(new String[] {p.tier().name + ": " + Math.round(base) + " (families on a size " + size
                + " colony want " + plural(want.name.toLowerCase()) + " most)", null});
        total += add(r, "Location " + st.grade, BuildTable.locationDesire(st.marketMult));
        for (String id : p.traits()) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d == null) continue;
            float v = (d.mark ? BuildTable.markTrait : (d.good ? BuildTable.goodTrait : BuildTable.badTrait)) + d.desire;
            total += add(r, d.name + (d.mark ? " (a repair cleans it off)" : ""), v);
        }
        for (Environment.Score sc : Environment.scores()) {
            Float v = st.env.get(sc.id);
            if (v == null) continue;
            total += add(r, sc.name + " " + Environment.letter(v), (v - 50f) * BuildTable.env);
        }
        for (Levels.Def ld : Levels.all()) {
            int lvl = st.levels.getOrDefault(ld.id, 0);
            if (lvl > 0) total += add(r, Levels.label(ld, lvl), lvl * BuildTable.level);
        }
        int upgrades = 0, furniture = 0;
        float upgradeExtra = 0f;
        List<String> f = p.features(false);
        for (Installed i : p.upgrades()) {
            // 2.1.1: an upgrade or piece of furniture from a mod that is gone counts for nothing.
            if (!i.ready() || i.def() == null) continue;
            if (i.furniture) {
                furniture++;
                continue;
            }
            if (PropertyStats.noUse(i.def(), m, f)) continue;
            upgrades++;
            HouseTraits.Def d = HouseTraits.get(i.id);
            if (d != null) upgradeExtra += d.desire;
        }
        if (upgrades > 0) {
            total += add(r, upgrades + (upgrades == 1 ? " upgrade" : " upgrades"), upgrades * BuildTable.upgrade
                    + upgradeExtra);
        }
        if (furniture > 0) {
            total += add(r, furniture + (furniture == 1 ? " piece of furniture" : " pieces of furniture"),
                    furniture * BuildTable.furniture);
        }
        total += add(r, "Comfort " + Math.round(st.comfort), BuildTable.statDesire(st.comfort - 50f, BuildTable.comfort));
        total += add(r, "Decor " + Math.round(st.decor), BuildTable.statDesire(st.decor, BuildTable.decor));
        if (p.condition < 0.995f) {
            total += add(r, "Condition " + Math.round(p.condition * 100f) + "%", -(1f - p.condition)
                    * BuildTable.condition);
        }
        r.score = Pricing.clamp(total, 0f, 100f);
        if (total < -0.5f || total > 100.5f) r.lines.add(new String[] {"Desirability stays between 0 and 100.", null});
        r.lines.add(new String[] {"How much the families of this colony want the home. On your colonies, the more they"
                + " want it, the sooner one of them buys it. The price you ask changes that too.", null});
        return r;
    }

    /** Adds a line "Name: +3" in green or "-3" in red when it is worth showing; returns the points. */
    private static float add(Result r, String name, float v) {
        if (Math.abs(v) < 0.5f) return v;
        String num = (v > 0f ? "+" : "") + Math.round(v);
        r.lines.add(new String[] {name + ": " + num, null, num, v > 0f ? "+" : "-"});
        return v;
    }

    /** "studios", "small houses", "shacks". */
    static String plural(String noun) {
        if (noun.endsWith("s") || noun.endsWith("sh") || noun.endsWith("ch")) return noun + "es";
        return noun + "s";
    }
}
