package landlordsector.ui;

import java.util.ArrayList;
import java.util.List;

import landlordsector.RentSetting;
import landlordsector.TenantRules;
import landlordsector.data.FinderDefs;
import landlordsector.data.HouseTraits;
import landlordsector.data.TenantTraits;

/** Tooltip lines: what a trait, a stat or a headhunter does. {text, "+"} green, {text, "-"} red, {text, null} plain. */
public final class Tips {

    private Tips() {
    }

    private static void add(List<String[]> out, String text, String color) {
        out.add(new String[] {text, color});
    }

    private static String signed(float v) {
        return (v > 0 ? "+" : "") + Math.round(v);
    }

    /** What a house trait does, and which tenant traits like or hate it; the value line last (0.6.0). */
    public static List<String[]> houseTrait(HouseTraits.Def d) {
        List<String[]> out = houseTraitEffects(d);
        String[] v = valueLine(d);
        if (v != null) {
            if (out.size() == 1 && "No effect on its own.".equals(out.get(0)[0])) out.clear();
            out.add(v);
        }
        return out;
    }

    /** Andrzej, 0.6.1: "Multiplies base home value by 1.05x", always the last line. Null when it does not. */
    static String[] valueLine(HouseTraits.Def d) {
        if (Math.abs(d.price - 1f) < 0.0005f) return null;
        return new String[] {"Multiplies base home value by " + round2(d.price) + "x", d.price > 1f ? "+" : "-"};
    }

    private static List<String[]> houseTraitEffects(HouseTraits.Def d) {
        List<String[]> out = new ArrayList<>();
        // Home levels first (0.4.0): "Heat -1", green when it helps.
        for (java.util.Map.Entry<String, Float> e : d.levels.entrySet()) {
            landlordsector.data.Levels.Def ld = landlordsector.data.Levels.get(e.getKey());
            if (ld == null || e.getValue() == 0f) continue;
            add(out, landlordsector.data.Levels.change(ld, e.getValue()),
                    landlordsector.data.Levels.helps(ld, e.getValue()) ? "+" : "-");
        }
        // Environment (0.5.0): "Quieter (+20)".
        for (java.util.Map.Entry<String, Float> e : d.env.entrySet()) {
            landlordsector.data.Environment.Score sc = landlordsector.data.Environment.score(e.getKey());
            if (sc == null || e.getValue() == 0f) continue;
            add(out, landlordsector.data.Environment.change(sc, e.getValue()), e.getValue() > 0f ? "+" : "-");
        }
        if (d.comfort != 0f) add(out, signed(d.comfort) + " comfort", d.comfort > 0 ? "+" : "-");
        if (d.decor != 0f) add(out, signed(d.decor) + " decor", d.decor > 0 ? "+" : "-");
        if (d.happiness != 0f) add(out, signed(d.happiness) + " tenant happiness", d.happiness > 0 ? "+" : "-");
        if (d.health != 0f) add(out, signed(d.health) + " tenant health", d.health > 0 ? "+" : "-");
        if (d.kidsHappiness() != 0f) {
            add(out, signed(d.kidsHappiness()) + " happiness for tenants with kids", d.kidsHappiness() > 0 ? "+" : "-");
        }
        if (d.kidsHealth() != 0f) {
            add(out, signed(d.kidsHealth()) + " health for tenants with kids", d.kidsHealth() > 0 ? "+" : "-");
        }
        if (d.security != 0f) add(out, signed(d.security) + " security", d.security > 0 ? "+" : "-");
        if (d.wear != 1f) {
            int pct = Math.round(Math.abs(d.wear - 1f) * 100f);
            add(out, "Wears out " + pct + "% " + (d.wear < 1f ? "slower" : "faster"), d.wear < 1f ? "+" : "-");
        }
        List<String> likes = new ArrayList<>();
        List<String> hates = new ArrayList<>();
        for (TenantTraits.Def t : TenantTraits.all()) {
            for (String tag : d.tags) {
                if (t.likes.contains(tag) && !likes.contains(t.name)) likes.add(t.name);
                if (t.dislikes.contains(tag) && !hates.contains(t.name)) hates.add(t.name);
            }
        }
        for (java.util.Map.Entry<String, Float> e : d.cancels.entrySet()) {
            add(out, "Cancels " + conditionName(e.getKey()) + " in this home (hazard -"
                    + Math.round(e.getValue() * 100f) + "%)", "+");
        }
        for (String[] line : eventKinds(d.events)) out.add(line);
        List<Boolean> likeGood = new ArrayList<>(), hateGood = new ArrayList<>();
        for (String n : likes) likeGood.add(TenantTraits.byName(n));
        for (String n : hates) hateGood.add(TenantTraits.byName(n));
        if (!likes.isEmpty()) out.add(named("Liked by", "+", likes, likeGood, " (+" + Math.round(TenantRules.LIKE) + ")"));
        if (!hates.isEmpty()) out.add(named("Hated by", "-", hates, hateGood, " (-" + Math.round(TenantRules.DISLIKE) + ")"));
        if (d.mark) add(out, "Repairs clean it off.", null);
        if (out.isEmpty()) add(out, "No effect on its own.", null);
        return out;
    }

