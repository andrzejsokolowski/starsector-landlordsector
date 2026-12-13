package landlordsector;

/** Tenant math as plain numbers, checked without the game (checkRules). */
public final class TenantRules {

    /** Happiness from each liked tag in the home, and lost to each disliked one. */
    public static final float LIKE = 8f;
    public static final float DISLIKE = 15f;
    /** Below this a tenant may move out. */
    public static final float MOVE_OUT_BELOW = 15f;
    /** Applicants and pool tenants wait this many days, then look elsewhere. */
    public static final float APPLICANT_DAYS = 30f;
    public static final float POOL_DAYS = 60f;
    public static final int MAX_APPLICANTS = 3;
    /** An empty home wears this much slower than a rented one. */
    public static final float VACANT_WEAR = 0.25f;

    private static final float[] TIER_DAMAGE = {2f, 1.6f, 1.2f, 1f, 0.8f, 0.6f};

    private TenantRules() {
    }

    public static final int MAX_WEALTH = 6;
    // 2.7.0: F instead of E (the author, 2026-12-13: "do letter gradings in other media skip the letter E? It's A, B, C, D, F").
    private static final String[] WEALTH = {"F", "D", "C", "B", "A", "S"};

    /** Wealth 1 to 6 as a letter, F, D, C, B, A, S, like the location grades. */
    public static String wealthLetter(int wealth) {
        return WEALTH[Math.max(1, Math.min(MAX_WEALTH, wealth)) - 1];
    }

    /*
     * Wealth and the home (0.3.3, Andrzej: "a wealth S guy ... should want a villa or a mansion ... a pirate would
     * never be able to afford a villa, despite it being set to less rent"). Each wealth fits one tier: E a shack,
     * D a studio, C a small house, B a house, A a villa, S an estate. The rent setting moves a home's price level
     * by at most one tier (Charity -1, Low -0.5, High +0.5, Greedy +1), so it matters less than the tier.
     */

    /** Happiness lost per tier of price level above what the tenant can pay. */
    public static final float STRETCH = 20f;
    /** More than one tier above: they cannot pay it at all. They do not move in; a tenant already there leaves soon. */
    public static final float CANT_AFFORD = 40f;
    /** Two tiers below their wealth: beneath them. */
    public static final float BENEATH = 15f;
    /** Three or more tiers below: they would not live there. */
    public static final float FAR_BENEATH = 30f;

    /** The tier a tenant of this wealth fits: E (1) a shack (0) to S (6) an estate (5). */
    public static int fitTier(int wealth) {
        return Math.max(1, Math.min(MAX_WEALTH, wealth)) - 1;
    }

    /** How far the rent setting moves a home's price level, in tiers. Free is handled on its own: anyone affords it. */
    public static float settingShift(RentSetting s) {
        switch (s) {
            case FREE: return -1.5f;
            case CHARITY: return -1f;
            case LOW: return -0.5f;
            case HIGH: return 0.5f;
            case GREEDY: return 1f;
            default: return 0f;
        }
    }

    /*
     * Taste (0.3.8, Andrzej: "traits that make them prefer larger houses they can't afford, and smaller houses
     * despite being rich"). A trait's homeShift moves the home size a tenant wants: Social climber +1, Frugal -1.
     * What they can pay never changes; a home above their wealth up to the size they want costs no happiness, and a
     * home counts as too small from the size they want.
     */

    /** The tier this tenant wants: the tier their wealth fits, moved by their traits. */
    public static int desiredTier(int wealth, int shift) {
        return Math.max(0, Math.min(MAX_WEALTH - 1, fitTier(wealth) + shift));
    }

    public static float pricePenalty(int tier, RentSetting s, int wealth, int shift) {
        if (s == RentSetting.FREE) return 0f;
        float o = over(tier, s, wealth);
        if (o > 1.001f) return CANT_AFFORD;
        float above = tier + settingShift(s) - Math.max(fitTier(wealth), desiredTier(wealth, shift));
        return above > 0f ? STRETCH * above : 0f;
    }

    public static float beneathPenalty(int tier, int wealth, int shift) {
        return beneathPenalty(tier, wealth, shift, RentSetting.NORMAL);
    }

    /**
     * Free rent (Andrzej, 0.3.9): "rich people still won't live in shacks, even for free - but they may go down
     * from an estate to a house for free living". On Free a home counts one size less far below what they want.
     */
    public static int belowWanted(int tier, int wealth, int shift, RentSetting s) {
        int b = desiredTier(wealth, shift) - tier;
        return s == RentSetting.FREE ? b - 1 : b;
    }

