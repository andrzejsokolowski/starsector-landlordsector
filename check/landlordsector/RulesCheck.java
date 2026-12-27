package landlordsector;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.json.JSONObject;

import landlordsector.data.BuildTable;

/** Checks the shipped tier table and the price and rent rules without the game. Run by Gradle check. */
public final class RulesCheck {

    private static final List<String> problems = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        loadAll(args[0]);
        checkKidSkills180(args[0]);
        checkConstruction200();

        List<Tier> tiers = TierTable.all();
        expect(tiers.size() == 6, "six tiers, found " + tiers.size());
        expect(tiers.get(0).minSize <= MarketRules.MIN_SIZE, "the cheapest tier must be listed on size 3 markets");
        for (int i = 0; i < tiers.size(); i++) {
            Tier t = tiers.get(i);
            expect(t.min > 0 && t.min < t.max, t.id + ": min must be above 0 and below max");
            expect(t.rentShare > 0 && t.rentShare < 0.2f, t.id + ": rentShare out of range");
            expect(t.slots > 0 && t.weight > 0, t.id + ": slots and weight must be positive");
            if (i > 0) {
                Tier prev = tiers.get(i - 1);
                expect(t.min > prev.max * 0.99f || t.min >= prev.min, t.id + ": tiers must get dearer");
                expect(t.rentShare < prev.rentShare, t.id + ": cheaper tiers must yield more (Andrzej, LLS-1)");
                expect(t.minSize >= prev.minSize, t.id + ": minSize must not fall");
            }
        }
        Tier estate = TierTable.get("estate");
        expect(estate != null, "an estate tier");

        // Andrzej's scale (LLS-2, 2026-11-12).
        float prime = Pricing.marketMult(9, 10f, 0.25f, true, true, false, false, false);
        float worst = Pricing.marketMult(3, 0f, 3f, false, false, true, true, true);
        float typical = Pricing.marketMult(5, 5f, 1f, false, false, false, false, false);
        float earth = Pricing.marketMult(6, 7f, 0.5f, true, true, false, false, false);
        float lunamun = Pricing.marketMult(5, 10f, 1.65f, false, false, false, false, false);
        float magma = Pricing.marketMult(5, 4f, 2.75f, false, false, false, true, false);
        // 1.15.1: Luddic Path cells count fully when active, half when disrupted, not at all as sleepers.
        expect(Pricing.patherThreat(false, 0f) == 1f && Pricing.patherThreat(true, 30f) == 0.5f
                && Pricing.patherThreat(true, 0f) == 0f, "active, disrupted and sleeper cells count 1, 0.5 and 0");
        expect(Pricing.security(5f, 0f, 0f, false, 1f) == 20f && Pricing.security(5f, 0f, 0f, false, 0.5f) == 25f
                && Pricing.security(5f, 0f, 0f, false, 0f) == 30f, "cells take 10, 5 or 0 security");
        expect(Math.abs(Pricing.dangerMult(false, 1f) - 0.85f) < 1e-6f && Math.abs(Pricing.dangerMult(false, 0.5f) - 0.925f) < 1e-6f
                && Pricing.dangerMult(false, 0f) == 1f, "cells take 15%, 7.5% or nothing off the price");
        expect(Math.abs(prime - 4f) < 1e-4, "the best possible world reaches 4x, got " + prime);
        expect(Math.abs(worst - 0.25f) < 1e-4, "the worst world drops to 0.25x, got " + worst);
        expect(Math.abs(typical - 0.95f) < 0.06f, "a standard world sits near 1x, got " + typical);
        expect("S".equals(Pricing.grade(earth)), "an Earth-like world is grade S (Andrzej), got " + Pricing.grade(earth));
        String lg = Pricing.grade(lunamun);
        expect("B".equals(lg) || "C".equals(lg), "Lunamun is grade B or C (Andrzej), got " + lg);
        expect("F".equals(Pricing.grade(magma)), "a 275 percent magma world with pirates is F, got "
                + Pricing.grade(magma));
        String tg = Pricing.grade(typical);
        expect("C".equals(tg), "a standard world is grade C, got " + tg);
        expect("S+".equals(Pricing.grade(prime)), "the best possible world is S+, got " + Pricing.grade(prime));
        expect(Math.abs(Pricing.planetMult(1f, false, false, false) - 1f) < 1e-6, "hazard 100 percent is standard");
        expect(Math.abs(Pricing.planetMult(0.5f, false, false, false) - 1.5f) < 1e-6, "hazard 50 percent is 1.5");
        expect(Pricing.planetMult(1.65f, false, false, false) > 0.8f, "hazard 165 percent is still fine");
        expect(Math.abs(Pricing.sizeMult(5) - 1f) < 0.06f && Math.abs(Pricing.sizeMult(6) - 1f) < 0.06f,
                "size 5 and 6 are standard");
        expect(Pricing.sizeMult(8) > Pricing.sizeMult(7) && Pricing.sizeMult(7) > Pricing.sizeMult(6) + 0.2f,
                "size 7 is big, 8 bigger");
        expect(Pricing.marketMult(6, 6f, 1f, true, true, false, false, false)
                > Pricing.marketMult(6, 6f, 1f, false, false, true, false, false),
                "mild, habitable, clean worlds cost more than polluted ones");
        expect(Pricing.dangerMult(true, false) < 1f && Pricing.dangerMult(false, true) < 1f, "pirates and Pathers cost");
        expect(Pricing.stabilityMult(9) > Pricing.stabilityMult(2), "stable markets cost more");

        // Rent: a 4 million estate at Normal and full condition pays 1 percent a month.
        float estateRent = Pricing.rent(4_000_000f, estate.rentShare, 1f, 1f, 1f);
        expect(Math.abs(estateRent - 60_000f) < 1f, "a 4 million estate rents for 60k (1.12.3: x1.5), got " + estateRent);
        expect(Pricing.rent(100f, 0.03f, 1f, 0f, 1f) == 1.5f, "a worn-out home pays half rent");
        expect(Pricing.rent(100f, 0.03f, 1f, 1f, 2f) == 6f, "the LunaLib multiplier scales rent");

        // Value and repairs.
        Economy eco = TierTable.economy();
        expect(Pricing.value(1000f, 0f, true, eco.landValue) == 200f, "a condemned home keeps its land value");
        expect(Pricing.value(1000f, 1f, false, eco.landValue) == 1000f, "a new home is worth its full value");
        expect(Math.abs(Pricing.repairCost(1000f, 0f, eco.repairFullCost) - 1000f * eco.repairFullCost) < 1e-3,
                "a full rebuild costs repairFullCost of the value (1.12.3: 10%)");
        expect(Pricing.repairCost(1000f, 1f, eco.repairFullCost) == 0f, "a new home needs no repairs");
        // 1.12.3 (Andrzej, LLS-37): "Maybe 10% a cycle at most" replaces LLS-1's 2 cycles: even an unhappy tenant (wear
        // 1.5 times as fast) wears a home at most 10% of its condition in 12 months.
        expect(Math.abs(12f * Pricing.wearMult(0f) / eco.wearMonths - 0.10f) < 1e-3, "plain wear is 10% a cycle at most");

        // Rent settings run from cheap and kind to greedy and hard on the home.
        RentSetting[] s = RentSetting.values();
        for (int i = 1; i < s.length; i++) {
            expect(s[i].rentMult > s[i - 1].rentMult, s[i] + ": rent must rise");
            expect(s[i].wearMult >= s[i - 1].wearMult, s[i] + ": wear must not fall");
            expect(s[i].repPerMonth < s[i - 1].repPerMonth, s[i] + ": reputation must fall");
        }
        expect(RentSetting.FREE.lower() == RentSetting.FREE && RentSetting.GREEDY.higher() == RentSetting.GREEDY,
                "rent settings stop at both ends");
        expect(RentSetting.FREE.rentMult == 0f && RentSetting.CHARITY.lower() == RentSetting.FREE, "rent can be free");
        // 0.3.9 (Andrzej): "Free should be free" - anyone affords it, the rich go one size further down, never a shack.
        expect(TenantRules.fits(5, RentSetting.FREE, 1, 0) && TenantRules.pricePenalty(5, RentSetting.FREE, 1, 0) == 0f,
                "a poor tenant takes a free estate");
        expect(TenantRules.beneathPenalty(3, 6, 0, RentSetting.FREE) == 0f
                && TenantRules.beneathPenalty(3, 6, 0, RentSetting.NORMAL) == TenantRules.BENEATH,
                "an S tenant takes a free house without complaint");
        expect(!TenantRules.fits(0, RentSetting.FREE, 6, 0) && !TenantRules.fits(0, RentSetting.FREE, 5, 0),
                "rich tenants never live in a shack, even for free");
        // 0.3.8: taste traits, decor, security.
        expect(TenantRules.pricePenalty(4, RentSetting.NORMAL, 4, 1) == 0f
                && TenantRules.pricePenalty(4, RentSetting.NORMAL, 4, 0) == TenantRules.STRETCH,
                "a Social climber of wealth B is happy in a villa that others find too big");
        expect(TenantRules.beneathPenalty(2, 4, 1) == TenantRules.BENEATH && TenantRules.beneathPenalty(2, 4, 0) == 0f,
                "a Social climber finds a small house too small a tier sooner");
        expect(TenantRules.wouldLiveIn(2, 6, -1) && !TenantRules.wouldLiveIn(2, 6, 0),
                "a Frugal S tenant lives in a small house that other S tenants refuse");
        expect(!TenantRules.canAfford(5, RentSetting.NORMAL, 3) && !TenantRules.fits(5, RentSetting.NORMAL, 3, 1),
                "taste never changes what a tenant can pay");
        expect(Pricing.decorHappiness(0f) < -5f && Pricing.decorHappiness(Pricing.DECOR_PLAIN) == 0f
                && Pricing.decorHappiness(100f) > 20f, "bare walls cost happiness, plain is neutral, furnished adds");
        expect(Pricing.securityHappiness(90f, false) > 0f && Pricing.securityHappiness(90f, true) > 0f
                && Pricing.securityHappiness(10f, false) < 0f, "everyone likes security, criminals too (0.5.0)");
        expect(landlordsector.data.TenantTraits.get("shady").dislikes.contains("police")
                && landlordsector.data.TenantTraits.get("vandal").dislikes.contains("spying"),
                "criminals hate the police and spying");
        landlordsector.data.TenantEvents.Def tipEv = landlordsector.data.TenantEvents.get("tip");
        expect(tipEv != null && tipEv.requires.contains("generous"), "only Generous tenants tip");
        // 0.3.9: big events carry a line in the tenant's own voice; trait lines win over faction and plain ones.
        for (landlordsector.data.TenantEvents.Def ev : landlordsector.data.TenantEvents.all()) {
            // A tenant who died sends no message.
            if (ev.big && !ev.dies) {
                expect(landlordsector.data.TenantEvents.hasMessages(ev.id), ev.id + " is big but has no tenant message");
            }
        }
        java.util.Random sayRnd = new java.util.Random(3);
        for (int i = 0; i < 20; i++) {
            String v = landlordsector.data.TenantEvents.say("trashed", java.util.Arrays.asList("vandal"), "hegemony", sayRnd);
            String plain = landlordsector.data.TenantEvents.say("trashed", java.util.Arrays.asList("tidy"), "hegemony", sayRnd);
            expect(v != null && (v.startsWith("Try kicking") || v.startsWith("Place looked") || v.startsWith("Walls were")),
                    "a Vandal speaks as a vandal: " + v);
            expect(plain != null && (plain.startsWith("Sorry about") || plain.startsWith("It was a bad")),
                    "an ordinary tenant gets the plain lines: " + plain);
        }
        expect(landlordsector.data.TenantEvents.say("smashed_window", java.util.Arrays.asList("vandal"), "pirates", sayRnd) == null,
                "small events stay quiet");
        expect(landlordsector.data.TenantTraits.get("generous") != null
                && landlordsector.data.TenantTraits.get("social_climber").homeShift == 1
                && landlordsector.data.TenantTraits.get("frugal").homeShift == -1
                && landlordsector.data.TenantTraits.get("shady").criminal, "new traits load");

