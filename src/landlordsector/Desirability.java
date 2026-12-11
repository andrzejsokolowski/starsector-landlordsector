package landlordsector;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.campaign.econ.MarketAPI;

import landlordsector.data.BuildTable;
import landlordsector.data.Environment;
import landlordsector.data.HouseTraits;
import landlordsector.data.Levels;

/**
 * 2.0.0 (the author: "a one-number-measure for all the different markers our mod has"): how much the families of a colony
 * want a home, 0 to 100. Only buyers use it. 2.2.0 (the author: "It should grow with the other base stats. Desirability
 * is a one-number-measure of all those stats"): the home's size against what the colony wants most, times its quality.
 * The quality is the average of the stats on its sheet (location, commute, air, noise, comfort, decor, security), less
 * for heat, cold, radiation and wear, more for a special address (Capital, Paradise). Upgrades, furniture and house
 * traits count only through the stats they change.
 */
public final class Desirability {

    /** The score and what makes it up, as tooltip lines ({text, color, part, color}). */
    public static final class Result {
        public float score;
        /** 2.2.0: the home's quality, 0 to 100. */
        public float quality;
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
        int size = m.getSize();
        float base = BuildTable.sizeDesire(p.tier().index, size);
        Tier want = TierTable.all().get(Math.max(0, Math.min(TierTable.all().size() - 1, BuildTable.peakTier(size))));

        // The stats on the sheet, each as 0 to 100.
        Map<String, Float> scores = new LinkedHashMap<>();
        List<String[]> statLines = new ArrayList<>();
        scores.put("location", BuildTable.locationScore(st.marketMult));
        statLines.add(score("Location " + st.grade, scores.get("location")));
        for (Environment.Score sc : Environment.scores()) {
            Float v = st.env.get(sc.id);
            if (v == null) continue;
            scores.put(sc.id, v);
            statLines.add(score(sc.name + " " + Environment.letter(v), v));
        }
        scores.put("comfort", st.comfort);
        statLines.add(score("Comfort", st.comfort));
        scores.put("decor", BuildTable.decorScore(st.decor));
        statLines.add(score("Decor", scores.get("decor")));
        scores.put("security", st.security);
        statLines.add(score("Security", st.security));
        float quality = BuildTable.quality(scores);

        // What the average does not show: a special address, the climate inside, wear.
        List<String[]> extraLines = new ArrayList<>();
        // House traits, and (2.3.0) the area upgrades next door (a school, a clinic), each counted once.
        for (String id : new java.util.LinkedHashSet<>(p.features(false))) {
            HouseTraits.Def d = HouseTraits.get(id);
            if (d == null || Math.abs(d.desire) < 0.5f) continue;
            quality += add(extraLines, d.name, d.desire);
        }
        for (Levels.Def ld : Levels.all()) {
            int lvl = st.levels.getOrDefault(ld.id, 0);
            if (lvl > 0) quality += add(extraLines, Levels.label(ld, lvl), lvl * BuildTable.level);
        }
        if (p.condition < 0.995f) {
            quality += add(extraLines, "Condition " + Math.round(p.condition * 100f) + "%", -(1f - p.condition)
                    * BuildTable.condition);
        }
        quality = Pricing.clamp(quality, 0f, 100f);
        r.quality = quality;
        r.score = BuildTable.desirability(p.tier().index, size, quality);

        r.lines.add(new String[] {p.tier().name + ": " + Math.round(base) + " (families on a size " + size
                + " colony want " + plural(want.name.toLowerCase()) + " most)", null});
        float mult = BuildTable.qualityMult(quality);
        String x = "x" + PropertyStats.two(mult);
        r.lines.add(new String[] {"Quality " + Math.round(quality) + " of 100: " + x, null, x,
                mult >= 1f ? "+" : "-"});
        r.lines.addAll(statLines);
        r.lines.addAll(extraLines);
        r.lines.add(new String[] {"Quality is the average of the home's stats, location counted "
                + times(BuildTable.qualityWeight("location")) + " and comfort " + times(BuildTable.qualityWeight(
                        "comfort")) + ", and decor " + Math.round(BuildTable.decorFull) + " counts as 100. Upgrades,"
                + " furniture and house traits count through the stats they change. The Value tooltip shows what sets"
                + " the location.", null});
        if (base * mult > 100.5f) r.lines.add(new String[] {"Desirability stays between 0 and 100.", null});
        r.lines.add(new String[] {"How much the families of this colony want the home. On your colonies, the more they"
                + " want it, the sooner one of them buys it. The price you ask changes that too.", null});
        return r;
    }

    /** "Location A: 70", the number green above 55 and red below 45. */
    private static String[] score(String name, float v) {
        String num = String.valueOf(Math.round(v));
        String color = v >= 55f ? "+" : (v < 45f ? "-" : null);
        return color == null ? new String[] {name + ": " + num, null} : new String[] {name + ": " + num, null, num, color};
    }

    /** Adds a line "Name: +3 quality" in green or red when it is worth showing; returns the points. */
    private static float add(List<String[]> lines, String name, float v) {
        if (Math.abs(v) < 0.5f) return v;
        String num = (v > 0f ? "+" : "") + Math.round(v);
        lines.add(new String[] {name + ": " + num + " quality", null, num, v > 0f ? "+" : "-"});
        return v;
    }

    /** "three times", "1.5 times", "twice", "once". */
    private static String times(float w) {
        if (Math.abs(w - 1f) < 0.01f) return "once";
        if (Math.abs(w - 2f) < 0.01f) return "twice";
        if (Math.abs(w - 3f) < 0.01f) return "three times";
        return PropertyStats.two(w).replaceAll("0+$", "").replaceAll("\\.$", "") + " times";
    }

    /** "studios", "small houses", "shacks". */
    static String plural(String noun) {
        if (noun.endsWith("s") || noun.endsWith("sh") || noun.endsWith("ch")) return noun + "es";
        return noun + "s";
    }
}