    public static float beneathPenalty(int tier, int wealth, int shift, RentSetting s) {
        int b = belowWanted(tier, wealth, shift, s);
        if (b >= 3) return FAR_BENEATH;
        return b == 2 ? BENEATH : 0f;
    }

    public static boolean wouldLiveIn(int tier, int wealth, int shift) {
        return wouldLiveIn(tier, wealth, shift, RentSetting.NORMAL);
    }

    public static boolean wouldLiveIn(int tier, int wealth, int shift, RentSetting s) {
        return belowWanted(tier, wealth, shift, s) < 3;
    }

    public static boolean fits(int tier, RentSetting s, int wealth, int shift) {
        return canAfford(tier, s, wealth) && wouldLiveIn(tier, wealth, shift, s);
    }

    /** Tiers of price level above what the tenant pays happily (0 or less: fine). */
    public static float over(int tier, RentSetting s, int wealth) {
        return tier + settingShift(s) - fitTier(wealth);
    }

    /** Tiers the home is below what the tenant is used to (the rent setting does not matter here). */
    public static int below(int tier, int wealth) {
        return fitTier(wealth) - tier;
    }

    /** Anyone can take a home on Free rent (Andrzej, 0.3.9: "Free should be free"). */
    public static boolean canAfford(int tier, RentSetting s, int wealth) {
        if (s == RentSetting.FREE) return true;
        return over(tier, s, wealth) <= 1.001f;
    }

    public static boolean wouldLiveIn(int tier, int wealth) {
        return below(tier, wealth) < 3;
    }

    /** True when the tenant would move into this home at this rent. */
    public static boolean fits(int tier, RentSetting s, int wealth) {
        return canAfford(tier, s, wealth) && wouldLiveIn(tier, wealth);
    }

    /** Happiness lost to the price: a stretch, or more than they can pay. */
    public static float pricePenalty(int tier, RentSetting s, int wealth) {
        float o = over(tier, s, wealth);
        if (o > 1.001f) return CANT_AFFORD;
        return o > 0f ? STRETCH * o : 0f;
    }

    /** Happiness lost to a home beneath them. */
    public static float beneathPenalty(int tier, int wealth) {
        int b = below(tier, wealth);
        if (b >= 3) return FAR_BENEATH;
        return b == 2 ? BENEATH : 0f;
    }

    /** A tenant's happiness on top of the home's base happiness. */
    public static float tenantHappiness(float homeHappiness, float traitHappiness, int liked, int disliked,
            float wealthPenalty, float mood) {
        float h = homeHappiness + traitHappiness + LIKE * liked - DISLIKE * disliked - wealthPenalty + mood;
        return Pricing.clamp(h, 0f, 100f);
    }

    /**
     * An applicant's wealth for a home: people who answer an advert look for that kind of home, so the tier sets
     * the wealth. The faction tilts it by half its own wealth (base 3), the roll by one either way.
     */
    public static int applicantWealth(int tier, int factionWealth, int roll) {
        return tier + 1 + Math.round((factionWealth - 3) * 0.5f) + roll;
    }

    /** Daily chance an advertised home gets an applicant. Better places and cheaper rent draw more. */
    public static float arrivalChance(float marketMult, float comfort, RentSetting setting) {
        // 1.17.0: Rule Book's Empty Halls / Waiting List (RuleHooks); Waiting List's golden level: every day.
        if (RuleHooks.applicantEveryDay()) return 1f;
        float c = 0.06f * Pricing.clamp(marketMult, 0.5f, 2f) * Pricing.clamp(comfort / 50f, 0.5f, 1.5f)
                * settingDraw(setting) * RuleHooks.applicantMult();
        return Pricing.clamp(c, 0f, 0.5f);
    }

    public static float settingDraw(RentSetting s) {
        switch (s) {
            case FREE: return 2.5f;
            case CHARITY: return 1.8f;
            case LOW: return 1.4f;
            case HIGH: return 0.7f;
            case GREEDY: return 0.45f;
            default: return 1f;
        }
    }

    /** Bad events get rarer on cheap rent and more common on greedy rent, beyond what happiness does. */
    public static float settingBadMult(RentSetting s) {
        switch (s) {
            case FREE: return 0.5f;
            case CHARITY: return 0.6f;
            case LOW: return 0.8f;
            case HIGH: return 1.25f;
            case GREEDY: return 1.5f;
            default: return 1f;
        }
    }