        // Property stats.
        for (int i = 1; i < tiers.size(); i++) {
            expect(tiers.get(i).comfort > tiers.get(i - 1).comfort, tiers.get(i).id + ": comfort must rise with the tier");
            expect(tiers.get(i).decor >= tiers.get(i - 1).decor, tiers.get(i).id + ": decor must not fall");
        }
        float mildHome = Pricing.comfort(60f, Climate.TEMPERATE, true, true, false, 0.5f, 1f);
        float toxicHome = Pricing.comfort(60f, Climate.HOSTILE, false, false, true, 2f, 1f);
        expect(mildHome > toxicHome + 30f, "a mild habitable world is far more comfortable than a toxic rock");
        expect(Pricing.comfort(60f, Climate.TEMPERATE, false, false, false, 1f, 0f) < 60f, "a ruin is less comfortable");
        float happyKind = Pricing.happiness(50f, 10f, RentSetting.CHARITY.happiness, 0.5f);
        float happyGreedy = Pricing.happiness(50f, 10f, RentSetting.GREEDY.happiness, 0.5f);
        expect(Math.abs(happyKind - happyGreedy - 60f) < 1e-3, "Charity to Greedy moves happiness by 60");
        expect(Pricing.wearMult(100f) == 0.5f && Pricing.wearMult(0f) == 1.5f, "wear runs from half to 1.5 times");
        expect(Pricing.security(10f, 30f, 15f, false, false) == 100f && Pricing.security(0f, 0f, 0f, false, false) == 0f,
                "security range");
        expect(Pricing.security(5f, 0f, 0f, true, true) == 5f, "pirates and Pathers cut security");
        expect(Pricing.damageMult(100f) > 0.3f && Pricing.damageMult(0f) == 1f, "security cuts damage, never to zero");
        expect("S+".equals(Pricing.grade(4f)) && "S".equals(Pricing.grade(2f)) && "A".equals(Pricing.grade(1.6f))
                && "B".equals(Pricing.grade(1.1f)) && "C".equals(Pricing.grade(1f)) && "D".equals(Pricing.grade(0.6f))
                && "F".equals(Pricing.grade(0.45f)) && "F".equals(Pricing.grade(0.25f)), "location grades S+ to F, no E");
        expect(Math.abs(Pricing.decorValueMult(100f) - 1.25f) < 1e-6, "decor adds up to a quarter to the value");
        for (int i = 1; i < s.length; i++) {
            expect(s[i].happiness < s[i - 1].happiness, s[i] + ": happiness must fall as rent rises");
        }

        // 0.3.2: names, 0 to 3 house traits, wealth letters, headhunters.
        for (Tier t : tiers) expect(landlordsector.data.Names.nounCount(t.id) >= 3, t.id + " has name nouns");
        for (landlordsector.data.HouseTraits.Def d : landlordsector.data.HouseTraits.all()) {
            expect(landlordsector.data.Names.hasWordsFor(d.id), "house trait " + d.id + " has name words");
            expect(d.name.indexOf(' ') < 0 || d.name.contains("-"), "house trait " + d.id + " has a one-word name: " + d.name);
        }
        String named = landlordsector.data.Names.make("small_house", java.util.Arrays.asList("garden"), new java.util.Random(3));
        expect(named.split(" ").length == 2, "a name is an adjective and a noun: " + named);
        java.util.Random tr = new java.util.Random(5);
        int[] counts = new int[4];
        java.util.Set<String> hab = new java.util.HashSet<>(java.util.Arrays.asList("habitable", "mild_climate"));
        for (int i = 0; i < 2000; i++) {
            int n = landlordsector.data.HouseTraits.roll(hab, "temperate", false, 3, tr).size();
            expect(n >= 0 && n <= 3, "0 to 3 house traits, got " + n);
            if (n >= 0 && n <= 3) counts[n]++;
        }
        expect(counts[0] > 200 && counts[3] > 100, "homes with no traits and with three both happen: " + java.util.Arrays.toString(counts));
        expect("F".equals(TenantRules.wealthLetter(1)) && "D".equals(TenantRules.wealthLetter(2))
                && "C".equals(TenantRules.wealthLetter(3)) && "S".equals(TenantRules.wealthLetter(6)),
                "wealth letters F, D, C, B, A, S (no E)");
        // 2.5.0: New Aurora (was misspelled "uaf_new_auroria"), and six from other mods' worlds. 2.5.1: New Aurora's
        // market is uaf_eva_station_market ("uaf_new_aurora" is no market, so she sat on Favonius Station).
        String[] hhMarkets = {"chicomoztoc", "volturn", "sindria", "kantas_den", "uaf_eva_station_market", "eochu_bres", "mairaath",
            "port_tse", "kazeron", "gilead", "jangala", "dpl_research_site_v", "conclave_starkeep", "ii_byzantium",
            "tahlan_lethia_p05_market", "eclipse_market"};
        expect(landlordsector.data.FinderDefs.all().size() == hhMarkets.length, "one headhunter per market named");
        // 2.5.0 (the author: "Higher intiial cost, but better in general"): Phase Lab and Sephira cost the most and bring
        // the best tenants.
        for (String id : new String[] {"hh_phase_lab", "hh_sephira"}) {
            landlordsector.data.FinderDefs.Def d = landlordsector.data.FinderDefs.get(id);
            expect(d != null && d.hire >= 900000f && d.badTraits <= 0.3f && d.wealthShift >= 2, id + ": costly and better");
        }
        // 2.7.0 (the author: "cut each headhunter's tenant searches by half, rounding up"; Sephira "2 people ... always
        // going to be the best guys", hidden; Byzantium "always find 1 guy ... the best", 500,000 to hire, 200,000 a search).
        expect(landlordsector.data.FinderDefs.get("hh_mairaath").tenants == 4
                && landlordsector.data.FinderDefs.get("hh_kantas_den").tenants == 3
                && landlordsector.data.FinderDefs.get("hh_sindria").tenants == 2
                && landlordsector.data.FinderDefs.get("hh_chicomoztoc").tenants == 3, "headhunters bring half, rounded up");
        landlordsector.data.FinderDefs.Def sephHh = landlordsector.data.FinderDefs.get("hh_sephira");
        landlordsector.data.FinderDefs.Def impHh = landlordsector.data.FinderDefs.get("hh_imperium");
        expect(sephHh.tenants == 2 && sephHh.best && sephHh.hidden, "Sephira: 2 of the best, hidden until hired");
        expect(impHh.tenants == 1 && impHh.best && !impHh.hidden && impHh.hire == 500000f && impHh.search == 200000f,
                "Byzantium: 1 of the best, 500,000 to hire, 200,000 a search");
        for (String m : hhMarkets) {
            boolean found = false;
            for (landlordsector.data.FinderDefs.Def d : landlordsector.data.FinderDefs.all()) found |= d.markets.contains(m);
            expect(found, "a headhunter lives on " + m);
        }
        landlordsector.data.FinderDefs.Def kanta = landlordsector.data.FinderDefs.get("hh_kantas_den");
        landlordsector.data.FinderDefs.Def eochu = landlordsector.data.FinderDefs.get("hh_eochu_bres");
        expect(kanta != null && kanta.wealthShift < 0 && kanta.traitBoost.containsKey("hardy"),
                "Kanta's Den brings cheap tenants used to rough living (Andrzej)");
        expect(eochu != null && eochu.wealthShift > 0 && eochu.traitBoost.containsKey("prosperous"),
                "Eochu Bres brings rich tenants through connections (Andrzej)");
        for (landlordsector.data.FinderDefs.Def d : landlordsector.data.FinderDefs.all()) {
            for (String t : d.traitBoost.keySet()) expect(landlordsector.data.TenantTraits.get(t) != null, d.id + " boosts a real trait: " + t);
            expect(!d.perk.isEmpty() && d.perk.indexOf('%') < 0, d.id + " has a perk line");
        }

