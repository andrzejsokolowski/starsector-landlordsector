package landlordsector;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.characters.PersonAPI;

import landlordsector.data.TenantTraits;

/** Makes tenants: name and portrait from their faction, traits from the faction and the market. */
public final class Tenants {

    private static final String[] FIRST = {"Ada", "Bren", "Cato", "Dara", "Emil", "Fenna", "Gus", "Hela", "Ivo",
        "Juno", "Kass", "Lio", "Mira", "Nils", "Oona", "Pell", "Quin", "Rhea", "Soren", "Tova"};
    private static final String[] LAST = {"Arden", "Brask", "Corvin", "Drake", "Esker", "Fallow", "Grail",
        "Hale", "Ingram", "Joss", "Kade", "Lorne", "Marsh", "Nore", "Orrin", "Pike", "Quell", "Rook", "Sable", "Teague"};

    private Tenants() {
    }

    public static Set<String> conditions(MarketAPI m) {
        if (m == null || m.getConditions() == null) return Collections.emptySet();
        Set<String> s = new HashSet<>();
        for (MarketConditionAPI c : m.getConditions()) {
            // A suppressed condition (Filtered Air hiding pollution, for example) has no effect, so it does not count.
            if (c != null && c.getId() != null && !m.isConditionSuppressed(c.getId())) s.add(c.getId());
        }
        return s;
    }

    /**
     * A new tenant.
     *
     * @param factionId where the tenant comes from: their name, portrait, wealth and traits
     * @param market where they are found: its conditions weigh the traits (may be null)
     * @param badMult multiplies the chance of bad traits (screening service 0.5, good finders lower)
     * @param screened all traits visible
     */
    public static Tenant create(String factionId, MarketAPI market, float badMult, boolean screened, String source,
            Random random) {
        return create(factionId, market, badMult, screened, source, random, 0, java.util.Collections.emptyMap());
    }

    /**
     * A new tenant, shaped by a headhunter's perks.
     *
     * @param wealthShift added to the tenant's wealth
     * @param traitBoost multiplies the chance of these traits
     */
    public static Tenant create(String factionId, MarketAPI market, float badMult, boolean screened, String source,
            Random random, int wealthShift, java.util.Map<String, Float> traitBoost) {
        return create(factionId, market, badMult, screened, source, random, wealthShift, traitBoost, -1);
    }

    /**
     * A new tenant.
     *
     * @param forTier the tier (0 shack to 5 estate) of the home they answer an advert for, which sets their wealth
     *        (TenantRules.applicantWealth); -1 for headhunters' tenants, whose wealth comes from the faction alone
     */
    public static Tenant create(String factionId, MarketAPI market, float badMult, boolean screened, String source,
            Random random, int wealthShift, java.util.Map<String, Float> traitBoost, int forTier) {
        Tenant t = new Tenant();
        t.id = Portfolio.get().newId();
        t.factionId = factionId;
        t.source = source;
        t.screened = screened;
        t.shown = 1;
        t.since = Global.getSector().getClock().getTimestamp();
        // 1.17.0: Rule Book's Problem Tenants / Model Tenants (RuleHooks); Problem Tenants' golden level: bad traits only.
        badMult *= RuleHooks.badTraitMult();
        if (RuleHooks.onlyBadTraits()) {
            java.util.Map<String, Float> onlyBad = new java.util.HashMap<>();
            if (traitBoost != null) onlyBad.putAll(traitBoost);
            for (TenantTraits.Def d : TenantTraits.all()) if (!Boolean.FALSE.equals(d.good)) onlyBad.put(d.id, 0f);
            traitBoost = onlyBad;
        }
        List<String> traits = TenantTraits.roll(factionId, conditions(market), badMult, traitBoost, random);
        // Show a random one first, so the visible trait does not always come from the same end of the list.
        Collections.shuffle(traits, random);
        t.traits = traits;
        int roll = random.nextInt(3) - 1;
        int base = TenantTraits.baseWealth(factionId);
        int wealth = (forTier >= 0 ? TenantRules.applicantWealth(forTier, base, roll) : base + roll) + wealthShift;
        for (String id : traits) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d != null) wealth += d.wealth;
        }
        t.wealth = Math.max(1, Math.min(TenantRules.MAX_WEALTH, wealth));
        nameAndFace(t, factionId, random);
        return t;
    }

    private static void nameAndFace(Tenant t, String factionId, Random random) {
        try {
            FactionAPI f = Global.getSector().getFaction(factionId);
            PersonAPI p = f != null ? f.createRandomPerson(random) : null;
            if (p != null) {
                t.name = p.getNameString();
                t.portrait = p.getPortraitSprite();
                if (p.getGender() == com.fs.starfarer.api.characters.FullName.Gender.FEMALE) t.gender = "F";
                else if (p.getGender() == com.fs.starfarer.api.characters.FullName.Gender.MALE) t.gender = "M";
            }
        } catch (Throwable ignored) {
            // A faction that cannot make people still gets tenants, with a plain name.
        }
        if (t.name == null || t.name.trim().isEmpty()) {
            t.name = FIRST[random.nextInt(FIRST.length)] + " " + LAST[random.nextInt(LAST.length)];
        }
    }

    /**
     * The faction's own interface color (Hegemony orange, Tri-Tachyon light blue, pirates red...), shown on a
     * tenant's name instead of "From Hegemony" (Andrzej, 0.3.6).
     */
    public static java.awt.Color factionColor(String factionId) {
        try {
            FactionAPI f = Global.getSector().getFaction(factionId);
            if (f != null && f.getBaseUIColor() != null) return f.getBaseUIColor();
        } catch (Throwable ignored) {
        }
        return com.fs.starfarer.api.util.Misc.getHighlightColor();
    }

    /**
     * Trait odds for people answering an advert for a home with these house traits (Andrzej, 0.3.8: "an allergic
     * person won't apply for a floral garden home"): traits that like something here 1.5 times as likely, traits
     * that hate something here a third as likely.
     */
    public static java.util.Map<String, Float> fitBoost(List<String> houseTraits) {
        java.util.Map<String, Float> out = new java.util.HashMap<>();
        java.util.Set<String> tags = landlordsector.data.HouseTraits.tags(houseTraits);
        if (tags.isEmpty()) return out;
        for (TenantTraits.Def d : TenantTraits.all()) {
            float m = 1f;
            for (String t : d.likes) if (tags.contains(t)) m = 1.5f;
            for (String t : d.dislikes) if (tags.contains(t)) m = Math.min(m, 1f) * 0.33f;
            if (m != 1f) out.put(d.id, m);
        }
        return out;
    }

    /** The faction's display name, or the id when the faction is not in this game. */
    public static String factionName(String factionId) {
        try {
            FactionAPI f = Global.getSector().getFaction(factionId);
            if (f != null) return f.getDisplayName();
        } catch (Throwable ignored) {
        }
        return factionId;
    }
}
