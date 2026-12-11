package landlordsector;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;

/**
 * 1.17.0 (RBR-37, author, 2026-12-08: "landlordsector can get some rules [...] put it into a separate category that
 * exists only if the mod is installed alongside rulebook renewed"): what Rule Book - Renewed's Landlordsector rules
 * change. Rule Book writes these sector memory keys while one of its rules is on and removes them when it goes off.
 * The keys are the whole contract: this mod never names Rule Book, and without it every value here is neutral.
 *
 * Multipliers are 1 when unset; flags false; limits fall back to this mod's own numbers.
 */
public final class RuleHooks {

    public static final String PREFIX = "$lls_rb_";
    /** Rent only (not fees, tips or lease fees, which follow the LunaLib rent setting). */
    public static final String RENT = PREFIX + "rentMult";
    /** The monthly wear of every home (not raid, bombardment or event damage). */
    public static final String WEAR = PREFIX + "wearMult";
    public static final String REPAIR = PREFIX + "repairMult";
    /** Renovation prices. A cheaper renovation adds less value, in step with its price (see Installed.paid). */
    public static final String RENOVATION = PREFIX + "renovationMult";
    /** Weight of bad home and tenant events. */
    public static final String BAD_EVENTS = PREFIX + "badEventMult";
    /** Weight of bad traits in new tenants. */
    public static final String BAD_TRAITS = PREFIX + "badTraitMult";
    /** True: new tenants only get bad traits. */
    public static final String ONLY_BAD_TRAITS = PREFIX + "onlyBadTraits";
    /** Daily chance that an advertised home gets an applicant. */
    public static final String APPLICANTS = PREFIX + "applicantMult";
    /** True: an advertised home gets an applicant every day. */
    public static final String APPLICANT_DAILY = PREFIX + "applicantEveryDay";
    /** Happiness added to every tenant (partners at home excluded), then held between the limits below. */
    public static final String HAPPINESS = PREFIX + "happinessAdd";
    public static final String HAPPINESS_MIN = PREFIX + "happinessMin";
    public static final String HAPPINESS_MAX = PREFIX + "happinessMax";
    /** The name shown in the happiness tooltip for the change (the rule's name). */
    public static final String HAPPINESS_LABEL = PREFIX + "happinessLabel";
    /** Home value change a month, as a share (0.05 = +5%), on top of the random drift. */
    public static final String VALUE_DRIFT = PREFIX + "valueDrift";
    /** Limits of the value drift, as shares of a home's base value (this mod's own: 0.7 and 1.4). */
    public static final String VALUE_MIN = PREFIX + "valueMin";
    public static final String VALUE_MAX = PREFIX + "valueMax";
    public static final String INTEREST = PREFIX + "interestMult";
    /** Homes you may own on top of the LunaLib limit (negative: fewer, at least one). */
    public static final String HOMES_ADD = PREFIX + "homesAdd";
    /** The most homes you may own whatever the setting says; unset or 0: no such cap. */
    public static final String HOMES_CAP = PREFIX + "homesCap";
    /** True: no limit on homes. */
    public static final String NO_HOME_LIMIT = PREFIX + "noHomeLimit";
    /** 2.0.0 construction (the author: rules "to improve or detriment built housing time, cost, trait rolls"). */
    public static final String BUILD_COST = PREFIX + "buildCostMult";
    public static final String BUILD_TIME = PREFIX + "buildTimeMult";
    /** Multiplies the chance of bad house traits on homes you build. */
    public static final String BUILD_FLAWS = PREFIX + "buildFlawMult";

    private RuleHooks() {}

    private static MemoryAPI memory() {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null ? null : sector.getMemoryWithoutUpdate();
        } catch (Throwable t) {
            return null;
        }
    }

    private static float number(String key, float fallback) {
        MemoryAPI m = memory();
        if (m == null || !m.contains(key)) return fallback;
        Object v = m.get(key);
        return v instanceof Number ? ((Number) v).floatValue() : fallback;
    }

    private static boolean flag(String key) {
        MemoryAPI m = memory();
        return m != null && m.contains(key) && Boolean.TRUE.equals(m.get(key));
    }

    private static float mult(String key) {
        return Math.max(0f, number(key, 1f));
    }

    public static float rentMult() {
        return mult(RENT);
    }

    public static float wearMult() {
        return mult(WEAR);
    }

    public static float repairMult() {
        return mult(REPAIR);
    }

    public static float renovationMult() {
        return mult(RENOVATION);
    }

    /** The share of the full price a renovation bought now pays, or null when it pays at least the full price. */
    public static Float renovationPaid() {
        float m = renovationMult();
        return m < 0.999f ? m : null;
    }

    public static float badEventMult() {
        return mult(BAD_EVENTS);
    }

    public static float badTraitMult() {
        return mult(BAD_TRAITS);
    }

    public static boolean onlyBadTraits() {
        return flag(ONLY_BAD_TRAITS);
    }

    public static float applicantMult() {
        return mult(APPLICANTS);
    }

    public static boolean applicantEveryDay() {
        return flag(APPLICANT_DAILY);
    }

    /** A tenant's happiness after the rules: the flat change, then the limits, always 0 to 100. */
    public static float happiness(float h) {
        float r = h + number(HAPPINESS, 0f);
        r = Math.max(r, number(HAPPINESS_MIN, 0f));
        r = Math.min(r, number(HAPPINESS_MAX, 100f));
        return Pricing.clamp(r, 0f, 100f);
    }

    public static String happinessLabel() {
        MemoryAPI m = memory();
        if (m == null || !m.contains(HAPPINESS_LABEL)) return "Rule Book";
        Object v = m.get(HAPPINESS_LABEL);
        return v instanceof String && !((String) v).isEmpty() ? (String) v : "Rule Book";
    }

    public static float valueDrift() {
        return number(VALUE_DRIFT, 0f);
    }

    public static float valueMin(float own) {
        return number(VALUE_MIN, own);
    }

    public static float valueMax(float own) {
        return number(VALUE_MAX, own);
    }

    public static float interestMult() {
        return mult(INTEREST);
    }

    public static float buildCostMult() {
        return mult(BUILD_COST);
    }

    public static float buildTimeMult() {
        return mult(BUILD_TIME);
    }

    public static float buildFlawMult() {
        return mult(BUILD_FLAWS);
    }

    /** The most homes the player may own, 0 for no limit, from the LunaLib limit {@code own} (0: no limit). */
    public static int maxProperties(int own) {
        if (flag(NO_HOME_LIMIT)) return 0;
        int cap = Math.round(number(HOMES_CAP, 0f));
        if (own <= 0) return Math.max(0, cap);
        int r = Math.max(1, own + Math.round(number(HOMES_ADD, 0f)));
        return cap > 0 ? Math.min(r, cap) : r;
    }
}