    /**
     * How likely one event is, before the others are weighed against it.
     *
     * @param traitMult the tenant's traits' multipliers for this event, multiplied together
     * @param tier 0 shack to 5 estate
     */
    public static float eventWeight(boolean good, boolean damage, boolean crime, float baseWeight, float traitMult,
            float happiness, RentSetting setting, int tier, float security) {
        float h = Pricing.clamp(happiness, 0f, 100f);
        float w = Math.max(0f, baseWeight) * Math.max(0f, traitMult);
        if (good) {
            w *= 0.5f + h / 50f;
        } else {
            w *= 0.5f + (100f - h) / 50f;
            w *= settingBadMult(setting);
            w *= RuleHooks.badEventMult(); // 1.17.0: Rule Book's Bad Omens / Good Neighbors
        }
        if (damage) w *= TIER_DAMAGE[Math.max(0, Math.min(TIER_DAMAGE.length - 1, tier))];
        if (crime) w *= 1.5f - Pricing.clamp(security, 0f, 100f) / 100f;
        return w;
    }

    /** Daily chance an unhappy tenant moves out: one in 30 below the line, never for loyal tenants. */
    public static float moveOutChance(float happiness, boolean loyal) {
        if (loyal) return 0f;
        return happiness < MOVE_OUT_BELOW ? 1f / 30f : 0f;
    }

    /** What screening one applicant costs: half a month's Normal rent, at least 500. */
    public static float screeningFee(float normalRent) {
        return Math.max(500f, normalRent * 0.5f);
    }

    /** The monthly screening service: a tenth of the Normal rent. It halves bad traits in applicants. */
    public static float screeningService(float normalRent) {
        return Math.max(100f, normalRent * 0.1f);
    }

    public static final float SCREENED_BAD_MULT = 0.5f;

    // ---- Health (0.4.0). The thresholds and base come from levels.json. ----

    /** 0 at or above {@code sickBelow}, 1 at health 0. */
    public static float sickness(float health, float sickBelow) {
        if (sickBelow <= 0f) return 0f;
        return Pricing.clamp((sickBelow - health) / sickBelow, 0f, 1f);
    }

    /**
     * How sickness changes an event's weight: sick-only events (falling sick) are 0 for healthy tenants and up to 3
     * times their weight at health 0; others go from 1 to {@code sickMult} (missed rent: 2).
     */
    public static float sickWeight(boolean sickOnly, float sickMult, float health, float sickBelow) {
        float s = sickness(health, sickBelow);
        if (sickOnly) return 3f * s;
        return 1f + (sickMult - 1f) * s;
    }

    /** Health lost in a worn home: none from 50% condition up, all of {@code wornHealth} at 0%. */
    public static float wornHealth(float condition, float wornHealth) {
        float c = Pricing.clamp(condition, 0f, 1f);
        return c >= 0.5f ? 0f : -(0.5f - c) / 0.5f * wornHealth;
    }

    /** Daily chance a very sick tenant moves out to get treatment: one in 30 below the line, never loyal ones. */
    public static float treatmentChance(float health, float treatmentBelow, boolean loyal) {
        if (loyal) return 0f;
        return health < treatmentBelow ? 1f / 30f : 0f;
    }

    /**
     * Tenant health events (0.5.0, Andrzej: "A high health reduces the chances of negative health events"): bad ones
     * 0.1 at health 96 and up, 1 at 60, 2.5 at 0; good ones 1.6 at 96 and up, 1 at 60, 0.2 at 12 and below.
     */
    public static float healthWeight(boolean good, float health) {
        float h = Pricing.clamp(health, 0f, 100f);
        if (good) return Pricing.clamp(h / 60f, 0.2f, 1.6f);
        return Pricing.clamp((100f - h) / 40f, 0.1f, 2.5f);
    }

    /** An event that only happens below {@code maxHealth}: 0 above it, rising to 2 at health 0. */
    public static float belowWeight(float maxHealth, float health) {
        if (maxHealth <= 0f) return 1f;
        if (health >= maxHealth) return 0f;
        return 2f * (maxHealth - Pricing.clamp(health, 0f, 100f)) / maxHealth;
    }

    /** How likely one tenant event is, before the others are weighed against it (0.5.0). */
    public static float tenantEventWeight(boolean good, boolean healthEvent, boolean crime, float baseWeight,
            float traitMult, float health, float security) {
        float w = Math.max(0f, baseWeight) * Math.max(0f, traitMult);
        if (!good) w *= RuleHooks.badEventMult(); // 1.17.0: Rule Book's Bad Omens / Good Neighbors
        if (healthEvent) w *= healthWeight(good, health);
        if (crime) w *= 1.5f - Pricing.clamp(security, 0f, 100f) / 100f;
        return w;
    }

    /** What one home level costs: per step, times the level, times the tenant's multiplier. */
    public static float levelCost(float perStep, int level, float mult) {
        return perStep * Math.max(0, level) * Math.max(0f, mult);
    }
}