        // ---- 0.3.0 data files ----
        expect(landlordsector.data.ConditionTable.size() > 100, "the condition table covers the installed mods");
        expect(landlordsector.data.ConditionTable.get("US_shrooms").happiness > 0f, "psychoactive fungus cheers tenants");
        expect(landlordsector.data.ConditionTable.get("rogue_ai_core").price < 1f, "a rogue AI core lowers prices");
        for (String id : new String[] {"US_shrooms", "rat_rampant_military_core", "aar_crowned_world", "ix_killsats"}) {
            expect(landlordsector.data.ConditionTable.get(id) != null, "condition table has " + id);
        }
        // From the real effects (2026-11-12): conditions that only move stability or do nothing are left out.
        for (String id : new String[] {"trade_center", "organized_crime", "urbanized_polity", "DE_Titanlober", "yunru_gaia"}) {
            expect(landlordsector.data.ConditionTable.get(id) == null, id + " has no lived effect of its own");
        }
        // Owner-only effects.
        landlordsector.data.ConditionTable.Effect doctrine = landlordsector.data.ConditionTable.get("ii_imperialdoctrine");
        expect(doctrine != null && doctrine.forOwner("interstellarimperium") != null && doctrine.forOwner("hegemony") == null,
                "the Imperial doctrine only works for the Imperium");
        landlordsector.data.ConditionTable.Effect tdf = landlordsector.data.ConditionTable.get("istl_peremohy_condition");
        expect(tdf != null && tdf.forOwner("dassault_mikoyan").security > 0 && tdf.forOwner("hegemony").security < 0,
                "the Territorial Defense Force helps free factions and hurts anyone else");
        landlordsector.data.ConditionTable.Effect legio = landlordsector.data.ConditionTable.get("tahlan_legiotyranny");
        expect(legio != null && legio.forOwner("tahlan_legioinfernalis") != null && legio.forOwner("pirates") == null,
                "Legio Entrenchment matches any Legio faction id");
        expect(landlordsector.data.ConditionTable.matching(new java.util.HashSet<>(java.util.Arrays.asList("ii_imperialdoctrine",
                "US_shrooms")), "hegemony").size() == 1, "matching skips owner-only effects of other owners");
        java.util.Set<String> houseTags = new java.util.HashSet<>();
        for (landlordsector.data.Upgrades.Def u : landlordsector.data.Upgrades.all()) houseTags.addAll(u.effects.tags);
        // 0.5.0: neighbours and colony buildings carry tags too (police, spying).
        houseTags.addAll(landlordsector.data.Environment.allTags());
        for (landlordsector.data.HouseTraits.Def d : landlordsector.data.HouseTraits.all()) {
            houseTags.addAll(d.tags);
            // 2.5.0: a building company's own mark (Sephiran) is never rolled, so its weight is 0.
            boolean signature = false;
            for (landlordsector.data.BuilderDefs.Def b : landlordsector.data.BuilderDefs.all()) {
                signature |= d.id.equals(b.signature);
            }
            expect((d.weight > 0f || d.mark || signature) && d.price > 0.5f && d.price < 1.5f && d.wear > 0.5f
                    && d.wear < 1.5f, "house trait " + d.id + " has sane numbers");
            for (String c : d.conflicts) expect(landlordsector.data.HouseTraits.get(c) != null, d.id + " conflicts with a real trait");
        }
        expect(landlordsector.data.HouseTraits.get("flowers") != null && landlordsector.data.HouseTraits.get("lava_lake") != null,
                "Andrzej's examples: field of flowers and lava lake");
        expect(landlordsector.data.HouseTraits.get("flowers").good && !landlordsector.data.HouseTraits.get("lava_lake").good,
                "flowers are good, lava is bad");
        java.util.Set<String> eventIds = new java.util.HashSet<>();
        for (landlordsector.data.TenantEvents.Def e : landlordsector.data.TenantEvents.all()) {
            eventIds.add(e.id);
            expect(!e.text.isEmpty() && e.text.indexOf('%') < 0, "event " + e.id + " has plain text");
            expect(landlordsector.data.TenantEvents.hasKind(e.kind),
                    "event " + e.id + " has a kind with words in \"kinds\"");
        }
        // 0.3.4 (Andrzej): trait tooltips name the kind of event, never the event.
        java.util.List<String[]> pros = landlordsector.ui.Tips.tenantTrait(landlordsector.data.TenantTraits.get("prosperous"));
        boolean money = false;
        for (String[] line : pros) {
            if (line[0].equals("More likely to have good house events about money") && "+".equals(line[1])) money = true;
            expect(!line[0].contains("furniture") && !line[0].contains("times as likely"), "prosperous tooltip names no event: " + line[0]);
        }
        expect(money, "Prosperous: more likely to have good house events about money");
        java.util.List<String[]> vandalTip = landlordsector.ui.Tips.tenantTrait(landlordsector.data.TenantTraits.get("vandal"));
        boolean damage = false;
        for (String[] line : vandalTip) if (line[0].equals("More likely to have bad house events about damage to the home") && "-".equals(line[1])) damage = true;
        expect(damage, "Vandal: more likely to have bad house events about damage to the home, in red");
        // 0.3.6 (Andrzej): only the verb and the trait names are colored, each name by its own good or bad.
        int verbLines = 0;
        for (landlordsector.data.TenantTraits.Def d : landlordsector.data.TenantTraits.all()) {
            for (String[] line : landlordsector.ui.Tips.tenantTrait(d)) {
                boolean likes = line[0].startsWith("Likes homes"), hates = line[0].startsWith("Hates homes");
                if (!likes && !hates) continue;
                verbLines++;
                expect(line[1] == null && line.length >= 6, d.id + ": the likes/hates line itself is plain");
                expect((likes ? "Likes" : "Hates").equals(line[2]) && (likes ? "+" : "-").equals(line[3]),
                        d.id + ": the verb is colored green or red");
                for (int i = 4; i + 1 < line.length; i += 2) {
                    Boolean g = landlordsector.data.HouseTraits.byName(line[i]);
                    // Upgrades are always green (0.4.0).
                    if (g == null && line[0].contains(" homes with ")) g = Boolean.TRUE;
                    expect(g != null && (g ? "+" : "-").equals(line[i + 1]), d.id + ": " + line[i] + " has its own color");
                }
            }
        }
        expect(verbLines > 5, "tenant traits show likes and hates lines");
        java.util.Set<String> cold = new java.util.HashSet<>(java.util.Arrays.asList("cold"));
        java.util.Set<String> veryCold = new java.util.HashSet<>(java.util.Arrays.asList("very_cold", "habitable"));
        java.util.List<String> geo = java.util.Collections.singletonList("geothermal");
        expect(Math.abs(landlordsector.data.HouseTraits.hazardOffset(geo, cold) - 0.25f) < 0.001f
                && Math.abs(landlordsector.data.HouseTraits.hazardOffset(geo, veryCold) - 0.5f) < 0.001f,
                "Geothermal takes the cold's 25% (extreme cold 50%) hazard off its home");
        expect(landlordsector.data.HouseTraits.hazardOffset(geo, new java.util.HashSet<>()) == 0f,
                "Geothermal does nothing on a world that is not cold");
        expect(landlordsector.data.HouseTraits.get("geothermal").conflicts.contains("frozen_pipes")
                && landlordsector.data.HouseTraits.get("frozen_pipes").conflicts.contains("geothermal"),
                "a Geothermal home is never also Freezing");
        expect(landlordsector.data.HouseTraits.get("air_conditioned").cancels.isEmpty()
                && landlordsector.data.HouseTraits.get("air_conditioned").levels.get("heat") == -1f,
                "Air conditioning reads Heat -1 (0.5.0), not a cancelled condition");
        java.util.Random geoRoll = new java.util.Random(7);
        for (int i = 0; i < 2000; i++) {
            java.util.List<String> r = landlordsector.data.HouseTraits.roll(cold, "cold", false, 3, geoRoll);
            expect(!(r.contains("geothermal") && (r.contains("frozen_pipes") || r.contains("heated_floors"))),
                    "Geothermal never rolls with Freezing or Toasty");
        }
        for (landlordsector.data.TenantTraits.Def d : landlordsector.data.TenantTraits.all()) {
            for (String t : d.likes) expect(houseTags.contains(t), d.id + " likes " + t + ", which no house trait or upgrade has");
            for (String t : d.dislikes) expect(houseTags.contains(t), d.id + " dislikes " + t + ", which no house trait or upgrade has");
            for (String ev : d.events.keySet()) expect(eventIds.contains(ev), d.id + " names event " + ev + ", which does not exist");
        }
        expect(landlordsector.data.TenantTraits.get("vandal") != null && landlordsector.data.TenantTraits.get("filthy") != null
                && landlordsector.data.TenantTraits.get("prosperous") != null && landlordsector.data.TenantTraits.get("pollen_allergy") != null,
                "Andrzej's examples: vandal, filthy, prosperous, pollen allergy");
        // Pirates find vandals, Tri-Tachyon finds the prosperous.
        java.util.Set<String> none = java.util.Collections.emptySet();
        landlordsector.data.TenantTraits.Def vandal = landlordsector.data.TenantTraits.get("vandal");
        landlordsector.data.TenantTraits.Def rich = landlordsector.data.TenantTraits.get("prosperous");
        expect(landlordsector.data.TenantTraits.weight(vandal, "pirates", none, 1f)
                > 3f * landlordsector.data.TenantTraits.weight(vandal, "tritachyon", none, 1f), "pirates bring vandals");
        expect(landlordsector.data.TenantTraits.weight(rich, "tritachyon", none, 1f)
                > 3f * landlordsector.data.TenantTraits.weight(rich, "pirates", none, 1f), "Tri-Tachyon brings the prosperous");
        java.util.Random rnd = new java.util.Random(1);
        int pirateBad = 0, ttBad = 0;
        for (int i = 0; i < 400; i++) {
            for (String id : landlordsector.data.TenantTraits.roll("pirates", none, 1f, rnd)) {
                if (Boolean.FALSE.equals(landlordsector.data.TenantTraits.get(id).good)) pirateBad++;
            }
            for (String id : landlordsector.data.TenantTraits.roll("tritachyon", none, 1f, rnd)) {
                if (Boolean.FALSE.equals(landlordsector.data.TenantTraits.get(id).good)) ttBad++;
            }
        }
        expect(pirateBad > 2 * ttBad, "pirate tenants roll far more bad traits than Tri-Tachyon ones (" + pirateBad + " vs " + ttBad + ")");
        for (landlordsector.data.FinderDefs.Def f : landlordsector.data.FinderDefs.all()) {
            expect(!f.first.isEmpty() && f.hire > 0f && f.search > 0f && f.days > 0f && f.tenants > 0, "headhunter " + f.id + " is complete");
            expect(f.pitch.indexOf('%') < 0 && f.pitch.length() < 80, "headhunter " + f.id + " has a short plain pitch");
        }

        // Tenant math: Andrzej's vandal is far worse in a greedy shack than in a charity estate.
        float vandalShack = TenantRules.eventWeight(false, true, false, 1f, 4f, 30f, RentSetting.GREEDY, 0, 50f);
        float vandalEstate = TenantRules.eventWeight(false, true, false, 1f, 4f, 80f, RentSetting.CHARITY, 5, 50f);
        expect(vandalShack > 8f * vandalEstate, "a vandal wrecks a greedy shack far more than a charity estate ("
                + vandalShack + " vs " + vandalEstate + ")");
        expect(TenantRules.eventWeight(true, false, false, 1f, 1f, 90f, RentSetting.NORMAL, 3, 50f)
                > TenantRules.eventWeight(true, false, false, 1f, 1f, 10f, RentSetting.NORMAL, 3, 50f), "happy tenants bring good events");
        expect(TenantRules.eventWeight(false, false, true, 1f, 1f, 50f, RentSetting.NORMAL, 3, 0f)
                > 2f * TenantRules.eventWeight(false, false, true, 1f, 1f, 50f, RentSetting.NORMAL, 3, 100f), "security stops crime");
        // 0.3.3: wealth fits a tier (Andrzej's examples: S wants a villa or an estate, never a shack; a pirate never
        // affords a villa, even on cheap rent). The rent setting moves the price by at most one tier.
        expect(TenantRules.fitTier(1) == 0 && TenantRules.fitTier(6) == 5, "E fits a shack, S an estate");
        expect(!TenantRules.fits(0, RentSetting.NORMAL, 6) && !TenantRules.fits(0, RentSetting.GREEDY, 6),
                "S wealth won't live in a shack at any rent");
        expect(TenantRules.fits(4, RentSetting.GREEDY, 6) && TenantRules.fits(5, RentSetting.GREEDY, 6)
                && TenantRules.pricePenalty(4, RentSetting.GREEDY, 6) == 0f && TenantRules.beneathPenalty(4, 6) == 0f,
                "S wealth lives happily in a villa or an estate, even on Greedy rent");
        for (RentSetting rs : RentSetting.values()) {
            if (rs == RentSetting.FREE) continue;
            expect(!TenantRules.fits(4, rs, 1) && !TenantRules.fits(4, rs, 2), "E and D wealth can't pay for a villa on " + rs.label);
        }
        expect(TenantRules.fits(1, RentSetting.CHARITY, 1) && TenantRules.pricePenalty(1, RentSetting.CHARITY, 1) == 0f,
                "Charity rent brings a studio in reach of E wealth");
        expect(TenantRules.pricePenalty(2, RentSetting.NORMAL, 3) == 0f
                && TenantRules.pricePenalty(2, RentSetting.HIGH, 3) == 0.5f * TenantRules.STRETCH
                && TenantRules.pricePenalty(2, RentSetting.GREEDY, 3) == TenantRules.STRETCH,
                "rent above the tenant's tier is a stretch, half a tier at a time");
        expect(TenantRules.beneathPenalty(2, 5) == TenantRules.BENEATH && TenantRules.fits(2, RentSetting.NORMAL, 5),
                "two tiers down is beneath them but they still live there");
        expect(TenantRules.applicantWealth(4, 3, 0) == 5 && TenantRules.applicantWealth(0, 1, 0) == 0,
                "applicants answer an advert for their kind of home, tilted by the faction");
        expect(TenantRules.tenantHappiness(60f, 0f, 0, 1, 0f, 0f) == 45f, "a disliked tag costs 15 happiness");
        expect(TenantRules.tenantHappiness(60f, 0f, 1, 0, 0f, 0f) == 68f, "a liked tag adds 8 happiness");
        expect(TenantRules.moveOutChance(10f, true) == 0f && TenantRules.moveOutChance(10f, false) > 0f
                && TenantRules.moveOutChance(50f, false) == 0f, "only unhappy, disloyal tenants move out");
        expect(TenantRules.arrivalChance(1f, 50f, RentSetting.CHARITY) > TenantRules.arrivalChance(1f, 50f, RentSetting.GREEDY),
                "cheap rent draws applicants faster");
        expect(landlordsector.data.TenantEvents.minDaysBetween() >= 5f, "at most one event per home every 5 days (Andrzej)");

