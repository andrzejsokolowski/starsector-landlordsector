package landlordsector;

/**
 * The hidden price rule, as plain numbers so it can be checked without the game.
 *
 * <p>The market multiplier runs from 0.25 to 4. Andrzej's scale (LLS-2, 2026-11-12): hazard 100 percent
 * is standard, 50 percent (Earth today) is perfection, 165 percent is still fine. Size 5 and 6 are the
 * standard market, 7 is big and 8 is huge. The worst place is a 275 percent magma world with pirates all
 * around.
 */
public final class Pricing {

    public static final float MULT_MIN = 0.25f;
    public static final float MULT_MAX = 4f;

    private Pricing() {
    }

    /**
     * @param size market size
     * @param stability 0 to 10
     * @param hazard hazard rating, 1 for 100 percent
     * @param pirates the market has the Pirate Activity condition
     * @param pathers the market has Pather Cells
     */
    public static float marketMult(int size, float stability, float hazard, boolean habitable, boolean mild,
            boolean pollution, boolean pirates, boolean pathers) {
        return marketMult(size, stability, hazard, habitable, mild, pollution, pirates, pathers ? 1f : 0f);
    }

    /** 1.15.1: {@code pathers} is how much the Luddic Path cells count ({@link #patherThreat}). */
    public static float marketMult(int size, float stability, float hazard, boolean habitable, boolean mild,
            boolean pollution, boolean pirates, float pathers) {
        float m = sizeMult(size) * stabilityMult(stability) * planetMult(hazard, habitable, mild, pollution)
                * dangerMult(pirates, pathers);
        return clamp(m, MULT_MIN, MULT_MAX);
    }

    /** 1.15.1: share of the Luddic Path cells' effect while their base is destroyed (Disrupted). */
    public static final float PATHER_DISRUPTED = 0.5f;

    /**
     * 1.15.1: how much Luddic Path cells count: active 1, disrupted (sleeper with a timeout, their base is gone)
     * {@link #PATHER_DISRUPTED}, sleeper 0.
     */
    public static float patherThreat(boolean sleeper, float sleeperTimeout) {
        if (!sleeper) return 1f;
        return sleeperTimeout > 0f ? PATHER_DISRUPTED : 0f;
    }

    /** Size 5 and 6 are standard (about 1). Small markets cost less, 7 and 8 much more. */
    public static float sizeMult(int size) {
        if (size <= 2) return 0.5f;
        switch (size) {
            case 3: return 0.6f;
            case 4: return 0.8f;
            case 5: return 0.95f;
            case 6: return 1.05f;
            case 7: return 1.3f;
            case 8: return 1.6f;
            default: return 1.6f + 0.3f * (size - 8);
        }
    }

    /** 0.75 at stability 0, 1 at 5, 1.25 at 10. */
    public static float stabilityMult(float stability) {
        return 0.75f + 0.05f * clamp(stability, 0f, 10f);
    }

    /**
     * Hazard 100 percent is 1. Better than that rises fast (50 percent gives 1.5), worse falls slowly
     * (165 percent gives 0.84, 275 percent 0.56, never under 0.35). A habitable world and a mild climate
     * add a little on top of what they already take off the hazard. Pollution takes some.
     */
    public static float planetMult(float hazard, boolean habitable, boolean mild, boolean pollution) {
        float m = hazard <= 1f ? 1f + (1f - Math.max(0.4f, hazard)) : Math.max(0.35f, 1f - (hazard - 1f) * 0.25f);
        if (habitable) m *= 1.1f;
        if (mild) m *= 1.1f;
        if (pollution) m *= 0.85f;
        return m;
    }

    /** Pirates nearby take 30 percent off, Pather cells 15. */
    public static float dangerMult(boolean pirates, boolean pathers) {
        return dangerMult(pirates, pathers ? 1f : 0f);
    }

    /** 1.15.1: active cells take 15% off, disrupted ones half that, sleepers nothing. */
    public static float dangerMult(boolean pirates, float pathers) {
        float m = 1f;
        if (pirates) m *= 0.7f;
        m *= 1f - 0.15f * clamp(pathers, 0f, 1f);
        return m;
    }

    /** Homes a market of this size has room for (0.5.0: one per point of size). */
    /**
     * Homes a market of this size has room for before its world's own multiplier (0.8.0): size 3 has 4, 4 has 6,
     * 5 has 9, 6 has 13, 7 has 18, 8 has 24, then 6 more per size. Below size 3: none.
     */
    public static int housingRoom(int size) {
        if (size < 3) return 0;
        int[] room = {4, 6, 9, 13, 18, 24};
        if (size - 3 < room.length) return room[size - 3];
        return 24 + 6 * (size - 8);
    }

    public static int listingCount(int size) {
        if (size < 3) return 0;
        return size;
    }

    /** Monthly rent before tariff. */
    public static float rent(float fullValue, float rentShare, float settingMult, float condition, float rentMult) {
        return fullValue * rentShare * settingMult * (0.5f + 0.5f * clamp(condition, 0f, 1f)) * rentMult;
    }

    /** Value of a property that is not condemned: 70 percent of the full value when worn out, all of it when new. */
    public static float value(float fullValue, float condition, boolean condemned, float landValue) {
        if (condemned) return fullValue * landValue;
        return fullValue * (0.7f + 0.3f * clamp(condition, 0f, 1f));
    }

    public static float repairCost(float fullValue, float condition, float repairFullCost) {
        return fullValue * (1f - clamp(condition, 0f, 1f)) * repairFullCost;
    }