    /**
     * "Likes homes that are Tranquil, Smoggy (+8)": the plain line with only the verb and each trait name
     * colored, each name by its own good or bad, so a tenant who likes a bad trait shows a green verb and a red
     * name (Andrzej, 0.3.6).
     */
    static String[] named(String verb, String verbColor, List<String> names, List<Boolean> good, String tail) {
        String text = verb + (verb.endsWith("by") ? ": " : " homes that are ") + String.join(", ", names) + tail;
        String[] line = new String[4 + names.size() * 2];
        line[0] = text;
        line[1] = null;
        line[2] = verb;
        line[3] = verbColor;
        for (int i = 0; i < names.size(); i++) {
            Boolean g = good.get(i);
            line[4 + i * 2] = names.get(i);
            line[5 + i * 2] = g == null ? null : (g ? "+" : "-");
        }
        return line;
    }

    private static String conditionName(String id) {
        try {
            String n = com.fs.starfarer.api.Global.getSettings().getMarketConditionSpec(id).getName();
            if (n != null && !n.isEmpty()) return n;
        } catch (Throwable ignored) {
            // Not in this game, or no game (checks).
        }
        return id.replace('_', ' ');
    }

    /**
     * 1.0.1 (Andrzej: "list all the COMBINED effects of all upgrades, instead of '23 built'"): every built upgrade's
     * effects added up, in the house trait tooltip format.
     */
    public static List<String[]> upgradeTotals(java.util.Collection<String> ids) {
        HouseTraits.Def sum = new HouseTraits.Def();
        java.util.Map<String, Float> levels = new java.util.LinkedHashMap<>(), env = new java.util.LinkedHashMap<>(),
                kids = new java.util.LinkedHashMap<>(), events = new java.util.LinkedHashMap<>(),
                cancels = new java.util.LinkedHashMap<>();
        java.util.Set<String> tags = new java.util.LinkedHashSet<>();
        if (ids != null) {
            for (String id : ids) {
                landlordsector.data.Upgrades.Def u = landlordsector.data.Upgrades.get(id);
                if (u == null) continue;
                HouseTraits.Def d = u.effects;
                sum.comfort += d.comfort;
                sum.decor += d.decor;
                sum.happiness += d.happiness;
                sum.health += d.health;
                sum.security += d.security;
                sum.price *= d.price;
                sum.wear *= d.wear;
                for (java.util.Map.Entry<String, Float> e : d.levels.entrySet()) levels.merge(e.getKey(), e.getValue(), Float::sum);
                for (java.util.Map.Entry<String, Float> e : d.env.entrySet()) env.merge(e.getKey(), e.getValue(), Float::sum);
                for (java.util.Map.Entry<String, Float> e : d.kids.entrySet()) kids.merge(e.getKey(), e.getValue(), Float::sum);
                for (java.util.Map.Entry<String, Float> e : d.cancels.entrySet()) cancels.merge(e.getKey(), e.getValue(), Float::sum);
                for (java.util.Map.Entry<String, Float> e : d.events.entrySet()) {
                    events.merge(e.getKey(), e.getValue(), (a, b) -> a * b);
                }
                tags.addAll(d.tags);
            }
        }
        sum.levels = levels;
        sum.env = env;
        sum.kids = kids;
        sum.events = events;
        sum.cancels = cancels;
        sum.tags = tags;
        return houseTrait(sum);
    }