        // Listings by size (0.5.0, Andrzej: "Size 8 = 8 properties potentially").
        expect(Pricing.listingCount(8) == 8 && Pricing.listingCount(2) == 0, "a market has room for one home per size");
        java.util.Random lr = new java.util.Random(4);
        int lo = 99, hi = 0;
        for (int i = 0; i < 500; i++) {
            int n = MarketRules.listingRoll(8, lr);
            lo = Math.min(lo, n);
            hi = Math.max(hi, n);
        }
        expect(lo == 4 && hi == 8, "a size 8 market with nothing owned lists 4 to 8 homes, got " + lo + " to " + hi);
        expect(MarketRules.listingRoll(0, lr) == 0 && MarketRules.listingRoll(1, lr) == 1,
                "no room, no listings; one free home lists one");

        // Climates from vanilla planet types.
        expect(Climate.ofType("terran") == Climate.TEMPERATE, "terran is temperate");
        expect(Climate.ofType("terran-eccentric") == Climate.TEMPERATE, "terran-eccentric is temperate");
        expect(Climate.ofType("arid") == Climate.ARID && Climate.ofType("desert1") == Climate.ARID, "arid, desert");
        expect(Climate.ofType("tundra") == Climate.COLD && Climate.ofType("frozen2") == Climate.COLD, "cold");
        expect(Climate.ofType("cryovolcanic") == Climate.COLD, "cryovolcanic is cold");
        expect(Climate.ofType("water") == Climate.OCEAN, "water is ocean");
        expect(Climate.ofType("jungle") == Climate.JUNGLE, "jungle");
        checkUpgrades040(java.nio.file.Paths.get(args[0]).getParent());
        expect(Climate.ofType("barren") == Climate.HOSTILE && Climate.ofType("toxic") == Climate.HOSTILE
                && Climate.ofType("lava") == Climate.HOSTILE && Climate.ofType("rocky_metallic") == Climate.HOSTILE,
                "barren, toxic, lava and rocky worlds are hostile");
        checkPlanetTypes042(java.nio.file.Paths.get(args[0]).getParent());
        checkWorlds080();
        checkFeats150(java.nio.file.Paths.get(args[0]).getParent().getParent().resolve("achievements_renewed")
                .resolve("achievements.csv"));