    // ---- Property stats, all 0 to 100 ----

    /**
     * Comfort: the tier's base, plus or minus 20 for every 100 percent of hazard below or above 100 (at most
     * +12 and -40), a little more for a mild climate and a habitable world, less for pollution and for
     * station life. A worn home loses up to 40 percent of it.
     */
    public static float comfort(float tierComfort, Climate climate, boolean habitable, boolean mild,
            boolean pollution, float hazard, float condition) {
        float c = tierComfort + clamp((1f - hazard) * 20f, -40f, 12f);
        if (mild) c += 5f;
        if (habitable) c += 5f;
        if (pollution) c -= 10f;
        if (climate == Climate.STATION) c -= 5f;
        c *= 0.6f + 0.4f * clamp(condition, 0f, 1f);
        return clamp(c, 0f, 100f);
    }

    /** Tenant happiness from comfort, decor, the rent setting and the home's condition. */
    public static float happiness(float comfort, float decor, float settingDelta, float condition) {
        float h = 50f + (comfort - 50f) * 0.4f + decorHappiness(decor) + settingDelta
                + (clamp(condition, 0f, 1f) - 0.5f) * 40f;
        return clamp(h, 0f, 100f);
    }

    /** Decor 20 is a plain home (0). Bare walls cost up to 6 happiness, a fully furnished one adds 24 (0.3.8). */
    public static final float DECOR_PLAIN = 20f;

    public static float decorHappiness(float decor) {
        return (clamp(decor, 0f, 100f) - DECOR_PLAIN) * 0.3f;
    }

    /**
     * Security 50 is neutral: tenants gain up to 5 happiness from a safe home and lose up to 5 in a lawless one.
     * 0.5.0 (Andrzej: "A drug lord tenant wants high security for HIS home, just not police"): criminals too; they
     * hate the police and spying on their colony instead. {@code criminal} is no longer used.
     */
    public static float securityHappiness(float security, boolean criminal) {
        return (clamp(security, 0f, 100f) - 50f) * 0.1f;
    }

    /** Wear speed: unhappy tenants (0) wear a home 1.5 times as fast, happy ones (100) half as fast. */
    /** 1.12.1: condition a happy tenant repairs in a month: none at {@code from} or below, {@code atBest} at 100. */
    public static float happyRepair(float happiness, float atBest, float from) {
        if (happiness <= from || from >= 100f) return 0f;
        return atBest * (clamp(happiness, 0f, 100f) - from) / (100f - from);
    }

    public static float wearMult(float happiness) {
        return 1.5f - clamp(happiness, 0f, 100f) / 100f;
    }


    /**
     * Security from stability (6 a point) plus the best military building and the best ground defense,
     * minus 15 for pirate activity and 10 for Pather cells.
     */
    public static float security(float stability, float military, float defenses, boolean pirates,
            boolean pathers) {
        return security(stability, military, defenses, pirates, pathers ? 1f : 0f);
    }

    /** 1.15.1: active cells -10, disrupted -5, sleepers 0. */
    public static float security(float stability, float military, float defenses, boolean pirates, float pathers) {
        float s = clamp(stability, 0f, 10f) * 6f + military + defenses;
        if (pirates) s -= 15f;
        s -= patherSecurity(pathers);
        return clamp(s, 0f, 100f);
    }

    /** 1.15.1: security lost to Luddic Path cells that count this much. */
    public static float patherSecurity(float pathers) {
        return 10f * clamp(pathers, 0f, 1f);
    }

    /** Raids and disruption hurt a well-guarded home less: a third less at security 50, two thirds at 100. */
    public static float damageMult(float security) {
        return 1f - clamp(security, 0f, 100f) / 150f;
    }

    /** Decor adds up to a quarter to the value. */
    public static float decorValueMult(float decor) {
        return 1f + clamp(decor, 0f, 100f) / 400f;
    }

    /** Decor raises the reputation cheap rent earns (and greedy rent costs), up to double. */
    public static float decorRepMult(float decor) {
        return 1f + clamp(decor, 0f, 100f) / 100f;
    }

    /**
     * Lower edges of the grades S+ to D (author, 2026-11-12). Anything under the last is F. 2.7.0: no E
     * (the author, 2026-12-13: "do letter gradings in other media skip the letter E? It's A, B, C, D, F"); D reaches down to 0.5.
     */
    private static final float[] GRADE_EDGES = {3.0f, 2.0f, 1.5f, 1.05f, 0.75f, 0.5f};
    private static final String[] GRADES = {"S+", "S", "A", "B", "C", "D", "F"};

    /**
     * The location grade S+, S, A, B, C, D or F from the market multiplier. A standard world (size 5
     * or 6, stability 5, hazard 100 percent) is C, an Earth-like one S.
     */
    public static String grade(float marketMult) {
        for (int i = 0; i < GRADE_EDGES.length; i++) {
            if (marketMult >= GRADE_EDGES[i]) return GRADES[i];
        }
        return GRADES[GRADES.length - 1];
    }

    /** Share of eligible markets with an agent at a time: the base share, more for big markets. */
    public static float agentShare(float base, int size) {
        return clamp(base * (0.6f + 0.2f * (size - 3)), 0.05f, 0.6f);
    }

    /**
     * Monthly arrival chance for a market without an agent, so that on average {@code share} of markets
     * have one when agents stay {@code stayMonths}.
     */
    public static float agentArrival(float share, float stayMonths) {
        float s = clamp(share, 0.01f, 0.95f);
        return clamp(s / (stayMonths * (1f - s)), 0f, 1f);
    }

    public static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