    /** What an upgrade does (0.4.0): its effects, then where it goes; the value line last (0.6.0). */
    public static List<String[]> upgrade(landlordsector.data.Upgrades.Def d) {
        List<String[]> out = houseTraitEffects(d.effects);
        if (out.size() == 1 && "No effect on its own.".equals(out.get(0)[0]) && !d.fixes.isEmpty()) out.clear();
        for (String f : d.fixes) {
            HouseTraits.Def t = HouseTraits.get(f);
            if (t != null) out.add(new String[] {"Removes " + t.name + " for good", null, t.name, t.good ? "+" : "-"});
        }
        // Andrzej, 0.5.0: no slot text (it is obvious), and the cost moved to the Build button's tooltip.
        // 0.6.0: no line for the flat value an upgrade adds.
        if (!d.furniture() && d.oneTime) add(out, "A one-time job.", null);
        if (d.childChance > 0f) {
            add(out, "+" + Math.round(d.childChance * 100f) + "% chance of a child each time you try", "+");
        }
        if (d.homeOnly) add(out, "Only for the home you live in", null);
        if (d.minTier > 0 || d.station != null || !d.needs.isEmpty()) {
            StringBuilder b = new StringBuilder("Only for ");
            List<String> parts = new ArrayList<>();
            if (d.minTier > 0) {
                parts.add(landlordsector.TierTable.all().get(Math.min(d.minTier,
                        landlordsector.TierTable.all().size() - 1)).name.toLowerCase() + "s and bigger");
            }
            if (Boolean.FALSE.equals(d.station)) parts.add("planets");
            if (Boolean.TRUE.equals(d.station)) parts.add("stations");
            for (String n : d.needs) {
                HouseTraits.Def t = HouseTraits.get(n);
                if (t != null) parts.add(t.name + " homes");
            }
            b.append(String.join(", ", parts)).append(".");
            add(out, b.toString(), null);
        }
        String[] v = valueLine(d.effects);
        if (v != null) {
            if (out.size() == 1 && "No effect on its own.".equals(out.get(0)[0])) out.clear();
            out.add(v);
        }
        return out;
    }

    /** What a service does while hired (0.6.0). */
    public static List<String[]> service(landlordsector.data.Services.Def d) {
        List<String[]> out = houseTraitEffects(d.effects);
        if (out.size() == 1 && "No effect on its own.".equals(out.get(0)[0])) out.clear();
        if (d.screening) {
            add(out, "Applicants are half as likely to have bad traits", "+");
            // 2.6.0 (the author: the screening service "need[s] to screen people by revealing their traits as well").
            add(out, "You see every trait of every applicant", "+");
        }
        if (d.cleans) add(out, "Cleans off graffiti and dirt every month", "+");
        if (d.repairs > 0f) add(out, "Repairs " + Math.round(d.repairs * 100f) + "% condition every month", "+");
        if (landlordsector.Manager.ID.equals(d.id)) {
            // 2.6.0: every empty home advertises on its own now.
            add(out, "Moves in the best applicant when the home is empty", "+");
            add(out, "Lowers the rent when the tenant is unhappy and raises it when they are happy, from Low to High",
                    "+");
        }
        if (d.share <= 0f) {
            add(out, "Costs " + com.fs.starfarer.api.util.Misc.getDGSCredits(d.min) + " a month.", null);
        } else {
            add(out, "Costs " + Math.round(d.share * 100f) + "% of the Normal rent a month, at least "
                    + com.fs.starfarer.api.util.Misc.getDGSCredits(d.min) + ".", null);
        }
        return out;
    }