        if (!problems.isEmpty()) {
            for (String p : problems) System.err.println("FAIL: " + p);
            System.exit(1);
        }
        System.out.println("Landlordsector rules verified: standard " + typical + "x " + tg + ", Earth-like " + earth
                + "x " + Pricing.grade(earth) + ", Lunamun " + lunamun + "x " + lg + ", magma with pirates " + magma
                + "x " + Pricing.grade(magma) + ", estate rent " + estateRent);
    }

    /** Reads a Starsector JSON file: # comments stripped. */
    static JSONObject json(java.nio.file.Path path) throws Exception {
        String raw = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        StringBuilder text = new StringBuilder();
        for (String line : raw.split("\n")) {
            int hash = line.indexOf('#');
            text.append(hash >= 0 ? line.substring(0, hash) : line).append('\n');
        }
        return new JSONObject(text.toString());
    }

    /** Loads every data file next to tiers.json. */
    static void loadAll(String tiersPath) throws Exception {
        java.nio.file.Path dir = Paths.get(tiersPath).getParent();
        TierTable.load(json(dir.resolve("tiers.json")));
        landlordsector.data.ConditionTable.load(json(dir.resolve("conditions.json")));
        landlordsector.data.HouseTraits.load(json(dir.resolve("house_traits.json")));
        landlordsector.data.TenantTraits.load(json(dir.resolve("tenant_traits.json")));
        landlordsector.data.TenantEvents.load(json(dir.resolve("tenant_events.json")));
        landlordsector.data.FinderDefs.load(json(dir.resolve("headhunters.json")));
        landlordsector.data.Names.load(json(dir.resolve("names.json")));
        landlordsector.data.Upgrades.load(json(dir.resolve("upgrades.json")));
        landlordsector.data.Levels.load(json(dir.resolve("levels.json")));
        landlordsector.data.Environment.load(json(dir.resolve("environment.json")));
        landlordsector.data.Services.load(json(dir.resolve("services.json")));
        landlordsector.data.Worlds.load(json(dir.resolve("worlds.json")));
        landlordsector.Kids.load(json(dir.resolve("kid_events.json")));
        landlordsector.data.BuildTable.load(json(dir.resolve("construction.json")));
        landlordsector.data.BuilderDefs.load(json(dir.resolve("builders.json")));
        landlordsector.data.Areas.load(json(dir.resolve("areas.json")));
    }

    /** 2.0.0 construction numbers (author, 2026-12-11). */
    static void checkConstruction200() {
        // the author's table (room before 2.2.0, families wanted since): 3 = 2, 5 = 10, 8 = 35, 10 = 100, 11 = 150,
        // 12 = 200, 13+ = 500.
        int[][] room = {{2, 0}, {3, 2}, {5, 10}, {8, 35}, {10, 100}, {11, 150}, {12, 200}, {13, 500}, {20, 500}};
        for (int[] r : room) {
            expect(BuildTable.wanted(r[0]) == r[1], "size " + r[0] + " wants " + r[1] + " homes, got "
                    + BuildTable.wanted(r[0]));
        }
        for (int s = 4; s <= 13; s++) {
            expect(BuildTable.wanted(s) >= BuildTable.wanted(s - 1), "families wanted never fall with size");
        }
        // 2.2.0 housing slots (the author: "the city center can hold 1 house at size 3, 2 at 4, 4 at 5"), the spaceport
        // and megaport more, every building at least one.
        // 2.4.0 (the author: "reduce them by 33% rounded down"): 1, 1, 2, 4 at size 3 to 6.
        expect(BuildTable.slots(3, 1f) == 1 && BuildTable.slots(4, 1f) == 1 && BuildTable.slots(5, 1f) == 2
                && BuildTable.slots(6, 1f) == 4 && BuildTable.slots(10, 1f) == 26,
                "the city center holds 1, 1, 2, 4 and 26 homes at size 3, 4, 5, 6 and 10");
        expect(BuildTable.slots(3, 0.5f) == 1 && BuildTable.slots(2, 1f) == 0, "at least one from size 3, none below");
        for (int s = 4; s <= 13; s++) expect(BuildTable.slots(s, 1f) >= BuildTable.slots(s - 1, 1f), "slots grow with size");
        landlordsector.data.Environment.Neighbor center = landlordsector.data.Environment.of("population", null);
        landlordsector.data.Environment.Neighbor port = landlordsector.data.Environment.of("spaceport", null);
        landlordsector.data.Environment.Neighbor mega = landlordsector.data.Environment.of("megaport", null);
        landlordsector.data.Environment.Neighbor mine = landlordsector.data.Environment.of("x_mine",
                java.util.Set.of("mining"));
        expect(center.slots == 1f && port.slots > center.slots && mega.slots > port.slots && mine.slots > center.slots,
                "the city center has the fewest slots, the spaceport more, the megaport most; mining more than the center");
        expect(mega.build > port.build && port.build > 1f && center.build < 1f,
                "homes go up fastest by the megaport, slower in the crowded city center");
        expect(landlordsector.data.Environment.slotsOf(landlordsector.data.Environment.NOTHING, null) == 0.5f,
                "the residential area has half the city center's slots");
        // 2.2.0 build time: each upgrade adds a day (2.14.1, it was 10%), a better finish takes longer.
        expect(BuildTable.work("small_house", 0, BuildTable.finish("basic")) == 60f
                && Math.abs(BuildTable.work("small_house", 3, BuildTable.finish("basic")) - 63f) < 0.01f
                && Math.abs(BuildTable.work("estate", 3, BuildTable.finish("fine")) - 273f) < 0.01f,
                "three upgrades add 3 days: a small house 60 to 63, a Fine estate 270 to 273");
        expect(BuildTable.upgradeDaysText(1).equals("1 day") && BuildTable.upgradeDaysText(3).equals("3 days"),
                "upgrade days in words");
        expect(BuildTable.finish("careful").days > 1f && BuildTable.finish("fine").days > BuildTable.finish("careful").days,
                "Careful and Fine finishes take longer");
        // Crews: one, then 150k, 400k, 1 million, 4 million.
        // Desirability: the size families want most moves with the colony (the author: "pivot it with size").
        int[][] peaks = {{3, 1}, {4, 1}, {5, 2}, {6, 2}, {7, 3}, {8, 3}, {9, 4}, {12, 4}};
        for (int[] p : peaks) {
            int best = 0;
            for (int t = 1; t < 6; t++) {
                if (BuildTable.sizeDesire(t, p[0]) > BuildTable.sizeDesire(best, p[0])) best = t;
            }
            expect(best == p[1], "a size " + p[0] + " colony wants tier " + p[1] + " most, got " + best);
        }
        expect(BuildTable.sizeDesire(2, 5) == 92f && BuildTable.sizeDesire(0, 5) == 15f
                && BuildTable.sizeDesire(5, 5) == 7f, "the author's curve on a size 5 colony: 15 ... 92 ... 7");
        // Selling: Fair at 92 in about 2 months; Greedy still sells a wanted home, never an unwanted one.
        BuildTable.Option greedy = BuildTable.price("greedy");
        float fair = BuildTable.saleChance(92f, 0f);
        expect(fair > 0.4f && fair < 0.5f, "a Small house at 92, Fair, sells in about 2 months: " + fair);
        expect(BuildTable.saleChance(92f, greedy) > 0.25f, "a wanted home still sells at Greedy");
        expect(BuildTable.saleChance(15f, greedy) == 0f, "an unwanted home never sells at Greedy");
        expect(BuildTable.saleChance(25f, 15f) > BuildTable.saleChance(25f, 0f), "a Bargain sells sooner");
        // 2.2.0 Not for sale: above Greedy, nobody buys it.
        java.util.List<BuildTable.Option> prices = BuildTable.prices();
        BuildTable.Option keep = prices.get(prices.size() - 1);
        expect(keep.keep && "Not for sale".equals(keep.name) && BuildTable.saleChance(100f, keep) == 0f
                && prices.indexOf(greedy) == prices.size() - 2, "Not for sale comes after Greedy and never sells");
        // 2.2.0 Desirability from the stats (the author: S location, commute, air, A noise, full comfort, decor and
        // security "is always going to sell like hot cakes, even for a greedy price"; F in everything with no security
        // "will be mid").
        java.util.Map<String, Float> great = new java.util.LinkedHashMap<>();
        great.put("location", BuildTable.locationScore(2f));
        great.put("commute", 75f);
        great.put("air", 75f);
        great.put("noise", 65f);
        great.put("comfort", 100f);
        great.put("decor", 100f);
        great.put("security", 100f);
        float topQ = BuildTable.quality(great);
        float top = BuildTable.desirability(2, 5, topQ);
        expect(top == 100f && BuildTable.saleChance(top, greedy) > 0.3f, "a great home sells fast even at Greedy: "
                + topQ + " " + top);
        java.util.Map<String, Float> worst = new java.util.LinkedHashMap<>();
        worst.put("location", BuildTable.locationScore(0.35f));
        worst.put("commute", 20f);
        worst.put("air", 20f);
        worst.put("noise", 20f);
        worst.put("comfort", 20f);
        worst.put("decor", 10f);
        worst.put("security", 0f);
        float low = BuildTable.desirability(2, 5, BuildTable.quality(worst));
        expect(low > 35f && low < 60f, "an F home is mid: " + low);
        expect(Math.abs(BuildTable.qualityMult(50f) - 1f) < 0.0001f && BuildTable.locationScore(1f) == 50f
                && BuildTable.locationScore(2f) == 75f, "a plain home (quality 50, location x1) is the author's curve");
        // 2.2.0 colony appeal: workplaces and supplies.
        expect(Math.abs(BuildTable.workplaceMult(3) - 1.12f) < 0.001f && Math.abs(BuildTable.workplaceMult(10) - 1.2f)
                < 0.001f, "each industry +4%, +20% at most");
        expect(Math.abs(BuildTable.supplyMult(0) - 1.05f) < 0.001f && Math.abs(BuildTable.supplyMult(2) - 0.94f) < 0.001f
                && BuildTable.supplyMult(-1) == 1f, "no shortages +5%, each short good -3%, unknown nothing");
        // Growth: a shortage lowers it (not below size 4, not with the setting off), homes to spare raise it.
        expect(BuildTable.growth(0, 9, 10, 5, true) == -5f, "9 families and no homes on size 5: growth -5");
        expect(BuildTable.growth(0, 2, 2, 3, true) == 0f, "no shortage penalty on a size 3 colony");
        expect(BuildTable.growth(0, 9, 10, 5, false) == 0f, "no shortage penalty with the setting off");
        expect(BuildTable.growth(3, 0, 10, 5, true) > 0f && BuildTable.growth(3, 0, 10, 5, false) > 0f,
                "homes to spare raise growth");
        expect(BuildTable.growth(4, 4, 10, 5, true) == 0f, "as many homes as families: no change");
        // Cost: hazard and hostile markets.
        expect(Math.abs(BuildTable.hazardMult(3f) - 2.5f) < 0.001f && BuildTable.hazardMult(0.5f) == 0.75f
                && BuildTable.hazardMult(1f) == 1f, "300% hazard x2.5, 50% at the floor x0.75");
        expect(Math.abs(BuildTable.hostileMult(3) - 1.15f) < 0.001f && Math.abs(BuildTable.hostileMult(40) - 1.5f) < 0.001f,
                "hostiles +5% each, +50% at most");
        // Companies: the local builders plus five, each on its own world (2.2.0: no Den Salvage Builders, "pirates are
        // not builders").
        landlordsector.data.BuilderDefs.Def local = landlordsector.data.BuilderDefs.local();
        expect(local != null && landlordsector.data.BuilderDefs.all().size() == 8
                && landlordsector.data.BuilderDefs.get("bc_kantas_den") == null,
                "the local builders and eight companies (2.5.0: three from other mods)");
        // 2.5.0 companies from other mods (the author's picks).
        landlordsector.data.BuilderDefs.Def uaf = landlordsector.data.BuilderDefs.get("bc_uaf");
        landlordsector.data.BuilderDefs.Def lab = landlordsector.data.BuilderDefs.get("bc_phase_lab");
        landlordsector.data.BuilderDefs.Def seph = landlordsector.data.BuilderDefs.get("bc_sephira");
        expect(uaf != null && "uaf_bakery_branch".equals(uaf.unlocks) && uaf.unlockLevel == 2
                && landlordsector.data.BuilderDefs.unlocking("uaf_bakery_branch") == uaf,
                "the Auroran builders unlock the Interplanetary Confectionery at Trusted");
        // 2.5.1 (the author, 2026-12-12: "move to new aurora"): homeMarket tries every id before the names, so New Aurora's own market
        // id comes first, for the builders and the headhunter.
        landlordsector.data.FinderDefs.Def uafHh = landlordsector.data.FinderDefs.get("hh_new_auroria");
        expect(uaf != null && !uaf.markets.isEmpty() && "uaf_eva_station_market".equals(uaf.markets.get(0))
                && uafHh != null && !uafHh.markets.isEmpty() && "uaf_eva_station_market".equals(uafHh.markets.get(0)),
                "the Auroran builders and headhunter live on New Aurora (uaf_eva_station_market) first");
        expect(lab != null && lab.hire == 1_000_000f && lab.cost == 1f && lab.speed > 1f && lab.badTraits < 1f
                && lab.goodRolls > 0, "Phase Lab: 1 million, then a straight upgrade (no downside)");
        expect(seph != null && "bbplus_berrec".equals(seph.via) && seph.minRel == 0.66f && seph.cost == 1f
                && seph.speed >= 2f && seph.badTraits == 0f && seph.goodRolls == 2 && "sephiran".equals(seph.signature)
                && landlordsector.data.BuilderDefs.byVia("bbplus_berrec") == seph,
                "Sephira: through Berrec at 66, plain price, twice as fast, no flaws, two good traits, Sephiran homes");
        landlordsector.data.HouseTraits.Def sephiran = landlordsector.data.HouseTraits.get("sephiran");
        expect(sephiran != null && sephiran.good && sephiran.builtOnly && sephiran.weight == 0f,
                "Sephiran is a good trait nobody rolls");
        // 2.2.0 (the author): the local builders take 50% longer and make 50% more flaws.
        expect(local != null && Math.abs(1f / local.speed - 1.5f) < 0.01f && local.badTraits == 1.5f && local.cost == 1f,
                "the local builders: 50% longer, 50% more flaws, plain price");
        landlordsector.data.BuilderDefs.Def prefab = landlordsector.data.BuilderDefs.get("bc_chicomoztoc");
        expect(prefab != null && prefab.speed == 1.6f && prefab.cost > 1f, "the Prefab Combine: 60% faster, costs more");
        for (landlordsector.data.BuilderDefs.Def d : landlordsector.data.BuilderDefs.all()) {
            expect(!d.markets.isEmpty() && d.hire > 0f && d.cost > 0f && d.speed > 0f && !d.perk.isEmpty()
                    && !d.first.isEmpty(), d.id + ": a market, a price, a perk and a person");
            expect(!d.perk.contains("dearer") && !d.pitch.contains("dearer"), d.id + ": no \"dearer\" (0.3.5 plain words)");
            for (String id : d.traitBoost.keySet()) {
                expect(landlordsector.data.HouseTraits.isTrait(id), d.id + " boosts a house trait that exists: " + id);
            }
        }
        // The traits only built homes get.
        // 2.1.0: one trait per player-built AoTD building, each with its own buildings; the Garden's is the strongest.
        java.util.Set<String> buildings = new java.util.HashSet<>();
        float best = 0f;
        String bestId = null;
        for (String id : new String[] {"capital", "landmark", "futuristic", "paradise", "scholarly", "otherworldly",
                "guarded", "pioneering", "industrious", "solar", "gateway"}) {
            landlordsector.data.HouseTraits.Def d = landlordsector.data.HouseTraits.get(id);
            expect(d != null && d.builtOnly && d.good && d.desire > 0f, id + ": a good trait only built homes get");
            if (d == null) continue;
            for (String b : d.anyIndustry) expect(buildings.add(b), b + " gives only one trait");
            if (d.desire > best) {
                best = d.desire;
                bestId = id;
            }
        }
        expect("paradise".equals(bestId), "the Garden of Elysium's Paradise is the most wanted: " + bestId);

        // 2.3.0 area upgrades (the author: "Schools, parks, etc").
        java.util.Collection<landlordsector.data.Areas.Def> areas = landlordsector.data.Areas.all();
        expect(areas.size() == 9, "nine area upgrades: " + areas.size());
        for (landlordsector.data.Areas.Def a : areas) {
            expect(a.id.startsWith("area_") && !a.name.isEmpty() && !a.near.isEmpty() && a.cost > 0f && a.days > 0f
                    && a.effects.price == 1f, a.id + ": a name, a cost, days, and its value in the location only");
            expect(landlordsector.data.HouseTraits.get(a.id) == a.effects, a.id + " counts like a house trait");
            expect(Math.abs(a.price - 1f) > 0.001f || a.slots > 0f, a.id + " changes the homes' location or room");
        }
        landlordsector.data.Areas.Def walls = landlordsector.data.Areas.get("area_sound_walls");
        landlordsector.data.Areas.Def tram = landlordsector.data.Areas.get("area_tram");
        landlordsector.data.Areas.Def taller = landlordsector.data.Areas.get("area_taller");
        landlordsector.data.Areas.Def school = landlordsector.data.Areas.get("area_school");
        expect(walls != null && landlordsector.data.Areas.fits(walls, mine)
                && !landlordsector.data.Areas.fits(walls, landlordsector.data.Environment.of(null, null)),
                "sound walls fit by mining, not in a quiet residential area");
        expect(tram != null && !landlordsector.data.Areas.fits(tram, center) && landlordsector.data.Areas.fits(tram, port),
                "no tram line in the city center, one by the spaceport");
        expect(taller != null && taller.slots == 0.5f && BuildTable.slots(6, 1f + taller.slots) > BuildTable.slots(6, 1f),
                "taller buildings make room for 50% more homes");
        expect(school != null && school.effects.kidsHappiness() > 0f && school.effects.desire > 0f,
                "a school makes families with kids happier and the homes more wanted");
        // 2.3.0 loyalty (the author liked "building companies that grow with you").
        java.util.List<landlordsector.data.BuilderDefs.Level> lv = landlordsector.data.BuilderDefs.levels();
        expect(lv.size() == 3 && lv.get(0).homes == 5 && lv.get(1).homes == 15 && lv.get(2).homes == 30,
                "loyalty at 5, 15 and 30 homes");
        for (int i = 1; i < lv.size(); i++) {
            expect(lv.get(i).cost <= lv.get(i - 1).cost && lv.get(i).speed >= lv.get(i - 1).speed
                    && lv.get(i).badTraits <= lv.get(i - 1).badTraits, "each loyalty level is better than the last");
        }
        expect(landlordsector.data.BuilderDefs.levelIndex(4) == 0 && landlordsector.data.BuilderDefs.levelIndex(5) == 1
                && landlordsector.data.BuilderDefs.levelIndex(40) == 3 && landlordsector.data.BuilderDefs.nextLevel(40) == null,
                "levels by homes built");
        for (landlordsector.data.BuilderDefs.Level l : lv) {
            expect(!l.name.toLowerCase().contains("partner"), "no \"partner\" in level names (the author's family rule)");
        }
        // 2.4.0: area upgrades take half the days they took in 2.3.0 (45 to 120 became 23 to 60).
        for (landlordsector.data.Areas.Def a : areas) expect(a.days <= 60f, a.id + " takes at most 60 days: " + a.days);
    }

    /** 1.8.0: every kid skill a trait names is in skill_data.csv, and every .skill script class exists. */
    static void checkKidSkills180(String tiersPath) throws Exception {
        java.nio.file.Path root = Paths.get(tiersPath).getParent().getParent().getParent().getParent();
        java.nio.file.Path dir = root.resolve("data/characters/skills");
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (String row : java.nio.file.Files.readAllLines(dir.resolve("skill_data.csv"))) {
            if (row.startsWith("id,") || row.trim().isEmpty()) continue;
            ids.add(row.substring(0, row.indexOf(',')));
        }
        for (landlordsector.data.TenantTraits.Def d : landlordsector.data.TenantTraits.all()) {
            if (d.officerSkill != null) expect(ids.contains(d.officerSkill), d.id + ": no skill " + d.officerSkill);
            if (d.adminSkill != null) expect(ids.contains(d.adminSkill), d.id + ": no skill " + d.adminSkill);
        }
        for (String id : new String[] {landlordsector.Kids.ACADEMY_OFFICER, landlordsector.Kids.ACADEMY_ADMIN,
                landlordsector.Kids.TUTORED, landlordsector.Kids.BUSINESS, "lls_timid", "lls_hothead", "lls_unpopular",
                "lls_wasteful"}) {
            expect(ids.contains(id), "skill_data.csv has " + id);
        }
        for (String id : ids) {
            java.nio.file.Path f = dir.resolve(id + ".skill");
            expect(java.nio.file.Files.exists(f), "a .skill file for " + id);
            if (!java.nio.file.Files.exists(f)) continue;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"script\":\"([^\"]+)\"")
                    .matcher(new String(java.nio.file.Files.readAllBytes(f), java.nio.charset.StandardCharsets.UTF_8));
            int n = 0;
            while (m.find()) {
                n++;
                try {
                    Class.forName(m.group(1), false, RulesCheck.class.getClassLoader());
                } catch (ClassNotFoundException e) {
                    expect(false, id + ": no class " + m.group(1));
                }
            }
            expect(n > 0, id + ": has a script");
        }
        for (landlordsector.Kids.Event e : landlordsector.Kids.events()) {
            expect(e.trait == null || landlordsector.data.TenantTraits.get(e.trait) != null, e.id + ": trait " + e.trait);
            expect(e.minStage >= 1 && e.maxStage <= 5 && e.minStage <= e.maxStage, e.id + ": stages 1 to 5");
        }
        expect(landlordsector.Kids.events().size() >= 20, "kid_events.json loaded");
    }

    /**
     * 0.8.0 (Andrzej: more homes, findable estates, unique worlds): the room per size, estates from size 6, and a
     * world table that names only real tiers, with a name and a line for each world.
     */
    static void checkWorlds080() {
        expect(Pricing.housingRoom(2) == 0 && Pricing.housingRoom(3) == 4 && Pricing.housingRoom(6) == 13
                && Pricing.housingRoom(8) == 24 && Pricing.housingRoom(10) == 36, "room per size 0, 4, 13, 24, 36");
        Tier estate = TierTable.get("estate");
        expect(estate != null && estate.minSize <= 6, "estates are listed from size 6 (0.8.0)");
        expect(landlordsector.data.Worlds.all().size() >= 30, "at least 30 worlds in worlds.json");
        for (landlordsector.data.Worlds.Def w : landlordsector.data.Worlds.all().values()) {
            expect(w.name != null && !w.name.isEmpty() && w.line != null && !w.line.isEmpty(),
                    "worlds.json: " + w.id + " has a name and a line");
            expect(w.homes > 0f && w.effect.price > 0f, "worlds.json: " + w.id + " homes and price above 0");
            for (String tier : w.tiers.keySet()) {
                expect(TierTable.get(tier) != null, "worlds.json: " + w.id + " names a real tier: " + tier);
            }
            for (String trait : w.traits.keySet()) {
                expect(landlordsector.data.HouseTraits.isTrait(trait), "worlds.json: " + w.id + " names a real house trait: "
                        + trait);
            }
        }
        landlordsector.data.Worlds.Def eb = landlordsector.data.Worlds.get("eochu_bres");
        expect(eb != null && Math.round(Pricing.housingRoom(6) * eb.homes) >= 20,
                "Eochu Bres, size 6, has room for 20 or more homes");
        // 0.8.1 (Andrzej: "the underground trait ... for sindria's apartments"): most Sindria homes are Underground,
        // and none get Sunny; a plain world rolls Underground rarely.
        landlordsector.data.Worlds.Def sin = landlordsector.data.Worlds.get("sindria");
        java.util.Random wr = new java.util.Random(11);
        int sinUnder = 0, plainUnder = 0, sinSunny = 0;
        for (int i = 0; i < 1000; i++) {
            // No condition at all: the lore alone makes Sindria's homes Underground.
            java.util.List<String> a = landlordsector.data.HouseTraits.roll(java.util.Set.of(), "hostile", false, 1,
                    sin.traits, wr);
            if (a.contains("underground")) sinUnder++;
            if (a.contains("sunny")) sinSunny++;
            if (landlordsector.data.HouseTraits.roll(java.util.Set.of("no_atmosphere"), "hostile", false, 1, wr)
                    .contains("underground")) {
                plainUnder++;
            }
        }
        expect(sinUnder == 1000 && plainUnder < 200 && sinSunny == 0, "every Sindria home is Underground, none Sunny: "
                + sinUnder + " of 1000, plain " + plainUnder + ", sunny " + sinSunny);
        landlordsector.data.Worlds.Def gil = landlordsector.data.Worlds.get("gilead");
        expect(gil != null && gil.effect.price > 1.2f && gil.tierMult("estate") > 1f, "Gilead: dear, with more estates");
    }

    /**
     * 0.4.2: every vanilla planet type maps to the picture type Andrzej drew it as, and art.json names only real
     * planet types and tiers (a typo would quietly fall back to the placeholder).
     */
    private static void checkPlanetTypes042(java.nio.file.Path dir) throws Exception {
        String[][] vanilla = {
                {"terran", "terran"}, {"terran-eccentric", "terran"}, {"jungle", "jungle"}, {"water", "water"},
                {"arid", "arid"}, {"desert", "desert"}, {"desert1", "desert"}, {"barren-desert", "desert"},
                {"tundra", "tundra"}, {"frozen", "frozen"}, {"frozen1", "frozen"}, {"frozen2", "frozen"},
                {"frozen3", "frozen"}, {"rocky_ice", "frozen"}, {"cryovolcanic", "cryovolcanic"},
                {"barren", "barren"}, {"barren2", "barren"}, {"barren3", "barren"}, {"barren_castiron", "barren"},
                {"barren-bombarded", "barren"}, {"rocky_metallic", "barren"}, {"rocky_unstable", "barren"},
                {"barren_venuslike", "toxic"}, {"toxic", "toxic"}, {"toxic_cold", "toxic"}, {"lava", "volcanic"},
                {"lava_minor", "volcanic"}, {"irradiated", "irradiated"}, {"gas_giant", "gas_giant"},
                {"ice_giant", "gas_giant"}};
        for (String[] v : vanilla) {
            expect(PlanetType.ofType(v[0]).id.equals(v[1]), "planet type " + v[0] + " shows the " + v[1] + " picture");
        }
        JSONObject ext = json(dir.resolve("art.json")).getJSONObject("exteriors");
        java.util.Set<String> types = new java.util.HashSet<>();
        for (PlanetType t : PlanetType.values()) types.add(t.id);
        types.add("default");
        java.util.Iterator<?> tiers = ext.keys();
        while (tiers.hasNext()) {
            String tier = String.valueOf(tiers.next());
            expect(TierTable.get(tier) != null, "art.json: " + tier + " is a tier");
            JSONObject byType = ext.getJSONObject(tier);
            expect(byType.has("default"), "art.json: " + tier + " has a default picture");
            java.util.Iterator<?> keys = byType.keys();
            while (keys.hasNext()) {
                String k = String.valueOf(keys.next());
                expect(types.contains(k), "art.json: " + tier + "." + k + " is a planet type");
            }
        }
        expect(ext.getJSONObject("shack").length() == PlanetType.values().length + 1,
                "art.json: a shack picture for every planet type");
        // 0.7.0: pictures load on demand in game, which cannot check files, so every listed file is checked here.
        java.nio.file.Path root = dir.getParent().getParent().getParent();
        int pictures = 0;
        java.util.Iterator<?> tiers2 = ext.keys();
        while (tiers2.hasNext()) {
            JSONObject byType = ext.getJSONObject(String.valueOf(tiers2.next()));
            java.util.Iterator<?> keys = byType.keys();
            while (keys.hasNext()) {
                org.json.JSONArray list = byType.getJSONArray(String.valueOf(keys.next()));
                for (int i = 0; i < list.length(); i++) {
                    java.nio.file.Path f = root.resolve(list.getString(i));
                    expect(java.nio.file.Files.isRegularFile(f), "art.json: " + list.getString(i) + " exists");
                    if (!java.nio.file.Files.isRegularFile(f)) continue;
                    java.awt.image.BufferedImage im = javax.imageio.ImageIO.read(f.toFile());
                    expect(im != null && im.getWidth() == 1024 && im.getHeight() == 640,
                            "art.json: " + list.getString(i) + " is 1024 x 640");
                    pictures++;
                }
            }
        }
        for (String tier : new String[] {"shack", "studio", "small_house", "house", "villa", "estate"}) {
            for (PlanetType t : PlanetType.values()) {
                expect(ext.getJSONObject(tier).optJSONArray(t.id) != null
                        && ext.getJSONObject(tier).getJSONArray(t.id).length() == 2,
                        "art.json: two " + tier + " pictures for " + t.id + " (0.7.1)");
            }
        }
        expect(pictures >= 168, "art.json: at least 168 pictures listed (0.7.1), found " + pictures);
        // 1.1.0: the rare third pictures, real tiers and planet types only, every file there and 1024 x 640.
        JSONObject all = json(dir.resolve("art.json"));
        double chance = all.optDouble("rareChance", -1d);
        expect(chance > 0d && chance <= 0.3d, "art.json: rareChance makes the third picture rare (0 to 0.3), found " + chance);
        JSONObject rare = all.optJSONObject("rare");
        expect(rare != null, "art.json: a rare section (1.1.0)");
        int rarePictures = 0;
        java.util.Iterator<?> rareTiers = rare == null ? java.util.Collections.emptyIterator() : rare.keys();
        while (rareTiers.hasNext()) {
            String tier = String.valueOf(rareTiers.next());
            expect(TierTable.get(tier) != null, "art.json rare: " + tier + " is a tier");
            JSONObject byType = rare.getJSONObject(tier);
            java.util.Iterator<?> keys = byType.keys();
            while (keys.hasNext()) {
                String k = String.valueOf(keys.next());
                expect(types.contains(k) && !"default".equals(k), "art.json rare: " + tier + "." + k + " is a planet type");
                org.json.JSONArray list = byType.getJSONArray(k);
                for (int i = 0; i < list.length(); i++) {
                    java.nio.file.Path f = root.resolve(list.getString(i));
                    expect(java.nio.file.Files.isRegularFile(f), "art.json rare: " + list.getString(i) + " exists");
                    if (!java.nio.file.Files.isRegularFile(f)) continue;
                    java.awt.image.BufferedImage im = javax.imageio.ImageIO.read(f.toFile());
                    expect(im != null && im.getWidth() == 1024 && im.getHeight() == 640,
                            "art.json rare: " + list.getString(i) + " is 1024 x 640");
                    rarePictures++;
                }
            }
        }
        // 1.1.1: all 84 homes (6 tiers x 14 planet types) have their third picture.
        expect(rarePictures == 84, "art.json: 84 rare pictures, one per tier and planet type (1.1.1), found " + rarePictures);
    }

    /** 0.4.0 and 0.5.0: upgrades, levels, environment and health: every entry names real things, the math holds. */
    private static void checkUpgrades040(java.nio.file.Path dir) throws Exception {
        expect(landlordsector.data.Levels.all().size() == 3 && landlordsector.data.Levels.get("radiation") != null
                && landlordsector.data.Levels.get("light") == null, "three home levels: heat, cold, radiation (0.5.0)");
        expect(landlordsector.data.Environment.scores().size() == 3, "three environment grades: commute, air, noise");
        expect(landlordsector.data.Upgrades.of(landlordsector.data.Upgrades.Kind.FURNITURE).size() >= 15,
                "at least 15 pieces of furniture");
        expect(landlordsector.data.Upgrades.of(landlordsector.data.Upgrades.Kind.RENOVATION).size() >= 25,
                "at least 25 upgrades (0.5.0: more upgrades)");
        java.util.Set<String> levelIds = new java.util.HashSet<>();
        for (landlordsector.data.Levels.Def l : landlordsector.data.Levels.all()) {
            levelIds.add(l.id);
            expect(l.words.length == 4, l.id + ": four words, 0 to 3");
        }
        java.util.Set<String> envIds = new java.util.HashSet<>();
        for (landlordsector.data.Environment.Score sc : landlordsector.data.Environment.scores()) envIds.add(sc.id);
        java.util.Set<String> multIds = new java.util.HashSet<>(levelIds);
        multIds.addAll(envIds);
        // The cargo items for furniture.
        java.nio.file.Path csv = dir.resolve("../../campaign/special_items.csv").normalize();
        java.util.Map<String, String[]> rows = new java.util.HashMap<>();
        for (String line : java.nio.file.Files.readAllLines(csv, java.nio.charset.StandardCharsets.UTF_8)) {
            String[] c = line.split(",", -1);
            if (c.length > 15 && !c[1].isEmpty() && !"id".equals(c[1])) rows.put(c[1], c);
        }
        // 2.9.0: the pieces are listed in the shared furniture list of OddiszCommons (id, kind, picture).
        java.nio.file.Path shared = dir.resolve("../oddisz_commons/furniture.csv").normalize();
        java.util.Set<String> listed = new java.util.LinkedHashSet<>();
        java.util.List<String> sharedLines = java.nio.file.Files.readAllLines(shared,
                java.nio.charset.StandardCharsets.UTF_8);
        expect(!sharedLines.isEmpty() && "id,kind,picture".equals(sharedLines.get(0).trim()),
                "oddisz_commons/furniture.csv starts with the header id,kind,picture");
        for (String line : sharedLines.subList(Math.min(1, sharedLines.size()), sharedLines.size())) {
            if (line.trim().isEmpty()) continue;
            String[] c = line.split(",", -1);
            expect(c.length == 3, "oddisz_commons/furniture.csv: three columns in " + line);
            expect(listed.add(c[0].trim()), "oddisz_commons/furniture.csv lists " + c[0] + " twice");
            expect(c[0].startsWith(landlordsector.data.Upgrades.ITEM_PREFIX), "oddisz_commons/furniture.csv: "
                    + c[0] + " is not a Landlordsector piece");
            expect(landlordsector.data.Upgrades.byItem(c[0].trim()) != null, "oddisz_commons/furniture.csv: "
                    + c[0] + " is no furniture in upgrades.json");
            expect(c.length < 2 || !c[1].trim().isEmpty(), "oddisz_commons/furniture.csv: " + c[0] + " has no kind");
        }
        // 2.10.0: From Zero's pieces, when its project sits next to this one (the workspace); else not checked.
        java.util.Set<String> otherPieces = new java.util.HashSet<>();
        java.nio.file.Path fz = dir.resolve("../../../../From Zero/data/config/oddisz_commons/furniture.csv").normalize();
        if (java.nio.file.Files.isRegularFile(fz)) {
            for (String line : java.nio.file.Files.readAllLines(fz, java.nio.charset.StandardCharsets.UTF_8)) {
                String id = line.split(",", -1)[0].trim();
                if (!id.isEmpty() && !"id".equals(id)) otherPieces.add(id);
            }
        }
        int foreign = 0;
        java.util.Set<String> eventIds = new java.util.HashSet<>();
        for (landlordsector.data.TenantEvents.Def e : landlordsector.data.TenantEvents.all()) eventIds.add(e.id);
        java.util.Set<String> likedTags = new java.util.HashSet<>();
        for (landlordsector.data.TenantTraits.Def t : landlordsector.data.TenantTraits.all()) {
            likedTags.addAll(t.likes);
            likedTags.addAll(t.dislikes);
            for (String l : t.levels.keySet()) expect(multIds.contains(l), t.id + " names unknown level or grade " + l);
        }
        for (landlordsector.data.HouseTraits.Def h : landlordsector.data.HouseTraits.all()) {
            for (String l : h.levels.keySet()) expect(levelIds.contains(l), h.id + " names unknown level " + l);
            for (String l : h.env.keySet()) expect(envIds.contains(l), h.id + " names unknown grade " + l);
            expect(landlordsector.data.Upgrades.get(h.id) == null, h.id + " is both a house trait and an upgrade");
        }
        for (landlordsector.data.Upgrades.Def d : landlordsector.data.Upgrades.all()) {
            for (String l : d.effects.levels.keySet()) expect(levelIds.contains(l), d.id + " names unknown level " + l);
            for (String l : d.effects.env.keySet()) expect(envIds.contains(l), d.id + " names unknown grade " + l);
            for (String e : d.effects.events.keySet()) expect(eventIds.contains(e), d.id + " names unknown event " + e);
            for (String t : d.effects.tags) expect(likedTags.contains(t), d.id + ": no tenant likes or hates tag " + t);
            for (String k : d.effects.kids.keySet()) {
                expect("happiness".equals(k) || "health".equals(k), d.id + ": kids effects are happiness and health");
            }
            for (String t : d.needs) expect(landlordsector.data.HouseTraits.isTrait(t), d.id + " needs unknown trait " + t);
            for (String t : d.fixes) expect(landlordsector.data.HouseTraits.isTrait(t), d.id + " fixes unknown trait " + t);
            for (String c : d.conflicts) expect(landlordsector.data.Upgrades.get(c) != null, d.id + " conflicts with unknown " + c);
            if (d.furniture() && d.foreign()) {
                // 2.10.0: another mod's piece. Its item and its row in the shared list are that mod's.
                foreign++;
                expect(d.id.equals(d.item), d.id + ": another mod's piece is keyed by its item id");
                expect(!rows.containsKey(d.item) && !listed.contains(d.item), d.id + ": not an item of ours");
                expect(!d.item.startsWith(landlordsector.data.Upgrades.ITEM_PREFIX), d.id + ": lls_ items are ours");
                expect(otherPieces.isEmpty() || otherPieces.contains(d.item), d.id
                        + ": no such piece in From Zero's oddisz_commons/furniture.csv");
                expect(landlordsector.data.Upgrades.byItem(d.item) == d, d.id + ": byItem finds it");
                expect(!landlordsector.data.Upgrades.ownFurniture().contains(d), d.id + ": never stocked by us");
            } else if (d.furniture()) {
                String[] row = rows.get(d.itemId());
                expect(row != null, d.id + ": no special_items.csv row " + d.itemId());
                if (row != null) {
                    expect(row[0].equals(d.name), d.id + ": the item name must match " + d.name);
                    expect(row[2].contains(landlordsector.data.Upgrades.FURNITURE_TAG), d.id + ": item tag");
                    expect("oddiszcommons.furniture.FurnitureItemPlugin".equals(row[12]), d.id + ": item plugin");
                    expect(row[15].trim().matches("\\d+"), d.id + ": item order must be a number");
                }
                expect(listed.contains(d.itemId()), d.id + ": not listed in oddisz_commons/furniture.csv");
            } else {
                expect(d.minCost > 0f && d.cost > 0f, d.id + ": an upgrade has a cost");
                expect(!(d.valueShare > 0f && d.effects.price != 1f), d.id + ": a flat value or a percent, not both");
            }
        }
        expect(foreign >= 40 && landlordsector.data.Upgrades.ownFurniture().size() == 21,
                "From Zero pieces with home effects: " + foreign + ", our own furniture: "
                        + landlordsector.data.Upgrades.ownFurniture().size());
        // Andrzej's names (0.5.0).
        expect("Better insulation".equals(landlordsector.data.Upgrades.get("insulation").name)
                && "Fire sprinkler system".equals(landlordsector.data.Upgrades.get("sprinklers").name),
                "upgrade names: Better insulation, Fire sprinkler system");
        expect(landlordsector.data.Upgrades.get("air_conditioned").minTier == 0, "shacks can get air conditioning");
        expect(landlordsector.data.Upgrades.get("lead_lined").effects.levels.get("radiation") < 0f,
                "Lead lining shields from radiation");
        expect(landlordsector.data.Upgrades.get("massage_chair").effects.decor < 0f
                && landlordsector.data.Upgrades.get("massage_chair").effects.happiness > 0f,
                "the massage chair trades decor for happiness");
        expect(landlordsector.data.Upgrades.get("air_conditioned").valueShare > 0f
                && landlordsector.data.Upgrades.get("new_plumbing").effects.price > 1f,
                "air conditioning adds a flat value, new plumbing a percent");
        // The seven traits that became renovations (0.4.0) keep their ids as upgrades.
        for (String id : new String[] {"heated_floors", "air_conditioned", "new_plumbing", "reinforced", "bars",
                "lead_lined", "pool"}) {
            expect(!landlordsector.data.HouseTraits.isTrait(id) && landlordsector.data.Upgrades.get(id) != null,
                    id + " is a renovation now");
        }
        // Levels: Heat -1 cools.
        landlordsector.data.Levels.Def heat = landlordsector.data.Levels.get("heat");
        expect(landlordsector.data.Levels.severity(heat, -1f) == -1f, "Heat -1 makes a home better");
        expect("Heat: Hot (1)".equals(landlordsector.data.Levels.label(heat, 1)), "levels read Heat: Hot (1)");
        landlordsector.data.Levels.Def rad = landlordsector.data.Levels.get("radiation");
        expect(landlordsector.data.Levels.fromPlace(rad, java.util.Set.of("irradiated"), 5, null) == 2
                && landlordsector.data.Levels.fromPlace(rad, java.util.Set.of("no_atmosphere"), 5, null) == 1,
                "irradiated worlds give Radiation 2, no atmosphere 1");
        // Environment.
        expect("S+".equals(landlordsector.data.Environment.letter(95f)) && "C".equals(landlordsector.data.Environment.letter(50f))
                && "F".equals(landlordsector.data.Environment.letter(5f)), "grades from S+ to F");
        for (landlordsector.data.Environment.Score sc : landlordsector.data.Environment.scores()) {
            expect("C".equals(landlordsector.data.Environment.letter(sc.base)), sc.id + ": no modifiers is C (Andrzej, 0.6.0)");
        }
        // Andrzej, 0.6.0: a plain world, a residential area and an Air filtration system is S; a good trait on top S+.
        float filtered = landlordsector.data.Environment.score("air").base
                + landlordsector.data.Upgrades.get("air_filtration").effects.env.get("air");
        expect("S".equals(landlordsector.data.Environment.letter(filtered))
                && "S+".equals(landlordsector.data.Environment.letter(filtered
                        + landlordsector.data.HouseTraits.get("fresh_air").env.get("air"))),
                "Air filtration alone is S, with Breezy S+");
        expect(landlordsector.data.Environment.overridesFor("commute", java.util.List.of("aotd_maglev")).get("aotd_maglev")
                >= 85f, "the AoTD Maglev lifts commutes to S+");
        // House flipping (0.6.0): worn price plus repairs stays under the price new, and the repaired home sells,
        // after the broker fee, for more than the worn price (before tariffs).
        Economy flip = TierTable.economy();
        for (float c = 0.3f; c <= 0.81f; c += 0.05f) {
            float worn = Pricing.value(1000f, c, false, flip.landValue);
            float repair = Pricing.repairCost(1000f, c, flip.repairFullCost) + 2 * 10f;
            expect(worn + repair < 1000f, "a worn home plus repairs costs less than new at condition " + c);
            expect(1000f * (1f - flip.brokerFee) > worn, "a repaired home sells for more than its worn price at " + c);
        }
        // Services.
        expect(landlordsector.data.Services.size() >= 6 && landlordsector.data.Services.get("screening") != null
                && landlordsector.data.Services.get("security_patrol").effects.security >= 20f,
                "services load: screening and a security patrol");
        for (landlordsector.data.Services.Def sv : landlordsector.data.Services.all()) {
            expect((sv.share > 0f && sv.share < 0.5f && sv.min >= 0f) || (sv.share == 0f && sv.min > 0f),
                    sv.id + ": a sane monthly price (a share of the rent, or 1.7.0 a flat price)");
            expect(sv.effects.price == 1f, sv.id + ": a service never changes the value");
            for (String e : sv.effects.events.keySet()) {
                expect(landlordsector.data.TenantEvents.get(e) != null, sv.id + " names unknown event " + e);
            }
        }
        // Tooltips (Andrzej, 0.6.0): a percent upgrade ends with its value line, a flat one has none.
        java.util.List<String[]> plumbing = landlordsector.ui.Tips.upgrade(landlordsector.data.Upgrades.get("new_plumbing"));
        expect(plumbing.get(plumbing.size() - 1)[0].equals("Multiplies base home value by 1.05x"),
                "the value line is last: " + plumbing.get(plumbing.size() - 1)[0]);
        for (String[] l : landlordsector.ui.Tips.upgrade(landlordsector.data.Upgrades.get("air_conditioned"))) {
            expect(!l[0].contains("value"), "no value line on a flat upgrade: " + l[0]);
        }
        expect(landlordsector.data.Upgrades.renovationCost(landlordsector.data.Upgrades.get("air_conditioned"), 20000f)
                == 1000f + 0.04f * 20000f, "an upgrade costs its flat fee plus its share of the value");
        landlordsector.data.Environment.Neighbor mining = landlordsector.data.Environment.of("mining",
                java.util.Set.of("mining", "industry", "industrial"));
        expect(mining.noise < 0f && mining.air < 0f && mining.price < 1f, "Mining next door is loud, dirty and cheap");
        landlordsector.data.Environment.Neighbor resort = landlordsector.data.Environment.of("aotd_resort_center",
                java.util.Set.of("tourism", "industry"));
        expect(resort.price >= 1.3f, "a Resort Center next door is the best location");
        expect(!landlordsector.data.Environment.pickable("orbitalstation", java.util.Set.of("station"))
                && landlordsector.data.Environment.pickable("mining", java.util.Set.of("mining")),
                "no home sits next to an orbital station");
        expect(landlordsector.data.Environment.colonyTags("patrolhq", java.util.Set.of("patrol")).contains("police")
                && landlordsector.data.Environment.colonyTags("BOGGLED_CHAMELEON", java.util.Set.of("structure"))
                        .contains("spying"), "the Patrol HQ is police, CHAMELEON is spying");
        // Health.
        float sick = landlordsector.data.Levels.sickBelow();
        expect(TenantRules.sickness(sick, sick) == 0f && TenantRules.sickness(0f, sick) == 1f, "sickness from 0 to 1");
        expect(TenantRules.sickWeight(true, 1f, 70f, sick) == 0f && TenantRules.sickWeight(true, 1f, 0f, sick) == 3f,
                "healthy tenants never fall sick, the sickest three times as often");
        expect(TenantRules.sickWeight(false, 2f, 0f, sick) == 2f && TenantRules.sickWeight(false, 2f, 80f, sick) == 1f,
                "sick tenants miss rent up to twice as often");
        expect(TenantRules.wornHealth(0.6f, 20f) == 0f && TenantRules.wornHealth(0f, 20f) == -20f,
                "a worn home costs health from 50% condition down");
        expect(TenantRules.treatmentChance(10f, 20f, false) > 0f && TenantRules.treatmentChance(10f, 20f, true) == 0f
                && TenantRules.treatmentChance(30f, 20f, false) == 0f, "only very sick, not loyal tenants leave for treatment");
        expect(TenantRules.healthWeight(false, 95f) < TenantRules.healthWeight(false, 30f)
                && TenantRules.healthWeight(true, 95f) > TenantRules.healthWeight(true, 30f),
                "high health makes bad health events rarer and good ones more common");
        expect(TenantRules.belowWeight(25f, 30f) == 0f && TenantRules.belowWeight(25f, 5f) > 0f,
                "dying of an illness only below its health line");
        // Events (0.5.0): house and tenant events are separate.
        int house = 0, tenant = 0;
        for (landlordsector.data.TenantEvents.Def e : landlordsector.data.TenantEvents.all()) {
            if (e.tenant) tenant++;
            else house++;
            if (e.addTrait != null) expect(landlordsector.data.HouseTraits.isTrait(e.addTrait), e.id + " adds unknown trait");
            if (e.removeTrait != null) expect(landlordsector.data.HouseTraits.isTrait(e.removeTrait), e.id + " removes unknown trait");
            if (e.addTenantTrait != null) expect(landlordsector.data.TenantTraits.get(e.addTenantTrait) != null, e.id + " adds unknown tenant trait");
            if (e.removeTenantTrait != null) expect(landlordsector.data.TenantTraits.get(e.removeTenantTrait) != null, e.id + " removes unknown tenant trait");
            expect(landlordsector.data.TenantEvents.hasKind(e.kind), e.id + ": unknown kind " + e.kind);
        }
        expect(house >= 12 && tenant >= 15, "house events and tenant events: " + house + " and " + tenant);
        for (String id : new String[] {"burglary", "small_fire", "graffiti"}) {
            expect(!landlordsector.data.TenantEvents.get(id).tenant, id + " is a house event");
        }
        for (String id : new String[] {"killed", "hospital", "child_born", "partner_moves_in", "pet_acquired", "mugged",
                "died_ill", "fell_sick"}) {
            expect(landlordsector.data.TenantEvents.get(id) != null && landlordsector.data.TenantEvents.get(id).tenant,
                    id + " is a tenant event");
        }
        expect(landlordsector.data.TenantEvents.get("died_ill").dies && landlordsector.data.TenantEvents.get("killed").dies,
                "tenants can die");
        expect(landlordsector.data.HouseTraits.get("graffiti").mark && landlordsector.data.HouseTraits.get("graffiti").decor < 0f
                && landlordsector.data.HouseTraits.get("graffiti").weight == 0f, "graffiti is a mark that lowers decor");
        expect(landlordsector.data.HouseTraits.get("clean").health > 0f && landlordsector.data.HouseTraits.get("dirty").health < 0f,
                "Clean homes are healthier, Dirty ones less");
    }

    /**
     * 1.15.0 (LLS-42): the achievements file for Achievements - Renewed. Every row reads a key Feats sets, ids are
     * unique and start with lls_, secret ones have no hint, chains point at rows that exist.
     */
    private static void checkFeats150(java.nio.file.Path csv) throws Exception {
        java.util.List<String> lines = java.nio.file.Files.readAllLines(csv, java.nio.charset.StandardCharsets.UTF_8);
        expect(!lines.isEmpty() && !lines.get(0).startsWith("\uFEFF"), "achievements.csv has a header and no BOM");
        java.util.List<String> head = csvRow(lines.get(0));
        int id = head.indexOf("id"), hint = head.indexOf("hint"), secret = head.indexOf("secret"),
                script = head.indexOf("script"), after = head.indexOf("after"), name = head.indexOf("name");
        java.util.Set<String> keys = new java.util.HashSet<>(java.util.Arrays.asList(Feats.KEYS));
        java.util.Set<String> ids = new java.util.HashSet<>();
        java.util.List<String> afters = new java.util.ArrayList<>();
        int rows = 0;
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isBlank()) continue;
            java.util.List<String> r = csvRow(lines.get(i));
            expect(r.size() == head.size(), "achievements.csv row " + i + " has every column");
            if (r.size() != head.size()) continue;
            rows++;
            String rid = r.get(id);
            expect(rid.startsWith("lls_") && ids.add(rid), "achievement id is unique and starts with lls_: " + rid);
            expect(!r.get(name).isBlank(), "achievement has a name: " + rid);
            String s = r.get(script);
            expect(s.startsWith("memory:" + Feats.PREFIX) && keys.contains(s.substring(("memory:" + Feats.PREFIX).length())),
                    "achievement reads a key Feats sets: " + rid + " " + s);
            if ("true".equals(r.get(secret))) expect(r.get(hint).isEmpty(), "a secret achievement has no hint: " + rid);
            if (!r.get(after).isEmpty()) afters.add(r.get(after));
        }
        expect(rows == 23, "23 landlord achievements: " + rows);
        for (String a : afters) expect(ids.contains(a), "an achievement's 'after' exists: " + a);
    }

    /** One CSV line with "quoted, fields". */
    private static java.util.List<String> csvRow(String line) {
        java.util.List<String> out = new java.util.ArrayList<>();
        StringBuilder b = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (q) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    b.append('"');
                    i++;
                } else if (c == '"') {
                    q = false;
                } else {
                    b.append(c);
                }
            } else if (c == '"') {
                q = true;
            } else if (c == ',') {
                out.add(b.toString());
                b.setLength(0);
            } else {
                b.append(c);
            }
        }
        out.add(b.toString());
        return out;
    }

    private static void expect(boolean ok, String what) {
        if (!ok) problems.add(what);
    }
}