    /** "Likes homes with Aquarium, Pool (+8)": the verb in its color, every upgrade name green (0.4.0). */
    static String[] withUpgrades(String verb, String verbColor, List<String> names, String tail) {
        String[] line = new String[4 + names.size() * 2];
        line[0] = verb + " homes with " + String.join(", ", names) + tail;
        line[1] = null;
        line[2] = verb;
        line[3] = verbColor;
        for (int i = 0; i < names.size(); i++) {
            line[4 + i * 2] = names.get(i);
            line[5 + i * 2] = "+";
        }
        return line;
    }

    /** What a tenant trait does. */
    public static List<String[]> tenantTrait(TenantTraits.Def d) {
        List<String[]> out = new ArrayList<>();
        if (d.happiness != 0f) add(out, signed(d.happiness) + " happiness", d.happiness > 0 ? "+" : "-");
        if (d.wealth != 0) add(out, "Wealth " + signed(d.wealth), d.wealth > 0 ? "+" : "-");
        if (d.wear != 1f) {
            int pct = Math.round(Math.abs(d.wear - 1f) * 100f);
            add(out, "Wears a home " + pct + "% " + (d.wear < 1f ? "slower" : "faster"), d.wear < 1f ? "+" : "-");
        }
        if (d.loyal) add(out, "Never moves out on their own", "+");
        if (d.homeShift > 0) add(out, "Wants a home " + d.homeShift + " size bigger than they can comfortably pay for", null);
        if (d.homeShift < 0) add(out, "Happy with a home " + (-d.homeShift) + " size smaller than they can pay for", null);
        if (d.criminal) add(out, "A criminal: hates the police and anything that spies on them", "-");
        if (d.costly) add(out, "Costs more to keep happy and healthy", null);
        if (d.health != 0f) add(out, signed(d.health) + " health", d.health > 0 ? "+" : "-");
        for (java.util.Map.Entry<String, Float> e : d.levels.entrySet()) {
            landlordsector.data.Environment.Score sc = landlordsector.data.Environment.score(e.getKey());
            if (sc != null) {
                float f = e.getValue();
                String text = f <= 0.001f ? sc.name + " does not matter to them"
                        : (f > 1f ? sc.name + " matters " + round2(f) + " times as much to them"
                                : sc.name + " matters less to them (x" + round2(f) + ")");
                add(out, text, null);
                continue;
            }
            landlordsector.data.Levels.Def ld = landlordsector.data.Levels.get(e.getKey());
            if (ld == null) continue;
            float f = e.getValue();
            String text = f <= 0.001f ? "Not bothered by " + ld.name.toLowerCase()
                    : (f > 1f ? ld.name + " bothers them " + round2(f) + " times as much"
                            : ld.name + " bothers them less (x" + round2(f) + ")");
            add(out, text, f > 1f ? "-" : "+");
        }
        if (d.healthCost != 1f) {
            add(out, d.healthCost < 1f ? "Loses health slower (x" + round2(d.healthCost) + ")"
                    : "Loses health faster (x" + round2(d.healthCost) + ")", d.healthCost < 1f ? "+" : "-");
        }
        if (d.kids) add(out, "Has kids: upgrades for kids count for them", null);
        for (String[] line : eventKinds(d.events)) out.add(line);
        List<String> likes = new ArrayList<>();
        List<String> hates = new ArrayList<>();
        for (HouseTraits.Def h : HouseTraits.all()) {
            for (String tag : h.tags) {
                if (d.likes.contains(tag) && !likes.contains(h.name)) likes.add(h.name);
                if (d.dislikes.contains(tag) && !hates.contains(h.name)) hates.add(h.name);
            }
        }
        // Upgrades they like or hate (0.4.0): "Likes homes with: Aquarium, Pool".
        List<String> likesUp = new ArrayList<>(), hatesUp = new ArrayList<>();
        for (landlordsector.data.Upgrades.Def u : landlordsector.data.Upgrades.all()) {
            for (String tag : u.effects.tags) {
                if (d.likes.contains(tag) && !likesUp.contains(u.name)) likesUp.add(u.name);
                if (d.dislikes.contains(tag) && !hatesUp.contains(u.name)) hatesUp.add(u.name);
            }
        }
        if (!likesUp.isEmpty()) out.add(withUpgrades("Likes", "+", likesUp, " (+" + Math.round(TenantRules.LIKE) + ")"));
        if (!hatesUp.isEmpty()) out.add(withUpgrades("Hates", "-", hatesUp, " (-" + Math.round(TenantRules.DISLIKE) + ")"));
        List<Boolean> likeGood = new ArrayList<>(), hateGood = new ArrayList<>();
        for (String n : likes) likeGood.add(HouseTraits.byName(n));
        for (String n : hates) hateGood.add(HouseTraits.byName(n));
        if (!likes.isEmpty()) out.add(named("Likes", "+", likes, likeGood, " (+" + Math.round(TenantRules.LIKE) + ")"));
        if (!hates.isEmpty()) out.add(named("Hates", "-", hates, hateGood, " (-" + Math.round(TenantRules.DISLIKE) + ")"));
        if (out.isEmpty()) add(out, "No effect on its own.", null);
        return out;
    }

    /**
     * Event multipliers told by kind, never by event (Andrzej, 2026-11-12: no spoilers): "More likely to have
     * good house events about money". Events of one kind and side are averaged.
     */
    static List<String[]> eventKinds(java.util.Map<String, Float> events) {
        java.util.Map<String, float[]> sums = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<String, Float> e : events.entrySet()) {
            landlordsector.data.TenantEvents.Def ev = landlordsector.data.TenantEvents.get(e.getKey());
            if (ev == null) continue;
            String key = (ev.good ? "good|" : "bad|") + ev.kind + (ev.tenant ? "|t" : "|h");
            float[] s = sums.computeIfAbsent(key, k -> new float[2]);
            s[0] += (float) Math.log(Math.max(0.01f, e.getValue()));
            s[1]++;
        }
        List<String[]> out = new ArrayList<>();
        for (java.util.Map.Entry<String, float[]> e : sums.entrySet()) {
            float mult = (float) Math.exp(e.getValue()[0] / e.getValue()[1]);
            if (Math.abs(mult - 1f) < 0.05f) continue;
            boolean good = e.getKey().startsWith("good|");
            String[] k = e.getKey().split("\\|");
            String kind = landlordsector.data.TenantEvents.kindName(k[1]);
            boolean more = mult > 1f;
            String text = (more ? "More" : "Less") + " likely to have " + (good ? "good" : "bad")
                    + (e.getKey().endsWith("|t") ? " tenant" : " house") + " events about " + kind;
            add(out, text, more == good ? "+" : "-");
        }
        return out;
    }

    public static List<String[]> hidden() {
        List<String[]> out = new ArrayList<>();
        add(out, "Hidden. Screen the tenant to see it.", null);
        return out;
    }

    /** The tier name a tenant of this wealth fits, lower case ("small house"). */
    public static String fitTierName(int wealth) {
        java.util.List<landlordsector.Tier> tiers = landlordsector.TierTable.all();
        int i = Math.min(tiers.size() - 1, TenantRules.fitTier(wealth));
        return tiers.get(i).name.toLowerCase();
    }

    /** "a shack", "an estate". */
    public static String aTier(int wealth) {
        String name = fitTierName(wealth);
        return ("aeiou".indexOf(name.charAt(0)) >= 0 ? "an " : "a ") + name;
    }

    public static String[] wealth(int wealth) {
        return wealth(wealth, 0);
    }

    public static String[] wealth(int wealth, int shift) {
        String taste = shift > 0 ? " They want a bigger home than that." : (shift < 0
                ? " They are happy with a smaller home than that." : "");
        return new String[] {
            "This tenant can afford " + aTier(wealth) + "." + taste,
            "A home one tier above that is hard for them to pay for: -" + Math.round(TenantRules.STRETCH)
                    + " happiness. Two or more tiers above, they can't afford it at all.",
            "A home two tiers below that is not good enough for them: -" + Math.round(TenantRules.BENEATH)
                    + " happiness. Three or more tiers below, they refuse to live there.",
            "Low rent makes a home easier to afford, high rent harder. Charity makes it cost like a home one"
                    + " tier cheaper, Greedy like one tier more expensive. Low and High count half as much. On"
                    + " Free rent anyone can afford any home, and a rich tenant will take a home one tier further down"
                    + " than usual, but never a shack."};
    }

    public static List<String[]> headhunter(FinderDefs.Def d) {
        List<String[]> out = new ArrayList<>();
        add(out, d.perk, null);
        add(out, "Each search: " + d.tenants + (d.tenants == 1 ? " screened tenant in " : " screened tenants in ")
                + Math.round(d.days) + " days.", null);
        if (d.best) {
            // 2.7.0: Sephira and Byzantium find only the best.
            add(out, "Always the richest tenants, with no bad traits", "+");
        } else {
            if (d.wealthShift != 0) add(out, "Tenant wealth " + signed(d.wealthShift), d.wealthShift > 0 ? "+" : "-");
            if (d.badTraits < 1f) add(out, "Fewer bad traits (x" + round2(d.badTraits) + ")", "+");
            if (d.badTraits > 1f) add(out, "More bad traits (x" + round2(d.badTraits) + ")", "-");
        }
        // 2.6.0 (the author: "loyal 2 times as likely ... is not highlighted in green"): the trait's name in green when
        // it is good, red when bad.
        for (java.util.Map.Entry<String, Float> e : d.traitBoost.entrySet()) {
            TenantTraits.Def t = TenantTraits.get(e.getKey());
            if (t == null) continue;
            String times = round2(e.getValue()).replaceAll("\\.0$", "");
            String color = Boolean.TRUE.equals(t.good) ? "+" : (Boolean.FALSE.equals(t.good) ? "-" : null);
            String line = t.name + " " + times + " times as likely";
            out.add(color == null ? new String[] {line, null} : new String[] {line, null, t.name, color});
        }
        return out;
    }

    private static String round2(float v) {
        return String.valueOf(Math.round(v * 100f) / 100f);
    }

    /**
     * 1.8.0 / 1.9.0 (LLS-28): a kid's trait tooltip, with what it means once they grow up: lessons it is worth, and the
     * skill it gives a grown officer or administrator (good traits a good one, bad traits a bad one).
     */
    public static List<String[]> kidTrait(TenantTraits.Def d) {
        List<String[]> out = tenantTrait(d);
        String sign = Boolean.TRUE.equals(d.good) ? "+" : (Boolean.FALSE.equals(d.good) ? "-" : null);
        if (d.training > 0) add(out, "Makes them better at what they want to become", "+");
        if (d.training < 0) add(out, "Makes them worse at what they want to become", "-");
        if (d.officerSkill != null) add(out, "As an officer, starts with " + skillName(d.officerSkill), sign);
        if (d.adminSkill != null) add(out, "As an administrator, starts with " + skillName(d.adminSkill), sign);
        if (Boolean.TRUE.equals(d.good)) add(out, "As a miner or celebrity, 10% better", "+");
        if (Boolean.FALSE.equals(d.good)) add(out, "As a miner, agent or celebrity, 20% worse", "-");
        return out;
    }

    /** A skill's name from skill_data.csv, the id when the game can't say (a headless check). */
    public static String skillName(String id) {
        try {
            return com.fs.starfarer.api.Global.getSettings().getSkillSpec(id).getName();
        } catch (Throwable t) {
            return id;
        }
    }
}
