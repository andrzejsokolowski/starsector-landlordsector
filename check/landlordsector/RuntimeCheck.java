package landlordsector;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

import org.json.JSONObject;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.SoundPlayerAPI;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketImmigrationModifier;
import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.impl.campaign.population.PopulationComposition;
import com.fs.starfarer.api.impl.campaign.shared.SharedData;
import com.fs.starfarer.api.util.MutableValue;

/**
 * Drives the money loop on stand-in markets without the game: buying, rent, tariff, wear, condemning,
 * repairs, sales, reputation, hostility, lost colonies, NPC buyers on a player colony, the homeowner
 * bonuses through the OddiszCommons ledger, and a save round trip through XStream.
 */
public final class RuntimeCheck {

    private static final List<String> problems = new ArrayList<>();
    private static final Map<String, Object> persistent = new HashMap<>();
    /** 1.17.0: sector memory (Rule Book's $lls_rb_ keys, achievement keys). */
    private static final Map<String, Object> sectorMem = new HashMap<>();
    private static final Map<String, MarketAPI> markets = new HashMap<>();
    private static final Map<String, Float> repChanges = new HashMap<>();
    private static final Set<String> hostileFactions = new java.util.HashSet<>();
    private static final MutableValue credits = new MutableValue(50_000_000f);
    /** Credits are a float: at tens of millions one step is several credits. */
    private static final float CREDIT_EPS = 16f;
    /**
     * 1.7.0: the game's own clock, cycle 206 counted in milliseconds from 1970, so a negative number. The mod once
     * took timestamps above 0 for "set", and the old stand-in clock (1,000,000) hid that.
     */
    private static long now = new java.util.GregorianCalendar(206, 0, 1).getTimeInMillis();
    private static final long DAY = 86_400_000L;

    /** Fields of one stand-in market. */
    static final class FakeMarket {
        String id, name, factionId;
        int size;
        float stability, hazard;
        boolean habitable, mild, own;
        final MutableStat tariff = new MutableStat(0.3f);
        final com.fs.starfarer.api.combat.MutableStatWithTempMods stabilityStat = new com.fs.starfarer.api.combat.MutableStatWithTempMods(0f);
        final List<MarketImmigrationModifier> growth = new ArrayList<>();
        final List<Object> directory = new ArrayList<>();
        int agentsArrived;
        /** 0.4.0: market conditions, and the open market's special items by id. */
        final java.util.Set<String> conditions = new java.util.HashSet<>();
        final Map<String, Float> openStock = new HashMap<>();
        /** 0.5.0: buildings, id to tags. */
        final Map<String, java.util.Set<String>> industries = new java.util.LinkedHashMap<>();
        /** 1.2.2: the colony's administrator. */
        com.fs.starfarer.api.characters.PersonAPI admin;
        /** 2.2.0: goods the colony is short of (null: buildings report nothing). */
        List<String> deficits;
    }

    /** 0.4.0: special items in the player's cargo, by id. */
    private static final Map<String, Float> cargoSpecials = new HashMap<>();
    /** 1.2.0: the player's officers and administrators. */
    private static final List<com.fs.starfarer.api.characters.PersonAPI> officers = new ArrayList<>();
    private static final List<com.fs.starfarer.api.characters.AdminData> admins = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        installGlobals();
        RulesCheck.loadAll(args[0]);
        if (args.length > 1 && "balance".equals(args[1])) {
            Balance.run(args.length > 2 ? args[2] : null);
            return;
        }

        FakeMarket heg = new FakeMarket();
        heg.id = "fake_heg"; heg.name = "Fakeholm"; heg.factionId = "hegemony"; heg.size = 6;
        heg.stability = 7f; heg.hazard = 1f; heg.habitable = true;
        MarketAPI a = market(heg);
        FakeMarket col = new FakeMarket();
        col.id = "fake_colony"; col.name = "Homestead"; col.factionId = "player"; col.size = 5;
        col.stability = 5f; col.hazard = 1.25f; col.own = true;
        MarketAPI b = market(col);
        FakeMarket pir = new FakeMarket();
        pir.id = "kantas_den"; pir.name = "Kanta's Den"; pir.factionId = "pirates"; pir.size = 5;
        MarketAPI c = market(pir);

        expect(MarketRules.isEligible(a) && MarketRules.isEligible(b), "Hegemony and player markets sell homes");
        expect(MarketRules.isEligible(c), "pirate markets sell homes (0.7.2)");
        FakeMarket path = new FakeMarket();
        path.id = "fake_path"; path.name = "Fake Path"; path.factionId = "luddic_path"; path.size = 5;
        expect(!MarketRules.isEligible(market(path)), "Luddic Path markets do not sell homes");

        // Property agents: everyone eligible gets one when the dice always say yes, pirates too (0.7.2), the Path never.
        Random yes = new Random() {
            @Override
            public float nextFloat() {
                return 0f;
            }
        };
        Random no = new Random() {
            @Override
            public float nextFloat() {
                return 0.999f;
            }
        };
        Agents.update(yes, true);
        expect(heg.directory.size() == 1, "eligible markets get a property agent");
        expect(col.directory.isEmpty(), "your own colony gets no property agent: you build there (2.0.0)");
        expect(pir.directory.size() == 1, "pirate markets get a property agent (0.7.2)");
        expect(path.directory.isEmpty(), "Luddic Path markets get no property agent");
        Object agentPerson = heg.directory.isEmpty() ? null : heg.directory.get(0);
        now += 24 * 30 * DAY;
        Agents.update(no, false);
        expect(heg.directory.size() == 1 && heg.directory.get(0) == agentPerson, "an agent stays for good (0.3.2)");
        expect(col.directory.isEmpty() && Agents.hasAgent(a) && !Agents.hasAgent(b),
                "every eligible market keeps its agent, your colony has none (2.0.0)");

        MarketListings la = MarketRules.listings(a);
        expect(la.list().size() >= 7 && la.list().size() <= 13, "a size 6 market lists 7 to 13 homes (0.8.0), got "
                + la.list().size());
        java.util.Set<String> sizes = new java.util.HashSet<>();
        for (Listing l : la.list()) sizes.add(l.tierId);
        expect(sizes.size() == 6, "a size 6 market lists every home size, estates too (0.8.0): " + sizes);
        for (Listing l : la.list()) {
            Tier t = TierTable.get(l.tierId);
            expect(t != null && t.minSize <= 6, "listing tier fits the market size: " + l.tierId);
            expect(t != null && l.basePrice >= t.min && l.basePrice <= t.max, "base price inside the tier range");
            expect("station".equals(l.climateId), "a market with no planet is a station");
        }
        expect(MarketRules.listings(a) == la, "listings stay the same until the refresh");
        // 0.7.2: a market that grows lists one new home per size it grew, as far as the room allows.
        while (la.list().size() > 2) la.list().remove(la.list().size() - 1);
        heg.size = 8;
        expect(MarketRules.listings(a) == la && la.list().size() == 4 && la.size == 8,
                "a market that grew from 6 to 8 lists 2 more homes, got " + la.list().size());
        heg.size = 6;
        expect(MarketRules.listings(a).list().size() == 4, "a market that shrinks keeps its homes for sale");

        // Buy the cheapest on the Hegemony world: 1.12.3, the price includes half the 30 percent tariff, paid once.
        Listing cheap = la.list().get(0);
        float before = credits.get();
        float expected = MarketRules.listingWorth(a, cheap) * 1.15f;
        String result = Actions.buy(a, cheap);
        expect(result.startsWith("Bought"), "buying works: " + result);
        expect(Math.abs(before - credits.get() - expected) < CREDIT_EPS, "the buy price includes the tariff");
        expect(!la.list().contains(cheap), "a bought home leaves the listings");
        expect(Actions.buy(a, cheap).startsWith("That home"), "a home cannot be bought twice");
        Property home = Portfolio.get().properties().get(0);

        // On the player's colony: 2.0.0, nothing is listed (you build there). The colony home here comes the console's
        // way (MarketRules.make + Actions.own), so the checks below still have a rented home on a colony of yours.
        expect(MarketRules.listings(b).list().isEmpty(), "your own colony lists no homes for sale (2.0.0)");
        Listing own = MarketRules.make(b, TierTable.get("small_house"), null, false, new Random(5));
        Actions.own(b, own, MarketRules.listingWorth(b, own));
        Property colonyHome = Portfolio.get().properties().get(1);

        // 0.3.0: a new home starts empty and advertised, applicants turn up, screening shows every trait.
        expect(!home.isRented() && home.advertising && home.expectedRent() == 0f, "a new home starts empty and advertised");
        expect(cheap.traits != null && home.traits().equals(cheap.traits), "a home keeps the house traits of its listing");
        expect(cheap.name != null && cheap.name.equals(home.name) && home.displayName().startsWith(cheap.name),
                "a home keeps the name of its listing");
        Random days = new Random(11);
        for (int i = 0; i < 400 && home.applicants().isEmpty(); i++) {
            now += DAY;
            TenantDaily.runDay(days);
        }
        expect(!home.applicants().isEmpty(), "an advertised home gets applicants");
        Tenant applicant = home.applicants().get(0);
        for (Tenant ap : home.applicants()) {
            expect(TenantRules.fits(home.tier().index, home.setting(), ap.wealth), "applicants can pay for the home and would live in it");
        }
        expect(!applicant.screened && applicant.isShown(0) && !applicant.isShown(1), "applicants show one trait until screened");
        expect(applicant.traits().size() >= 2 && applicant.name != null && !applicant.name.isEmpty(), "applicants have a name and traits");
        // 2.6.0: screening is a service only, and it shows every trait of the applicants waiting and the next ones.
        expect(Actions.toggleService(home, landlordsector.data.Services.SCREENING).startsWith("Hired")
                && applicant.isShown(1), "the screening service shows every trait");
        Actions.toggleService(home, landlordsector.data.Services.SCREENING);
        expect(Actions.moveIn(home, applicant).contains(" moved into ") && home.isRented() && home.applicants().isEmpty(),
                "an applicant moves in");
        Tenant poor = Tenants.create("independent", b, 1f, true, "advert", days);
        poor.wealth = 1;
        if (colonyHome.tier().index >= 2) {
            expect(Actions.moveIn(colonyHome, poor).contains("won't move into") && !colonyHome.isRented(),
                    "a tenant who can't pay for a home does not move in");
        }
        Tenant fit = Tenants.create("independent", b, 1f, true, "advert", days);
        fit.wealth = colonyHome.tier().index + 1;
        Actions.moveIn(colonyHome, fit);
        expect(colonyHome.isRented(), "a tenant moves into the colony home");
        // Events: a fixed event changes the home and lands in its log.
        float before0 = home.condition;
        TenantDaily.apply(home, a, landlordsector.data.TenantEvents.get("smashed_window"));
        expect(home.condition < before0 && !home.log().isEmpty(), "a bad event damages the home and is logged");
        String entry = home.log().get(home.log().size() - 1);
        for (String l : home.log()) if (l.contains("smashed a window")) entry = l;
        expect(entry.startsWith("-") && entry.split("\t", -1).length == 5 && entry.contains("-Happiness -2|-Condition -1.5%"),
                "the log says what the event did: " + entry);
        TenantDaily.apply(home, a, landlordsector.data.TenantEvents.get("new_furniture"));
        expect(home.decorBonus > 0f, "a prosperous tenant's new furniture adds decor");
        TenantDaily.apply(home, a, landlordsector.data.TenantEvents.get("skipped_rent"));
        expect(home.rentCut == 1f, "a skipped payment takes this month's rent");
        home.condition = 1f;
        home.rentCut = 0f;

        // One month.
        MonthlyTick tick = new MonthlyTick();
        float paid = month(tick);
        float rentA = home.lastRent;
        expect(rentA > 0f, "rent is paid");
        expect(paid >= rentA + colonyHome.lastRent - 1f, "the income report carries the rent");
        expect(Math.abs(home.condition - (1f - 1f / 24f)) < 1e-3 || home.condition < 1f, "a month wears the home");
        expect(colonyHome.lastRent > 0f, "a colony home pays rent too");
        // 1.12.3 (LLS-37): rent pays no tariff anywhere, so the same home pays the same rent on any world.
        float plainA = Pricing.rent(home.fullValue(), home.tier().rentShare, 1f, 1f, Settings.rentMult());
        float plainC = Pricing.rent(colonyHome.fullValue(), colonyHome.tier().rentShare, 1f, 1f, Settings.rentMult());
        expect(Math.abs(Actions.normalRent(home) - plainA) < 0.01f * plainA + 1f,
                "rent on another faction's world pays no tariff");
        expect(Math.abs(Actions.normalRent(colonyHome) - plainC) < 0.01f * plainC + 1f,
                "rent on your own colony pays no tariff");

        // Greedy rent costs reputation with the Hegemony and pays more.
        Actions.setRent(home, RentSetting.GREEDY);
        repChanges.clear();
        month(tick);
        expect(home.lastRent > rentA * 1.3f, "greedy rent pays more");
        Float rep = repChanges.get("hegemony");
        expect(rep != null && rep < 0f, "greedy rent costs Hegemony reputation");
        expect(!repChanges.containsKey("player"), "own colonies never change reputation");

        PropertyStats greedy = home.stats();
        Actions.setRent(home, RentSetting.CHARITY);
        PropertyStats kind = home.stats();
        Actions.setRent(home, RentSetting.GREEDY);
        expect(kind.happiness > greedy.happiness, "tenants are happier on Charity than on Greedy");
        expect(greedy.comfort >= 0f && greedy.comfort <= 100f && greedy.security >= 0f && greedy.security <= 100f,
                "stats stay between 0 and 100");
        expect(greedy.grade.length() == 1 && greedy.gradeLines.size() >= 4
                && greedy.gradeLines.get(0)[0].startsWith("Market size"), "the location has a grade and its factors");
        expect("Station".equals(greedy.world), "a market with no planet reads as a station");

        // Hostility freezes rent and blocks the sale.
        hostileFactions.add("hegemony");
        month(tick);
        expect(home.lastRent == 0f && home.frozen, "rent is frozen while hostile");
        expect(Actions.cannotSell(home) != null, "no sale while hostile");
        hostileFactions.clear();

        // Run it down until condemned, then rebuild. 1.12.3: plain wear is 10% a cycle at most, so start it worn out.
        home.condition = Math.min(home.condition, 0.02f);
        for (int i = 0; i < 80 && !home.condemned; i++) month(tick);
        expect(home.condemned, "a worn-out greedy home is condemned in time");
        month(tick);
        expect(home.lastRent == 0f, "a condemned home pays nothing");
        // A Dirty home would add the cleaning to the rebuild: take the marks off first.
        home.traits().removeIf(id -> landlordsector.data.HouseTraits.get(id) != null
                && landlordsector.data.HouseTraits.get(id).mark);
        float full = home.fullValue();
        expect(Math.abs(home.value() - full * 0.2f) < 1f, "a condemned home is worth its land");
        before = credits.get();
        expect(Actions.repair(home).startsWith("Rebuilt"), "a condemned home can be rebuilt");
        expect(home.condition == 1f && !home.condemned, "rebuilt to new");
        expect(Math.abs(before - credits.get() - full * TierTable.economy().repairFullCost) < CREDIT_EPS,
                "a rebuild costs repairFullCost of the value (1.12.3: 10%)");
        expect(Actions.repair(home).startsWith("It needs no"), "a new home needs no repairs");

        // 2.0.0: no free money. Years go by and no NPC buys a home you never built; families arrive looking for one.
        for (int i = 0; i < 36; i++) month(tick);
        List<Float> npc = Portfolio.get().npcHomes().get(b.getId());
        expect(npc == null || npc.isEmpty(), "nobody buys homes on your colony that you never built (2.0.0)");
        expect(Builds.families(b) == Builds.familyTarget(b) && Builds.families(b) >= 9,
                "families fill up to the families wanted minus the homes lived in: " + Builds.families(b));
        // Homes NPC families own (from an older save) still pay property tax.
        Portfolio.get().npcHomes(b.getId()).add(100_000f);
        month(tick);
        expect(Math.abs(Portfolio.get().lastTax - 100_000f * TierTable.economy().propertyTax) < 1f,
                "NPC homes pay property tax: " + Portfolio.get().lastTax);

        // The homeowner stability goes through the ledger; housing sets growth (2.0.0).
        HomeownerScript.install();
        sectorScripts.get(0).advance(0.1f);
        MutableStat.StatMod mod = col.stabilityStat.getFlatStatMod("landlordsector_homeowners");
        expect(mod != null && mod.getValue() > 0f && mod.getValue() <= 1f, "homeowners add stability, at most 1");
        expect(col.growth.size() == 1, "your colony gets one growth modifier");
        PopulationComposition inc = new PopulationComposition();
        col.growth.get(0).modifyIncoming(b, inc);
        MutableStat.StatMod housing = inc.getWeight().getFlatStatMod("landlordsector_housing");
        expect(housing != null && Math.abs(housing.getValue() + 5f) < 0.01f,
                "9 families and no homes for sale on a size 5 colony: growth -5, got "
                        + (housing == null ? "none" : housing.getValue()));
        HomeownerScript.beforeSave();
        expect(col.stabilityStat.getFlatStatMod("landlordsector_homeowners") == null, "nothing is left in the save");

        // Headhunters: Rook Massey sits on Kanta's Den, hires, searches, delivers. The others' markets are not here.
        Finders.place(days);
        Finders.State rook = Portfolio.get().finders().get("hh_kantas_den");
        expect(rook != null && pir.id.equals(rook.marketId), "the Kanta's Den headhunter sits on Kanta's Den");
        expect(Portfolio.get().finders().size() == 1, "headhunters whose market is missing do not appear");
        expect(pir.directory.contains(rook.person) && pir.directory.size() == 2,
                "the headhunter is in Kanta's Den's comm directory, next to its property agent");
        expect(Finders.hire(rook) == null && rook.hired && !pir.directory.contains(rook.person),
                "hiring takes the finder out of the directory");
        expect(Finders.startSearch(rook) == null && rook.searching, "a search starts");
        int poolBefore = Portfolio.get().tenantPool().size();
        now += 11 * DAY;
        Finders.deliver(days);
        expect(Portfolio.get().tenantPool().size() == poolBefore + 3, "the Kanta's Den headhunter brings back 3 tenants"
                + " (2.7.0: half of 6, rounded up)");
        int hardy = 0;
        // Six tenants are too few to judge a perk: roll many with Rook's boost and without (0.5.0, more traits).
        Random hr = new Random(9);
        int boosted = 0, plainHardy = 0;
        Map<String, Float> rookBoost = landlordsector.data.FinderDefs.get("hh_kantas_den").traitBoost;
        for (int i = 0; i < 500; i++) {
            if (landlordsector.data.TenantTraits.roll("pirates", java.util.Set.of(), 1.2f, rookBoost, hr).contains("hardy")) boosted++;
            if (landlordsector.data.TenantTraits.roll("pirates", java.util.Set.of(), 1.2f, hr).contains("hardy")) plainHardy++;
        }
        expect(boosted > 3 * plainHardy && boosted > 125, "Rook Massey's tenants are far more often Hardy: " + boosted
                + " of 500, " + plainHardy + " without him");
        boolean allScreened = true;
        for (Tenant t : Portfolio.get().tenantPool()) allScreened &= t.screened && "pirates".equals(t.factionId);
        expect(allScreened, "finder tenants come screened, from the finder's faction");
        // 2.7.0: a "best" headhunter's tenants (Sephira, Byzantium) have the top wealth and no bad traits.
        String badId = null;
        for (landlordsector.data.TenantTraits.Def d : landlordsector.data.TenantTraits.all()) {
            if (Boolean.FALSE.equals(d.good) && !d.kidOnly && !d.teenOnly) badId = d.id;
        }
        Tenant bestOne = Tenants.create("pirates", null, 0f, true, "hh_sephira", hr, 0, java.util.Collections.emptyMap());
        if (badId != null) bestOne.traits().add(badId);
        bestOne.wealth = 1;
        Finders.best(bestOne);
        boolean noBad = true;
        for (String id : bestOne.traits()) {
            landlordsector.data.TenantTraits.Def d = landlordsector.data.TenantTraits.get(id);
            noBad &= d == null || !Boolean.FALSE.equals(d.good);
        }
        expect(bestOne.wealth == TenantRules.MAX_WEALTH && noBad, "the best tenants: wealth S, no bad traits");
        Finders.place(days);
        expect(!pir.directory.contains(rook.person), "a hired finder does not come back to the directory");

        // ---- 0.4.0 and 0.5.0: levels, environment, health, furniture, upgrades, events, old saves ----
        // Three years of Greedy rent wore the home down again: fix it up first.
        home.condition = 1f;
        home.condemned = false;
        // The home came from random listings: clear what it rolled, so these numbers are the same on every run.
        home.traits = new java.util.ArrayList<>();
        home.upgrades().clear();
        home.neighbor = landlordsector.data.Environment.NOTHING;
        heg.conditions.add("hot");
        heg.conditions.add("pollution");
        PropertyStats hot = home.stats();
        expect(hot.levels.get("heat") == 1, "a hot world gives Heat 1");
        expect(hot.env.get("air") < 60f, "pollution and station air make a poor Air grade: " + hot.env.get("air"));
        expect(hot.health < landlordsector.data.Levels.baseHealth(), "heat and bad air cost health");
        expect(hot.levelLines.get("heat").get(0)[0].endsWith("Heat +1"), "the heat tooltip names its source");
        expect(!hot.levels.containsKey("light") && !hot.levels.containsKey("noise"), "no Light or Noise levels (0.5.0)");

        // Furniture through the storage (0.5.0). 2.9.0: the shared storage of OddiszCommons, keyed by the item id.
        landlordsector.data.Upgrades.Def fans = landlordsector.data.Upgrades.get("fans");
        expect(Actions.cannotPlace(home, fans) != null, "no placing furniture you do not have");
        HomeFurniture.store("fans", 2);
        expect(oddiszcommons.furniture.Furniture.stored("lls_fans") == 2 && HomeFurniture.storage().get("fans") == 2,
                "home furniture is in the shared storage under its item id");
        oddiszcommons.furniture.Furniture.store("zz_other_piece", 1);
        expect(!HomeFurniture.storage().containsKey("zz_other_piece") && HomeFurniture.stored("other_piece") == 0,
                "another mod's piece without home effects is not home furniture");
        expect(oddiszcommons.furniture.Furniture.take("zz_other_piece") && !HomeFurniture.take("other_piece"),
                "the other mod's piece stays its own");
        expect(!HomeFurniture.describe("zz_other_piece", null, 0f), "the In a home tooltip skips a piece with no home effects");
        // 2.10.0: From Zero's pieces with home effects (upgrades.json "item" rows), keyed by their own item id.
        landlordsector.data.Upgrades.Def cot = landlordsector.data.Upgrades.byItem("fz_cot");
        expect(cot != null && "fz_cot".equals(cot.id) && "fz_cot".equals(cot.itemId()) && cot.foreign()
                && cot.effects.health > 0f, "From Zero's cot is home furniture under its own item id");
        expect(landlordsector.data.Upgrades.byItem("fz_cryo_bunk") == null, "the ship-only cryo bunk is not");
        oddiszcommons.furniture.Furniture.store("fz_cot", 1);
        expect(HomeFurniture.storage().get("fz_cot") == 1 && HomeFurniture.stored("fz_cot") == 1,
                "From Zero's cot shows in the home storage");
        for (int k = 0; k < 20; k++) {
            landlordsector.data.Upgrades.Def picked = FurnitureSources.pick(new Random(k));
            expect(picked == null || !picked.foreign(), "markets and loot never hold another mod's piece");
        }
        expect(Actions.place(home, fans).startsWith("Placed") && HomeFurniture.stored("fans") == 1,
                "placing takes one piece out of the storage");
        expect(home.stats().levels.get("heat") == 0, "fans take Heat 1 down to 0");
        expect(home.stats().health > hot.health, "a cooler home is healthier");
        expect("There is already one in this home.".equals(Actions.cannotPlace(home, fans)),
                "a home holds one of each piece");
        Installed placed = home.upgrades().get(home.upgrades().size() - 1);
        expect(Actions.takeBack(home, placed).startsWith("Took back") && HomeFurniture.stored("fans") == 2,
                "taking furniture back puts it in the storage");
        expect(home.stats().levels.get("heat") == 1, "without the fans the heat is back");
        // 2.10.0: a From Zero piece goes into a home and back like our own.
        float healthBefore = home.stats().health;
        expect(Actions.place(home, cot).startsWith("Placed") && home.hasFurniture("fz_cot")
                && oddiszcommons.furniture.Furniture.stored("fz_cot") == 0, "From Zero's cot goes into a home");
        expect(home.stats().health > healthBefore, "the cot's health counts in the home");
        Installed cotIn = home.upgrades().get(home.upgrades().size() - 1);
        expect(Actions.takeBack(home, cotIn).startsWith("Took back")
                && oddiszcommons.furniture.Furniture.stored("fz_cot") == 1, "taking it back returns From Zero's item");
        oddiszcommons.furniture.Furniture.take("fz_cot");
        // Without From Zero (or with an older one) a row whose item is missing goes; kept rows take the item's name.
        int kept = landlordsector.data.Upgrades.linkItems(item -> "fz_cot".equals(item) ? "Folding cot" : null);
        expect(kept == 1 && "Folding cot".equals(landlordsector.data.Upgrades.byItem("fz_cot").name)
                && landlordsector.data.Upgrades.byItem("fz_bonsai") == null
                && landlordsector.data.Upgrades.get("sofa") != null && landlordsector.data.Upgrades.ownFurniture().size() == 21,
                "only other mods' pieces that exist keep home effects, named as their items");

        // Upgrades: at once, no slots.
        landlordsector.data.Upgrades.Def alarm = landlordsector.data.Upgrades.get("alarm");
        float secBefore = home.stats().security;
        float valueBefore = home.fullValue();
        float c0 = credits.get();
        String built = Actions.build(home, alarm);
        expect(built.startsWith("Built"), "an upgrade is built at once: " + built);
        expect(c0 - credits.get() >= alarm.minCost - CREDIT_EPS, "an upgrade costs credits");
        expect(home.stats().security > secBefore, "the alarm raises security at once");
        expect(TenantDaily.featureMult(home.features(), "burglary") == 0.5f, "the alarm halves burglaries");
        expect(home.fullValue() > valueBefore && home.fullValue() < valueBefore + (c0 - credits.get()),
                "the alarm adds a flat part of its cost to the value");
        landlordsector.data.Upgrades.Def insulation = landlordsector.data.Upgrades.get("insulation");
        expect(Actions.cannotBuild(home, insulation) == null, "no upgrade slots: a second upgrade fits (0.5.0)");
        // 1.2.1 (Andrzej): heated floors stay on a merely hot world (a tenant who loves heat may want them); only a
        // very hot world hides them and takes them out of the value.
        landlordsector.data.Upgrades.Def floors = landlordsector.data.Upgrades.get("heated_floors");
        landlordsector.data.Upgrades.Def ac = landlordsector.data.Upgrades.get("air_conditioned");
        landlordsector.data.Upgrades.Def lead = landlordsector.data.Upgrades.get("lead_lined");
        expect(!PropertyStats.noUse(floors, home.market(), home.features(false)), "heated floors stay on a hot world");
        expect(PropertyStats.noUse(lead, home.market(), home.features(false)), "lead lining is hidden without radiation");
        heg.conditions.remove("hot");
        heg.conditions.add("very_hot");
        expect(PropertyStats.noUse(floors, home.market(), home.features(false)), "heated floors are hidden on a very hot world");
        expect(!PropertyStats.noUse(ac, home.market(), home.features(false)), "air conditioning helps a very hot home");
        expect(!PropertyStats.noUse(insulation, home.market(), home.features(false)),
                "insulation stays: it is quieter too");
        expect(Actions.cannotBuild(home, floors) != null, "heated floors can't be built on a very hot world");
        float withoutFloors = MarketRules.traitPrice(java.util.List.of(), home.market());
        expect(Math.abs(MarketRules.traitPrice(java.util.List.of("heated_floors"), home.market()) - withoutFloors) < 0.0001f,
                "heated floors add nothing to a very hot home's value");
        heg.conditions.remove("very_hot");
        heg.conditions.add("hot");
        java.util.Set<String> loverLikes = new java.util.HashSet<>(landlordsector.data.TenantTraits.get("heat_lover").likes);
        loverLikes.retainAll(floors.effects.tags);
        expect(!loverLikes.isEmpty(), "a tenant who loves heat likes heated floors");
        expect(Actions.remove(home, home.upgrades().get(0)).startsWith("Removed") && !home.has("alarm"),
                "an upgrade can be removed");
        // A one-time job fixes a bad trait at once.
        home.traits().add("damp");
        expect(Actions.build(home, landlordsector.data.Upgrades.get("mold_removal")).startsWith("Done: "),
                "mold removal is done in a Musty home");
        expect(!home.traits().contains("damp") && !home.has("mold_removal"), "mold removal removes Musty and leaves");
        // Saves from before 0.4.0: a renovation-trait moves to the upgrades.
        home.traits().add("pool");
        LandlordsectorModPlugin.upgradeTo040(Portfolio.get());
        expect(!home.traits().contains("pool") && home.has("pool") && home.features().contains("pool"),
                "an old Poolside trait becomes a built Pool");
        // Saves from 0.4: a renovation still being built is done, two of the same furniture leave one in storage.
        Installed building = new Installed("soundproofing", false, 15f);
        home.upgrades().add(building);
        home.upgrades().add(new Installed("sofa", true, 0f));
        home.upgrades().add(new Installed("sofa", true, 0f));
        int sofasStored = HomeFurniture.stored("sofa");
        LandlordsectorModPlugin.upgradeTo050(Portfolio.get(), new Random(3));
        expect(building.ready() && building.days == 0f, "an old renovation still being built is done on load");
        int sofas = 0;
        for (Installed i : home.upgrades()) if (i.furniture && "sofa".equals(i.id)) sofas++;
        expect(sofas == 1 && HomeFurniture.stored("sofa") == sofasStored + 1,
                "a second sofa in one home goes to the storage");
        expect(home.neighbor != null, "every home has a neighbour after loading");
        for (Installed i : new java.util.ArrayList<>(home.upgrades())) {
            if (i.furniture) Actions.takeBack(home, i);
        }

        // Environment: the building next door (0.5.0).
        heg.industries.put("population", java.util.Set.of("population"));
        heg.industries.put("mining", java.util.Set.of("mining", "industry", "industrial"));
        heg.industries.put("patrolhq", java.util.Set.of("patrol", "military"));
        heg.industries.put("orbitalstation", java.util.Set.of("station"));
        java.util.Set<String> rolled = new java.util.HashSet<>();
        Random nb = new Random(5);
        for (int i = 0; i < 400; i++) rolled.add(Surroundings.roll(a, nb));
        expect(rolled.contains("mining") && rolled.contains("population") && rolled.contains("none")
                && !rolled.contains("orbitalstation"), "homes sit next to buildings or nothing, never a station: " + rolled);
        // 1.0.1: never next to a building in orbit, or one that does nothing for a home.
        expect(!landlordsector.data.Environment.pickable("orbitalworks", java.util.Set.of("heavyindustry", "industry")),
                "no home sits next to the Orbital Works");
        expect(!landlordsector.data.Environment.pickable("aotd_terminus", java.util.Set.of("waystation", "structure")),
                "no home sits next to the Terminus");
        expect(!landlordsector.data.Environment.pickable("waystation", java.util.Set.of("waystation", "structure")),
                "no home sits next to a Waystation");
        expect(!landlordsector.data.Environment.pickable("IndEvo_dryDock", java.util.Set.of("structure", "unraidable")),
                "no home sits next to a building with no effect");
        expect(landlordsector.data.Environment.pickable("mining", java.util.Set.of("mining", "industry")),
                "homes still sit next to Mining");
        home.neighbor = "none";
        PropertyStats calm = home.stats();
        home.neighbor = "mining";
        PropertyStats mine = home.stats();
        expect(mine.env.get("noise") < calm.env.get("noise") && mine.env.get("air") < calm.env.get("air"),
                "a home next to Mining is louder and dirtier");
        expect(mine.marketMult < calm.marketMult && home.fullValue() > 0f, "Mining next door lowers the location");
        expect("mining nearby".equalsIgnoreCase(mine.nextTo) && "Mining".equals(mine.area),
                "the sheet names the area: " + mine.area);
        home.neighbor = "population";
        PropertyStats center = home.stats();
        expect(center.env.get("commute") > calm.env.get("commute"), "the city center shortens the commute");
        heg.industries.remove("population");
        expect("Residential".equals(home.stats().area), "a neighbour that is gone counts as a residential area");
        // The AoTD Maglev Central Hub lifts every commute on the colony to S+ (Andrzej, 0.6.0).
        heg.industries.put("aotd_maglev", java.util.Set.of("trainstation", "structure"));
        expect(home.stats().env.get("commute") >= 85f, "a Maglev makes every commute S+");
        heg.industries.remove("aotd_maglev");
        // A station home: its own rolled spot (1.0.1, 0 to 50) plus the station's 10, once the Maglev is gone.
        landlordsector.data.Environment.Score commute = landlordsector.data.Environment.score("commute");
        float spot = landlordsector.data.Environment.start(commute, home.id, null);
        expect(spot >= 0f && spot <= 50f, "a home's spot on the colony is 0 to 50: " + spot);
        expect(Math.abs(home.stats().env.get("commute") - (spot + 10f)) < 0.01f,
                "without the Maglev the station commute is back to its spot plus 10: " + home.stats().env.get("commute"));
        expect(spot == landlordsector.data.Environment.start(commute, home.id, null), "the same home rolls the same spot");
        landlordsector.data.Environment.Neighbor cc = landlordsector.data.Environment.of("population", null);
        expect(landlordsector.data.Environment.start(commute, home.id, cc) == 50f, "next to the city center the spot is 50");
        home.neighbor = "none";

        // Criminals like security, but hate the police on their colony (0.5.0).
        if (home.tenant != null) {
            Tenant tt = home.tenant;
            java.util.List<String> keep = new java.util.ArrayList<>(tt.traits());
            tt.traits().clear();
            tt.traits().add("shady");
            PropertyStats crook = home.stats();
            boolean hatesPolice = false;
            for (PropertyStats.Note n : crook.notes) hatesPolice |= n.text.contains("hates patrolhq on this colony");
            heg.industries.remove("patrolhq");
            PropertyStats free = home.stats();
            boolean still = false;
            for (PropertyStats.Note n : free.notes) still |= n.text.contains("hates");
            // Happiness can sit at 0 on this Greedy home, so the note is what is checked.
            expect(hatesPolice && crook.happiness <= free.happiness, "a criminal hates the Patrol HQ on the colony");
            expect(!still, "without police on the colony the criminal hates nothing here");

            // 1.15.2 (LLS-47): a liked feature counts once even when it carries two liked tags. Leafy has garden and
            // plants, a Gardener likes both; Seaside has view and water, Loves water likes both.
            java.util.List<String> keepHome = new java.util.ArrayList<>(home.traits());
            String[][] once = {{"gardener", "garden", "Leafy"}, {"water_lover", "ocean_view", "Seaside"}};
            for (String[] pair : once) {
                tt.traits().clear();
                tt.traits().add(pair[0]);
                home.traits().clear();
                home.traits().add(pair[1]);
                int likes = 0;
                for (PropertyStats.Note n : home.stats().notes) {
                    if (n.text.contains(": likes ")) likes++;
                }
                expect(likes == 1, landlordsector.data.TenantTraits.get(pair[0]).name + " in a " + pair[2] + " home likes it once, not per tag: "
                        + likes + " likes");
            }
            home.traits().clear();
            home.traits().addAll(keepHome);
            tt.traits().clear();
            tt.traits().addAll(keep);

            // Tenant events: health steers the health ones, a death empties the home.
            landlordsector.data.TenantEvents.Def died = landlordsector.data.TenantEvents.get("died_ill");
            expect(TenantDaily.tenantWeight(died, 1f, 80f, 50f) == 0f && TenantDaily.tenantWeight(died, 1f, 10f, 50f) > 0f,
                    "only the very sick die of an illness");
            landlordsector.data.TenantEvents.Def hospital = landlordsector.data.TenantEvents.get("hospital");
            expect(TenantDaily.tenantWeight(hospital, 1f, 95f, 50f) < TenantDaily.tenantWeight(hospital, 1f, 30f, 50f),
                    "healthy tenants go to the hospital less");
            tt.traits().remove("couple");
            TenantDaily.apply(home, a, landlordsector.data.TenantEvents.get("partner_moves_in"));
            expect(tt.has("couple"), "a partner moving in makes a couple");
            TenantDaily.apply(home, a, landlordsector.data.TenantEvents.get("child_born"));
            expect(tt.has("family"), "a baby makes a family");
            tt.traits().clear();
            tt.traits().addAll(keep);
        }
        // House events: graffiti lowers the decor until repairs clean it off.
        float decor0 = home.decor();
        TenantDaily.apply(home, a, landlordsector.data.TenantEvents.get("graffiti"));
        expect(home.traits().contains("graffiti") && home.decor() < decor0, "graffiti lowers the decor");
        home.condition = 1f;
        expect(home.repairCost() > 0f && Actions.repair(home).startsWith("Repaired") && !home.traits().contains("graffiti"),
                "repairs clean off graffiti");

        // Services (0.6.0): paid monthly, their effects count while hired, the cleaners take graffiti off.
        landlordsector.data.Services.Def patrol = landlordsector.data.Services.get("security_patrol");
        float secNoPatrol = home.stats().security;
        expect(Actions.toggleService(home, "security_patrol").startsWith("Hired") && home.hasService("security_patrol"),
                "a service can be hired");
        expect(home.stats().security > secNoPatrol, "a security patrol raises security");
        expect(Actions.servicePrice(home, patrol) >= patrol.min, "a service costs at least its minimum");
        float valueWithPatrol = home.fullValue(false);
        Actions.toggleService(home, "security_patrol");
        expect(!home.hasService("security_patrol") && Math.abs(home.fullValue(false) - valueWithPatrol) < 1f,
                "cancelled, and a service never changed the value");
        home.screeningService = true;
        LandlordsectorModPlugin.upgradeTo060(Portfolio.get());
        expect(!home.screeningService && home.services().contains("screening"), "the old screening flag becomes the service");
        Actions.toggleService(home, "screening");
        // 1.0.1: the Night watchman is gone; a home that hired it loses it on load.
        expect(landlordsector.data.Services.get("night_watch") == null, "no Night watchman service");
        home.services().add("night_watch");
        LandlordsectorModPlugin.upgradeTo101(Portfolio.get());
        expect(!home.services().contains("night_watch"), "an old save's Night watchman is cancelled on load");

        // Furniture in the shops.
        FurnitureSources.stock(a, days);
        float stocked = 0f;
        for (float v : heg.openStock.values()) stocked += v;
        expect(stocked <= landlordsector.data.Upgrades.shopMax(), "an open market stocks furniture: " + stocked);
        FurnitureSources.stock(a, days);
        float again = 0f;
        for (float v : heg.openStock.values()) again += v;
        expect(again == stocked, "the stock waits for the restock days");
        // 2.13.0: 0.8 pieces a restock on average, 2 before.
        Map<String, Float> stockBefore = new HashMap<>(heg.openStock);
        Long stockedAt = Portfolio.get().shopStocked().get(a.getId());
        float sum = 0f;
        Random many = new Random(7);
        for (int i = 0; i < 4000; i++) {
            heg.openStock.clear();
            Portfolio.get().shopStocked().remove(a.getId());
            FurnitureSources.stock(a, many);
            for (float v : heg.openStock.values()) sum += v;
        }
        expect(Math.abs(sum / 4000f - 0.8f) < 0.06f, "a market stocks 0.8 pieces on average: " + sum / 4000f);
        heg.openStock.clear();
        heg.openStock.putAll(stockBefore);
        Portfolio.get().shopStocked().put(a.getId(), stockedAt);
        // Fans back in for the save and the sale.
        Actions.place(home, fans);

        // A death empties the colony home and it advertises again.
        if (colonyHome.tenant != null) {
            TenantDaily.apply(colonyHome, b, landlordsector.data.TenantEvents.get("killed"));
            expect(colonyHome.tenant == null && colonyHome.advertising, "a tenant who dies leaves the home empty");
        }

        // Save round trip.
        com.thoughtworks.xstream.XStream x = new com.thoughtworks.xstream.XStream(new com.thoughtworks.xstream.io.xml.DomDriver());
        com.thoughtworks.xstream.XStream.setupDefaultSecurity(x);
        x.allowTypesByWildcard(new String[] {"landlordsector.**", "java.util.**", "java.lang.**"});
        // The stand-in agents are proxies, which cannot be saved; real ones are game objects.
        Map<String, Agents.Agent> agentsBefore = new HashMap<>(Portfolio.get().agents());
        Map<String, Finders.State> findersBefore = new HashMap<>(Portfolio.get().finders());
        Portfolio.get().agents().clear();
        Portfolio.get().finders().clear();
        String xml = x.toXML(Portfolio.get());
        Portfolio.get().agents().putAll(agentsBefore);
        Portfolio.get().finders().putAll(findersBefore);
        Portfolio back = (Portfolio) x.fromXML(xml);
        expect(back.properties().size() == 2 && back.properties().get(0).setting() == RentSetting.GREEDY,
                "the portfolio survives a save");
        expect((back.properties().get(0).tenant != null) == (home.tenant != null)
                && back.tenantPool().size() == Portfolio.get().tenantPool().size(), "tenants and the pool survive a save");
        // 2.9.0: the furniture storage is the shared map in the sector's persistent data, not in the portfolio.
        HomeFurniture.store("sofa", 1);
        Object storageBack = x.fromXML(x.toXML(persistent.get(oddiszcommons.furniture.Furniture.STORAGE_KEY)));
        Object sofasBack = storageBack instanceof Map ? ((Map<?, ?>) storageBack).get("lls_sofa") : null;
        expect(sofasBack instanceof Integer && (Integer) sofasBack == HomeFurniture.stored("sofa")
                && "none".equals(back.properties().get(0).neighbor), "the storage and neighbours survive a save");
        HomeFurniture.take("sofa");
        expect(back.properties().get(0).upgrades().size() == home.upgrades().size()
                && back.properties().get(0).has("pool"), "upgrades survive a save");

        // Sell.
        before = credits.get();
        float sale = home.saleValue(false);
        expect(home.saleValue(true) > sale, "a furnished sale pays for the furniture");
        int fansBefore = HomeFurniture.stored("fans");
        expect(Actions.sell(home).startsWith("Sold"), "selling works");
        expect(Math.abs(credits.get() - before - sale) < CREDIT_EPS, "the sale pays the sale value");
        expect(Math.abs(sale - home.value() * (1f - 0.05f)) < 1f, "sale minus the 5 percent fee, no tariff (1.12.3)");
        expect(HomeFurniture.stored("fans") == fansBefore + 1, "selling a home puts its furniture in storage");

        // A colony that is gone takes its homes with it.
        markets.remove(b.getId());
        month(tick);
        expect(Portfolio.get().properties().isEmpty(), "homes on a lost colony are gone");
        expect(!Portfolio.get().npcHomes().containsKey(b.getId()), "NPC homes of a lost colony are dropped");

        checkPictureMemory070();
        checkFamily120();
        checkManager161();
        checkRent2120();
        checkOneTime2120();
        checkChoices1120();
        checkMortgage1140();
        checkInvested1180();
        checkConstruction200();

        // 0.8.0: a world from worlds.json. Eochu Bres, size 6, has room for 23 homes, lists every size and prices
        // like the Tri-Tachyon capital; the same market under another id is the plain size 6 rule.
        FakeMarket ebf = new FakeMarket();
        ebf.id = "eochu_bres"; ebf.name = "Eochu Bres"; ebf.factionId = "tritachyon"; ebf.size = 6;
        ebf.stability = 7f; ebf.hazard = 1f; ebf.habitable = true;
        MarketAPI eb = market(ebf);
        FakeMarket plainF = new FakeMarket();
        plainF.id = "fake_plain6"; plainF.name = "Plain"; plainF.factionId = "tritachyon"; plainF.size = 6;
        plainF.stability = 7f; plainF.hazard = 1f; plainF.habitable = true;
        MarketAPI plain = market(plainF);
        expect(MarketRules.housingSlots(eb) == 23 && MarketRules.housingSlots(plain) == 13,
                "Eochu Bres has room for 23 homes, a plain size 6 world 13: " + MarketRules.housingSlots(eb));
        expect(Math.abs(MarketRules.mult(eb) / MarketRules.mult(plain) - 1.3f) < 0.01f, "Eochu Bres prices x1.3");
        MarketListings ebl = MarketRules.listings(eb);
        java.util.Set<String> ebSizes = new java.util.HashSet<>();
        for (Listing l : ebl.list()) ebSizes.add(l.tierId);
        expect(ebl.list().size() >= 12 && ebSizes.contains("estate"), "Eochu Bres lists 12+ homes with an estate: "
                + ebl.list().size() + " " + ebSizes);
        boolean named = false;
        for (String[] line : PropertyStats.of(ebl.list().get(0), eb).gradeLines) {
            named |= line[0] != null && line[0].startsWith("Tri-Tachyon capital");
        }
        expect(named, "the location tooltip names the Tri-Tachyon capital");

        checkRuleHooks1170(tick);

        if (!problems.isEmpty()) {
            for (String p : problems) System.err.println("FAIL: " + p);
            System.exit(1);
        }
        System.out.println("Landlordsector runtime verified: first month rent " + Math.round(rentA)
                + ", NPC homes " + (npc == null ? 0 : npc.size()) + ", save size " + xml.length() + " chars");
    }

    /**
     * 1.17.0 (RBR-37): Rule Book's Landlordsector rules. Without its keys every hook is neutral; with them rent,
     * repairs, renovations, events, applicants, traits, happiness, home value, interest, wear and the home limit move,
     * and a cheaper renovation adds less value, so buying, renovating and selling never makes money from nothing.
     */
    private static void checkRuleHooks1170(MonthlyTick tick) {
        sectorMem.keySet().removeIf(k -> k.startsWith(RuleHooks.PREFIX));
        expect(RuleHooks.rentMult() == 1f && RuleHooks.wearMult() == 1f && RuleHooks.repairMult() == 1f
                && RuleHooks.renovationMult() == 1f && RuleHooks.badEventMult() == 1f && RuleHooks.badTraitMult() == 1f
                && RuleHooks.applicantMult() == 1f && RuleHooks.interestMult() == 1f && RuleHooks.valueDrift() == 0f
                && !RuleHooks.onlyBadTraits() && !RuleHooks.applicantEveryDay() && RuleHooks.renovationPaid() == null
                && RuleHooks.happiness(42f) == 42f && RuleHooks.valueMin(0.7f) == 0.7f && RuleHooks.valueMax(1.4f) == 1.4f
                && RuleHooks.maxProperties(5) == 5 && RuleHooks.maxProperties(0) == 0,
                "every rule hook is neutral without Rule Book (1.17.0)");

        MarketAPI a = freshMarket("fake_rules_a");
        Listing l = MarketRules.listings(a).list().get(0);
        Actions.buy(a, l);
        Property p = homeAt(a.getId());
        expect(p != null, "a home to try the rules on");
        if (p == null) return;
        p.tenant = Tenants.create("hegemony", a, 1f, true, "advert", new Random(7));
        p.condition = 0.5f;

        float rent = p.expectedRent(), repair = p.repairCost(), rate = Mortgage.monthlyRate();
        sectorMem.put(RuleHooks.RENT, 0.1f);
        sectorMem.put(RuleHooks.REPAIR, 3f);
        sectorMem.put(RuleHooks.INTEREST, 0f);
        expect(rent > 0f && Math.abs(p.expectedRent() - rent * 0.1f) < 0.5f, "Rent Control's golden level: 90% less rent");
        expect(repair > 0f && Math.abs(p.repairCost() - repair * 3f) < 0.5f, "Price Gougers' golden level: repairs x3");
        expect(rate > 0f && Mortgage.monthlyRate() == 0f, "Low Rates' golden level: no interest");

        float bad = TenantRules.eventWeight(false, false, false, 1f, 1f, 50f, RentSetting.NORMAL, 0, 50f);
        float good = TenantRules.eventWeight(true, false, false, 1f, 1f, 50f, RentSetting.NORMAL, 0, 50f);
        float badTenant = TenantRules.tenantEventWeight(false, false, false, 1f, 1f, 50f, 50f);
        sectorMem.put(RuleHooks.BAD_EVENTS, 3f);
        expect(Math.abs(TenantRules.eventWeight(false, false, false, 1f, 1f, 50f, RentSetting.NORMAL, 0, 50f) - bad * 3f) < 1e-4f
                && TenantRules.eventWeight(true, false, false, 1f, 1f, 50f, RentSetting.NORMAL, 0, 50f) == good
                && Math.abs(TenantRules.tenantEventWeight(false, false, false, 1f, 1f, 50f, 50f) - badTenant * 3f) < 1e-4f,
                "Bad Omens' golden level: bad home and tenant events x3, good ones unchanged");
        sectorMem.put(RuleHooks.BAD_EVENTS, 0f);
        expect(TenantRules.eventWeight(false, false, false, 1f, 1f, 50f, RentSetting.NORMAL, 0, 50f) == 0f,
                "Good Neighbors' golden level: no bad events");

        float arrive = TenantRules.arrivalChance(1f, 50f, RentSetting.NORMAL);
        sectorMem.put(RuleHooks.APPLICANTS, 0f);
        expect(arrive > 0f && TenantRules.arrivalChance(1f, 50f, RentSetting.NORMAL) == 0f, "Empty Halls' golden level: no applicants");
        sectorMem.put(RuleHooks.APPLICANT_DAILY, true);
        expect(TenantRules.arrivalChance(1f, 50f, RentSetting.NORMAL) == 1f, "Waiting List's golden level: one every day");

        sectorMem.put(RuleHooks.ONLY_BAD_TRAITS, true);
        boolean onlyBad = true;
        Random tr = new Random(11);
        for (int i = 0; i < 30; i++) {
            for (String id : Tenants.create("hegemony", a, 1f, false, "advert", tr).traits) {
                landlordsector.data.TenantTraits.Def d = landlordsector.data.TenantTraits.get(id);
                onlyBad &= d != null && Boolean.FALSE.equals(d.good);
            }
        }
        expect(onlyBad, "Problem Tenants' golden level: new tenants have bad traits only");
        sectorMem.remove(RuleHooks.ONLY_BAD_TRAITS);
        sectorMem.put(RuleHooks.BAD_TRAITS, 0f);
        boolean noBad = true;
        for (int i = 0; i < 30; i++) {
            for (String id : Tenants.create("hegemony", a, 1f, false, "advert", tr).traits) {
                landlordsector.data.TenantTraits.Def d = landlordsector.data.TenantTraits.get(id);
                noBad &= d == null || !Boolean.FALSE.equals(d.good);
            }
        }
        expect(noBad, "Model Tenants' golden level: no bad traits");

        sectorMem.put(RuleHooks.HAPPINESS_MIN, 80f);
        sectorMem.put(RuleHooks.HAPPINESS_LABEL, "Happy Tenants");
        PropertyStats st = p.stats();
        boolean named = false;
        for (String[] line : st.happinessLines) named |= line[0] != null && line[0].startsWith("Happy Tenants");
        expect(st.happiness >= 80f && named, "Happy Tenants' golden level: happiness at least 80, named in the tooltip: "
                + st.happiness);
        sectorMem.remove(RuleHooks.HAPPINESS_MIN);
        sectorMem.put(RuleHooks.HAPPINESS_MAX, 30f);
        sectorMem.put(RuleHooks.HAPPINESS, -20f);
        expect(RuleHooks.happiness(90f) == 30f && RuleHooks.happiness(40f) == 20f && p.stats().happiness <= 30f,
                "Grumpy Tenants: -20 happiness, golden level never above 30");

        sectorMem.put(RuleHooks.HOMES_ADD, 2f);
        expect(RuleHooks.maxProperties(5) == 7 && RuleHooks.maxProperties(0) == 0, "Real Estate Empire III: 2 more homes");
        sectorMem.put(RuleHooks.HOMES_ADD, -10f);
        expect(RuleHooks.maxProperties(5) == 1, "Not a Landlord never goes below one home");
        sectorMem.put(RuleHooks.HOMES_CAP, 1f);
        expect(RuleHooks.maxProperties(0) == 1 && RuleHooks.maxProperties(5) == 1, "Not a Landlord's golden level: one home");
        sectorMem.put(RuleHooks.NO_HOME_LIMIT, true);
        expect(RuleHooks.maxProperties(5) == 0, "Real Estate Empire's golden level: no limit");

        // Renovations: 90% less, and the value they add follows the price paid.
        landlordsector.data.Upgrades.Def paint = landlordsector.data.Upgrades.get("fresh_paint");
        landlordsector.data.Upgrades.Def plumbing = landlordsector.data.Upgrades.get("new_plumbing");
        expect(paint != null && plumbing != null, "fresh_paint and new_plumbing exist");
        if (paint == null || plumbing == null) return;
        float fullCost = Actions.renovationCost(p, paint);
        float v0 = p.fullValue();
        p.upgrades().add(Installed.bought(paint.id));
        float fullGain = p.fullValue() - v0;
        p.upgrades().removeIf(i -> paint.id.equals(i.id));
        sectorMem.put(RuleHooks.RENOVATION, 0.1f);
        float cheap = Actions.renovationCost(p, paint);
        expect(Math.abs(cheap - fullCost * 0.1f) < 0.5f, "Flat-Pack Furniture's golden level: renovations 90% less");
        Installed bought = Installed.bought(paint.id);
        p.upgrades().add(bought);
        float cheapGain = p.fullValue() - v0;
        p.upgrades().removeIf(i -> paint.id.equals(i.id));
        expect(bought.paid != null && Math.abs(bought.paid - 0.1f) < 1e-4f && cheapGain < fullGain - 0.5f,
                "a renovation bought at 10% adds less value than at full price: " + cheapGain + " < " + fullGain);

        // 1.17.0 checked the no-tariff flip on your own colony here. 2.0.0: your colony lists nothing and its homes sell
        // only to its families, so that flip is gone; upgrades built with a home at 10% add 10% of their value.
        FakeMarket ownF = new FakeMarket();
        ownF.id = "fake_rules_own"; ownF.name = "Own"; ownF.factionId = "player"; ownF.size = 6;
        ownF.stability = 7f; ownF.hazard = 1f; ownF.habitable = true; ownF.own = true;
        MarketAPI own = market(ownF);
        expect(MarketRules.listings(own).list().isEmpty(), "your colony lists nothing to flip (2.0.0)");
        Order flat = new Order();
        flat.tierId = "house"; flat.cost = 1f; flat.companyId = "local"; flat.finish = "basic"; flat.salePrice = "fair";
        flat.neighbor = "none";
        flat.upgradePaid = RuleHooks.renovationPaid();
        for (landlordsector.data.Upgrades.Def d : landlordsector.data.Upgrades.of(landlordsector.data.Upgrades.Kind.RENOVATION)) {
            if (!d.homeOnly && !d.oneTime && d.needs.isEmpty() && d.valueShare > 0f) {
                flat.upgrades().add(d.id);
                break;
            }
        }
        Property cheapBuilt = Builds.finish(flat, own, new Random(8));
        expect(!cheapBuilt.upgrades().isEmpty() && cheapBuilt.upgrades().get(0).paid != null
                && Math.abs(cheapBuilt.upgrades().get(0).paid - 0.1f) < 1e-4f,
                "an upgrade built with a home at 10% counts 10% of its value");
        Portfolio.get().properties().remove(cheapBuilt);
        sectorMem.remove(RuleHooks.RENOVATION);

        // A month: no wear, value up 50% (Rising Prices pushed hard), up to twice the base.
        sectorMem.put(RuleHooks.WEAR, 0f);
        sectorMem.put(RuleHooks.VALUE_DRIFT, 0.5f);
        sectorMem.put(RuleHooks.VALUE_MAX, 2f);
        p.drift = 1f;
        float cond = p.condition;
        month(tick);
        expect(p.condition >= cond - 1e-4f, "Solid Foundations' golden level: no wear in a month");
        expect(p.drift > 1.4f && p.drift <= 2f, "Rising Prices: the value rises past the usual 140%, up to 200%: " + p.drift);

        sectorMem.keySet().removeIf(k -> k.startsWith(RuleHooks.PREFIX));
    }

    /**
     * 0.7.0: exterior pictures load when drawn, not at startup; beyond 12 the least recently drawn are unloaded,
     * but never one drawn in the last second (a screen showing many pictures keeps them all).
     */
    private static void checkPictureMemory070() throws Exception {
        org.json.JSONObject json = new org.json.JSONObject();
        org.json.JSONObject shack = new org.json.JSONObject();
        org.json.JSONArray all = new org.json.JSONArray();
        for (int i = 0; i < 15; i++) all.put("graphics/landlordsector/exteriors/test_" + i + ".jpg");
        shack.put("default", all);
        json.put("exteriors", new org.json.JSONObject().put("shack", shack));
        textureLoads.clear();
        textureUnloads.clear();
        landlordsector.Art.load(json);
        expect(textureLoads.isEmpty(), "pictures are not loaded at startup (0.7.0)");
        expect(landlordsector.Art.isKnown("graphics/landlordsector/exteriors/test_3.jpg"),
                "a listed picture is known before it is loaded");
        for (int i = 0; i < 14; i++) landlordsector.Art.use("graphics/landlordsector/exteriors/test_" + i + ".jpg");
        landlordsector.Art.use("graphics/landlordsector/exteriors/test_0.jpg");
        expect(textureLoads.size() == 14, "each picture loads once, found " + textureLoads.size());
        expect(textureUnloads.isEmpty(), "pictures drawn in the last second stay loaded");
        landlordsector.Art.use("graphics/x.png");
        expect(textureLoads.size() == 14, "a path not in art.json is left alone");
        Thread.sleep(1100L);
        landlordsector.Art.use("graphics/landlordsector/exteriors/test_14.jpg");
        expect(textureUnloads.size() == 3 && textureUnloads.contains("graphics/landlordsector/exteriors/test_1.jpg")
                && !textureUnloads.contains("graphics/landlordsector/exteriors/test_0.jpg"),
                "after a second the least recently drawn pictures above 12 are unloaded, found " + textureUnloads);
        checkRarePictures110();
    }

    /** 1.1.0 (Andrzej: "make them rarer"): the third picture shows on about rareChance of new homes, one per list. */
    private static void checkRarePictures110() throws Exception {
        String a = "graphics/landlordsector/exteriors/shack_terran.jpg";
        String b = "graphics/landlordsector/exteriors/shack_terran_2.jpg";
        String c = "graphics/landlordsector/exteriors/shack_terran_3.jpg";
        org.json.JSONObject json = new org.json.JSONObject();
        json.put("exteriors", new org.json.JSONObject().put("shack", new org.json.JSONObject()
                .put("default", new org.json.JSONArray().put("graphics/landlordsector/exteriors/shack.png"))
                .put("terran", new org.json.JSONArray().put(a).put(b))));
        json.put("rare", new org.json.JSONObject().put("shack", new org.json.JSONObject()
                .put("terran", new org.json.JSONArray().put(c))));
        json.put("rareChance", 0.15d);
        landlordsector.Art.load(json);
        expect(landlordsector.Art.isKnown(c), "a rare picture is known like the others");
        java.util.Random random = new java.util.Random(7);
        int rareCount = 0, n = 4000;
        for (int i = 0; i < n; i++) {
            if (c.equals(landlordsector.Art.pick("shack", landlordsector.PlanetType.TERRAN, random))) rareCount++;
        }
        float share = rareCount / (float) n;
        expect(share > 0.11f && share < 0.19f, "the rare picture shows on about 15% of homes, found " + share);
        int alone = 0;
        for (int i = 0; i < 2000; i++) {
            String p = landlordsector.Art.pick("shack", landlordsector.PlanetType.TERRAN, random,
                    java.util.Arrays.asList(c, a));
            if (c.equals(p)) alone++;
        }
        expect(alone == 0, "a list never shows the rare picture twice, found " + alone);
        String other = landlordsector.Art.pick("shack", landlordsector.PlanetType.DESERT, random,
                java.util.Collections.<String>emptyList());
        expect("graphics/landlordsector/exteriors/shack.png".equals(other), "a planet type with no pictures keeps the default");
        landlordsector.Art.load(new org.json.JSONObject());
    }

    /** Thirty days, the last economy tick, then the month-end payment like CoreScript. */
    private static float month(MonthlyTick tick) {
        now += 30 * DAY;
        tick.reportEconomyTick(9);
        MonthlyReport report = SharedData.getData().getCurrentReport();
        report.computeTotals();
        float total = report.getRoot().totalIncome - report.getRoot().totalUpkeep;
        credits.add(total);
        SharedData.getData().setCurrentReport(new MonthlyReport());
        return total;
    }

    private static void expect(boolean ok, String what) {
        if (!ok) problems.add(what);
    }

    // ---- Stand-ins ----

    private static final List<com.fs.starfarer.api.EveryFrameScript> sectorScripts = new ArrayList<>();
    private static final List<String> textureLoads = new ArrayList<>();
    private static final List<String> textureUnloads = new ArrayList<>();

    private static void installGlobals() {
        FactionAPI player = faction("player");
        CampaignClockAPI clock = mock(CampaignClockAPI.class, Map.of(
                "getTimestamp", a -> now,
                "getElapsedDaysSince", a -> (Long) a[0] == 0L ? Float.MAX_VALUE : (now - (Long) a[0]) / (float) DAY));
        MutableValue cr = credits;
        CargoAPI cargo = specialsCargo(cargoSpecials, Map.of("getCredits", a -> cr));
        com.fs.starfarer.api.campaign.FleetDataAPI fleetData = mock(com.fs.starfarer.api.campaign.FleetDataAPI.class,
                Map.of("getOfficersCopy", a -> {
                    List<com.fs.starfarer.api.characters.OfficerDataAPI> out = new ArrayList<>();
                    for (com.fs.starfarer.api.characters.PersonAPI p : officers) {
                        out.add(mock(com.fs.starfarer.api.characters.OfficerDataAPI.class, Map.of("getPerson", b -> p)));
                    }
                    return out;
                }, "removeOfficer", a -> officers.remove(a[0]), "addOfficer", a -> {
                    if (a[0] instanceof com.fs.starfarer.api.characters.PersonAPI) {
                        officers.add((com.fs.starfarer.api.characters.PersonAPI) a[0]);
                    }
                    return null;
                }));
        CampaignFleetAPI fleet = mock(CampaignFleetAPI.class, Map.of("getCargo", a -> cargo, "getFleetData", a -> fleetData));
        com.fs.starfarer.api.characters.PersonAPI me = familyPerson("Test Pilot",
                com.fs.starfarer.api.characters.FullName.Gender.MALE, 5);
        com.fs.starfarer.api.campaign.CharacterDataAPI chars = mock(com.fs.starfarer.api.campaign.CharacterDataAPI.class,
                Map.of("getAdmins", a -> new ArrayList<>(admins), "removeAdmin", a -> admins.removeIf(d -> d.getPerson() == a[0])));
        EconomyAPI economy = mock(EconomyAPI.class, Map.of(
                "getMarket", a -> markets.get((String) a[0]),
                "getMarketsCopy", a -> new ArrayList<>(markets.values())));
        CampaignUIAPI ui = mock(CampaignUIAPI.class, Map.of());
        com.fs.starfarer.api.campaign.rules.MemoryAPI sectorMemory = mock(com.fs.starfarer.api.campaign.rules.MemoryAPI.class,
                Map.of("contains", a -> sectorMem.containsKey(a[0]), "get", a -> sectorMem.get(a[0]),
                        "set", a -> sectorMem.put((String) a[0], a[1]), "unset", a -> sectorMem.remove(a[0]),
                        "getBoolean", a -> Boolean.TRUE.equals(sectorMem.get(a[0]))));
        Map<String, Function<Object[], Object>> sectorCalls = new HashMap<>(Map.of(
                "getPersistentData", a -> persistent,
                "getClock", a -> clock,
                "getEconomy", a -> economy,
                "getPlayerFleet", a -> fleet,
                "getPlayerFaction", a -> player,
                "getCampaignUI", a -> ui,
                "getFaction", a -> faction(String.valueOf(a[0])),
                "addTransientScript", a -> sectorScripts.add((com.fs.starfarer.api.EveryFrameScript) a[0]),
                "getPlayerPerson", a -> me,
                "getCharacterData", a -> chars));
        sectorCalls.put("getMemoryWithoutUpdate", a -> sectorMemory);
        SectorAPI sector = mock(SectorAPI.class, sectorCalls);
        // Made on first use: the item spec stand-in pulls in game classes that need the settings first.
        Object[] itemSpec = new Object[1];
        SettingsAPI settings = mock(SettingsAPI.class, Map.of(
                "getSpecialItemSpec", a -> {
                    if (itemSpec[0] == null) {
                        itemSpec[0] = mock(com.fs.starfarer.api.campaign.SpecialItemSpecAPI.class,
                                Map.of("getBasePrice", b -> 1000f));
                    }
                    return itemSpec[0];
                },
                "getFloat", a -> "economyIterPerMonth".equals(a[0]) ? 10f : 0f,
                "getSpriteName", a -> "graphics/x.png",
                "loadTexture", a -> textureLoads.add((String) a[0]),
                "unloadTexture", a -> textureUnloads.add((String) a[0]),
                "getString", a -> "graphics/fonts/insignia15LTaa.fnt"));
        Global.setSettings(settings);
        Global.setSector(sector);
        Global.setSoundPlayer(mock(SoundPlayerAPI.class, Map.of()));
    }

    private static FactionAPI faction(String id) {
        return mock(FactionAPI.class, Map.of(
                "getId", a -> id,
                "getDisplayName", a -> id,
                "isHostileTo", a -> !"player".equals(id) && hostileFactions.contains(id)
                        && "player".equals(String.valueOf(a[0])),
                "adjustRelationship", a -> {
                    repChanges.merge((String) a[0], (Float) a[1], Float::sum);
                    return null;
                },
                "createRandomPerson", a -> person()));
    }

    private static com.fs.starfarer.api.characters.PersonAPI person() {
        Map<String, Object> mem = new HashMap<>();
        Object[] market = new Object[1];
        com.fs.starfarer.api.campaign.rules.MemoryAPI memory = mock(com.fs.starfarer.api.campaign.rules.MemoryAPI.class,
                Map.of("set", a -> mem.put((String) a[0], a[1]), "getBoolean", a -> Boolean.TRUE.equals(mem.get(a[0]))));
        return mock(com.fs.starfarer.api.characters.PersonAPI.class, Map.of(
                "getMemoryWithoutUpdate", a -> memory,
                "setMarket", a -> market[0] = a[0],
                "getMarket", a -> market[0]));
    }

    /** 1.2.0: an officer, administrator or the player: name, gender, level, a relationship and a memory. */
    private static com.fs.starfarer.api.characters.PersonAPI familyPerson(String name,
            com.fs.starfarer.api.characters.FullName.Gender gender, int level) {
        Map<String, Object> mem = new HashMap<>();
        float[] rel = new float[1];
        Object[] market = new Object[1];
        String[] parts = name.split(" ", 2);
        com.fs.starfarer.api.characters.FullName full = new com.fs.starfarer.api.characters.FullName(parts[0],
                parts.length > 1 ? parts[1] : "", gender);
        com.fs.starfarer.api.campaign.rules.MemoryAPI memory = mock(com.fs.starfarer.api.campaign.rules.MemoryAPI.class,
                Map.of("set", a -> mem.put((String) a[0], a[1]), "get", a -> mem.get(a[0]),
                        "getBoolean", a -> Boolean.TRUE.equals(mem.get(a[0])), "unset", a -> mem.remove(a[0]),
                        "contains", a -> mem.containsKey(a[0])));
        com.fs.starfarer.api.characters.RelationshipAPI relApi = mock(com.fs.starfarer.api.characters.RelationshipAPI.class,
                Map.of("getRel", a -> rel[0], "setRel", a -> rel[0] = (Float) a[0]));
        com.fs.starfarer.api.characters.MutableCharacterStatsAPI stats = mock(
                com.fs.starfarer.api.characters.MutableCharacterStatsAPI.class, Map.of("getLevel", a -> level));
        Map<String, Function<Object[], Object>> h = new HashMap<>();
        h.put("getMemoryWithoutUpdate", a -> memory);
        h.put("getRelToPlayer", a -> relApi);
        h.put("getStats", a -> stats);
        h.put("getGender", a -> gender);
        h.put("getName", a -> full);
        h.put("getNameString", a -> name);
        h.put("getId", a -> "Sophia Anderson".equals(name) ? "aotd_sophia" : "person_" + name.replace(' ', '_'));
        h.put("setMarket", a -> market[0] = a[0]);
        h.put("getMarket", a -> market[0]);
        return mock(com.fs.starfarer.api.characters.PersonAPI.class, h);
    }

    /**
     * 1.2.0 family (LLS-5): your own home, moving in with an officer of the opposite sex at +70, no rent, the visit
     * penalty, marriage and the spouse's tariff, a child 30 days after a lucky try, divorce for half the sale with
     * the kids and alimony, alimony ending when the kid grows up, the 2% who are cheating, and a grown worker's pay.
     */
    /** 1.7.0: the tenant manager service waits for a clean applicant, moves them in and advertises. */
    private static void checkManager161() {
        FakeMarket fm0 = new FakeMarket();
        fm0.id = "fake_manager"; fm0.name = "Agency"; fm0.factionId = "hegemony"; fm0.size = 6;
        fm0.stability = 7f; fm0.hazard = 1f; fm0.habitable = true;
        MarketAPI mm = market(fm0);
        Listing l = MarketRules.listings(mm).list().get(0);
        Actions.buy(mm, l);
        Property p = null;
        for (Property q : Portfolio.get().properties()) if ("fake_manager".equals(q.marketId)) p = q;
        expect(p != null, "a home on the manager test market");
        if (p == null) return;
        expect(Actions.toggleService(p, Manager.ID).startsWith("Hired") && Manager.manages(p), "the manager is hired");
        landlordsector.data.Services.Def sd = landlordsector.data.Services.get(Manager.ID);
        expect(sd != null && Math.abs(Actions.servicePrice(p, sd) - 5000f) < 1f, "the manager costs 5,000 a month");
        String badId = null;
        for (landlordsector.data.TenantTraits.Def d : landlordsector.data.TenantTraits.all()) {
            if (Boolean.FALSE.equals(d.good) && d.homeShift == 0 && badId == null) badId = d.id;
        }
        Random r = new Random(4);
        Tenant bad = Tenants.create("independent", mm, 1f, true, "advert", r);
        bad.traits().clear();
        bad.traits().add(badId);
        bad.wealth = p.tier().index + 1;
        bad.since = now;
        p.applicants().clear();
        p.applicants().add(bad);
        Manager.day(p);
        // 2.6.0: homes always advertise, so the manager only checks and picks.
        expect(p.tenant == null && bad.screened, "the manager checks and waits");
        Tenant good = Tenants.create("independent", mm, 1f, true, "advert", r);
        good.traits().clear();
        good.wealth = p.tier().index + 1;
        good.since = now;
        p.applicants().add(good);
        Manager.day(p);
        expect(p.tenant == good && !p.advertising, "the manager moves in the applicant with no bad traits");
        p.tenant = null;
        p.applicants().clear();
        bad.since = now - 6 * DAY;
        p.applicants().add(bad);
        Manager.day(p);
        expect(p.tenant == bad, "after 5 days the manager takes the best applicant there is");
        Actions.setRent(p, RentSetting.NORMAL);
        float h = p.stats().happiness;
        Manager.day(p);
        RentSetting want = h < Manager.UNHAPPY ? RentSetting.LOW
                : (h >= Manager.HAPPY && TenantRules.canAfford(p.tier().index, RentSetting.HIGH, bad.wealth)
                        ? RentSetting.HIGH : RentSetting.NORMAL);
        expect(p.setting() == want, "the manager sets the rent by happiness " + h + ": " + p.setting());
        Actions.setRent(p, RentSetting.CHARITY);
        Manager.day(p);
        expect(p.setting() == RentSetting.CHARITY, "the manager leaves Charity rent alone");
        Actions.sell(p);
    }



    /**
     * 1.12.0 (LLS-35, Andrzej: "do the balance run"): 10 game years over the real code with 5, 20 and 50 homes on
     * stand-in markets. The player is passive: takes the first applicant who fits, keeps Normal rent,
     * lets every question take its default answer and repairs at 60% condition. Run with
     * {@code ./gradlew balanceRun}; prints a report and writes JSON when given a path.
     */
    static final class Balance {
        static final String[][] WORLDS = {
            // id, faction, size, stability, hazard, habitable, mild, own
            {"core", "hegemony", "6", "7", "1.0", "1", "0", "0"},
            {"rich", "tritachyon", "7", "8", "1.25", "1", "0", "0"},
            {"frontier", "independent", "5", "5", "1.5", "1", "0", "0"},
            {"den", "pirates", "5", "3", "1.5", "0", "0", "0"},
            {"colony", "player", "6", "6", "1.25", "1", "0", "1"},
            {"pilgrim", "luddic_church", "5", "6", "1.0", "1", "1", "0"},
            {"diktat", "sindrian_diktat", "6", "7", "1.5", "0", "0", "0"},
        };

        static final class HomeStat {
            Property p;
            String world;
            float repairs, fees;
            int vacantDays, houseEvents, tenantEvents, questions, tenants, leftOrDied;
            float happySum;
            int happyDays, unhappyDays;
            /** Condition gained from tenants' good events, lost to bad events, lost to monthly wear. */
            float fixedByTenant, eventDamage, wear;
            final List<String> why = new ArrayList<>();
        }

        /**
         * Andrzej (2026-11-17): "assume 5 homes default, not 50" (the default limit). 40 campaigns of 5 homes, each home
         * a random size on a random world, 10 years each.
         */
        static void run(String jsonPath) throws Exception {
            StringBuilder json = new StringBuilder("{\"runs\":[");
            for (int i = 0; i < 40; i++) {
                if (i > 0) json.append(',');
                json.append(scenario(5, 5000 + i));
            }
            json.append("]}");
            if (jsonPath != null) {
                java.nio.file.Files.write(java.nio.file.Paths.get(jsonPath), json.toString().getBytes("UTF-8"));
            }
            System.out.println("Balance run written" + (jsonPath != null ? " to " + jsonPath : ""));
        }

        static String esc(String t) {
            return t.replace("\\", "\\\\").replace("\"", "\\\"").replace("\t", " ");
        }

        static String scenario(int n, long seed) throws Exception {
            persistent.clear();
            markets.clear();
            now = new java.util.GregorianCalendar(206, 0, 1).getTimeInMillis();
            Random r = new Random(seed);
            // Unlimited credits: the run measures money in and out, not whether the player can pay.
            credits.set(2e8f);
            List<MarketAPI> ms = new ArrayList<>();
            Map<String, String> worldOf = new HashMap<>();
            for (String[] w : WORLDS) {
                FakeMarket f = new FakeMarket();
                f.id = "bal_" + w[0]; f.name = w[0]; f.factionId = w[1]; f.size = Integer.parseInt(w[2]);
                f.stability = Float.parseFloat(w[3]); f.hazard = Float.parseFloat(w[4]);
                f.habitable = "1".equals(w[5]); f.mild = "1".equals(w[6]); f.own = "1".equals(w[7]);
                MarketAPI m = market(f);
                ms.add(m);
                worldOf.put(f.id, w[0]);
            }
            // Buy n homes: tiers in turn, each on the next world that has room and is big enough.
            List<Tier> tiers = TierTable.all();
            List<HomeStat> homes = new ArrayList<>();
            float spent = 0f;
            for (int i = 0; i < n; i++) {
                Tier t = tiers.get(r.nextInt(tiers.size()));
                int start = r.nextInt(ms.size());
                for (int tries = 0; tries < ms.size(); tries++) {
                    MarketAPI m = ms.get((start + tries) % ms.size());
                    if (m.getSize() < t.minSize) continue;
                    if (Portfolio.get().countAt(m.getId()) >= MarketRules.housingSlots(m)) continue;
                    Listing l = MarketRules.make(m, t, MarketRules.listings(m), false, r);
                    float price = MarketRules.buyPrice(m, l);
                    credits.subtract(price);
                    spent += price;
                    HomeStat h = new HomeStat();
                    h.p = Actions.own(m, l, price);
                    h.world = worldOf.get(m.getId());
                    homes.add(h);
                    break;
                }
            }
            MonthlyTick tick = new MonthlyTick();
            float[] yearIncome = new float[10];
            float[] yearRepairs = new float[10];
            long t0 = System.nanoTime();
            int days = 0;
            for (int month = 0; month < 120; month++) {
                for (int d = 0; d < 30; d++) {
                    // month() adds the 30th day itself.
                    if (d < 29) now += DAY;
                    Map<Property, long[]> before = new HashMap<>();
                    Map<Property, String> lastLog = new HashMap<>();
                    Map<Property, Float> cond = new HashMap<>();
                    for (HomeStat h : homes) {
                        before.put(h.p, new long[] {h.p.lastEventAt, h.p.lastTenantEventAt,
                                h.p.decision == null ? 0 : 1, h.p.tenant == null ? 0 : h.p.tenant.id.hashCode()});
                        List<String> lg = h.p.log();
                        lastLog.put(h.p, lg.isEmpty() ? null : lg.get(lg.size() - 1));
                        cond.put(h.p, h.p.condition);
                    }
                    TenantDaily.runDay(r);
                    for (HomeStat h : homes) {
                        float dc = h.p.condition - cond.get(h.p);
                        if (dc > 0f) h.fixedByTenant += dc;
                        else h.eventDamage -= dc;
                    }
                    days++;
                    for (HomeStat h : homes) {
                        if (!Portfolio.get().properties().contains(h.p)) continue;
                        long[] b = before.get(h.p);
                        if (h.p.lastEventAt != b[0]) h.houseEvents++;
                        if (h.p.lastTenantEventAt != b[1]) h.tenantEvents++;
                        if (h.p.decision != null && b[2] == 0) h.questions++;
                        if (b[3] != 0 && (h.p.tenant == null || h.p.tenant.id.hashCode() != b[3])) {
                            h.leftOrDied++;
                            List<String> lg = h.p.log();
                            String prev = lastLog.get(h.p);
                            int from = prev == null ? 0 : lg.lastIndexOf(prev) + 1;
                            StringBuilder w = new StringBuilder();
                            for (int k = Math.max(0, from); k < lg.size(); k++) {
                                String[] parts = lg.get(k).split("\t", 4);
                                w.append(parts.length == 4 ? parts[2] + parts[3] : lg.get(k)).append(" | ");
                            }
                            h.why.add(w.toString());
                        }
                        if (h.p.tenant == null) {
                            h.vacantDays++;
                            if (!h.p.applicants().isEmpty()) {
                                for (Tenant a : new ArrayList<>(h.p.applicants())) {
                                    if (Actions.refusal(h.p, a) == null && Actions.moveIn(h.p, a, false) == null) {
                                        h.tenants++;
                                        break;
                                    }
                                }
                            }
                        } else {
                            float hp = h.p.stats().happiness;
                            h.happySum += hp;
                            h.happyDays++;
                            if (hp < TenantRules.MOVE_OUT_BELOW) h.unhappyDays++;
                        }
                        if (h.p.condition < 0.6f || h.p.condemned) {
                            cond.put(h.p, h.p.condition);
                            float cost = h.p.repairCost();
                            if (!Actions.repair(h.p).startsWith("Re")) cost = 0f;
                            h.repairs += cost;
                            yearRepairs[month / 12] += cost;
                        }
                    }
                }
                Map<Property, Float> c0 = new HashMap<>();
                for (HomeStat h : homes) c0.put(h.p, h.p.condition);
                month(tick);
                for (HomeStat h : homes) {
                    yearIncome[month / 12] += h.p.lastRent;
                    h.wear += Math.max(0f, c0.get(h.p) - h.p.condition);
                }
            }
            double msPerDay = (System.nanoTime() - t0) / 1e6 / days;

            // Save size, as the runtime check measures it.
            com.thoughtworks.xstream.XStream x = new com.thoughtworks.xstream.XStream(new com.thoughtworks.xstream.io.xml.DomDriver());
            com.thoughtworks.xstream.XStream.setupDefaultSecurity(x);
            x.allowTypesByWildcard(new String[] {"landlordsector.**", "java.util.**", "java.lang.**"});
            Portfolio.get().agents().clear();
            Portfolio.get().finders().clear();
            for (Property pr : Portfolio.get().properties()) {
                if (pr.decision != null) pr.decision.intel = null;
            }
            int saveChars = x.toXML(Portfolio.get()).length();

            StringBuilder out = new StringBuilder();
            out.append("{\"homes\":").append(n).append(",\"spent\":").append(Math.round(spent))
                    .append(",\"msPerDay\":").append(String.format(java.util.Locale.ROOT, "%.3f", msPerDay))
                    .append(",\"saveChars\":").append(saveChars).append(",\"years\":[");
            for (int y = 0; y < 10; y++) {
                if (y > 0) out.append(',');
                out.append("{\"income\":").append(Math.round(yearIncome[y])).append(",\"repairs\":")
                        .append(Math.round(yearRepairs[y])).append('}');
            }
            out.append("],\"list\":[");
            System.out.println("== " + n + " homes: spent " + Math.round(spent) + ", " + String.format("%.2f", msPerDay)
                    + " ms a day, save " + saveChars + " chars");
            for (int i = 0; i < homes.size(); i++) {
                HomeStat h = homes.get(i);
                Property pr = h.p;
                boolean sold = !Portfolio.get().properties().contains(pr);
                float end = sold ? 0f : pr.saleValue(false);
                if (i > 0) out.append(',');
                out.append(String.format(java.util.Locale.ROOT,
                        "{\"tier\":\"%s\",\"world\":\"%s\",\"price\":%d,\"rent\":%d,\"repairs\":%d,\"end\":%d,"
                                + "\"vacantDays\":%d,\"houseEvents\":%d,\"tenantEvents\":%d,\"questions\":%d,"
                                + "\"tenants\":%d,\"left\":%d,\"happy\":%.1f,\"unhappyDays\":%d,\"fixed\":%.3f,"
                                + "\"damage\":%.3f,\"wear\":%.3f,\"value\":%d,\"sold\":%s,\"why\":[%s]}",
                        pr.tier().id, h.world, Math.round(pr.paidPrice), Math.round(pr.totalRent), Math.round(h.repairs),
                        Math.round(end), h.vacantDays, h.houseEvents, h.tenantEvents, h.questions, h.tenants,
                        h.leftOrDied, h.happyDays > 0 ? h.happySum / h.happyDays : 0f, h.unhappyDays, h.fixedByTenant,
                        h.eventDamage, h.wear, Math.round(pr.fullValue()), sold,
                        String.join(",", h.why.stream().map(w -> "\"" + esc(w) + "\"").toArray(String[]::new))));
                System.out.println(String.format(java.util.Locale.ROOT,
                        "%-12s %-9s price %9d rent %9d repairs %8d end %9d vacant %4d ev %3d/%3d q %2d tenants %2d happy %.0f%s",
                        pr.tier().id, h.world, Math.round(pr.paidPrice), Math.round(pr.totalRent), Math.round(h.repairs),
                        Math.round(end), h.vacantDays, h.houseEvents, h.tenantEvents, h.questions, h.tenants,
                        h.happyDays > 0 ? h.happySum / h.happyDays : 0f, sold ? " SOLD" : ""));
            }
            out.append("]}");
            return out.toString();
        }
    }

    /** A home with a tenant on a fresh market, for the 1.12.0 checks. */
    private static Property rentedHome(String id, Random r) {
        FakeMarket fm = new FakeMarket();
        fm.id = id; fm.name = id; fm.factionId = "hegemony"; fm.size = 6;
        fm.stability = 7f; fm.hazard = 1f; fm.habitable = true;
        MarketAPI mm = market(fm);
        Listing l = MarketRules.listings(mm).list().get(0);
        Actions.buy(mm, l);
        Property p = null;
        for (Property q : Portfolio.get().properties()) if (id.equals(q.marketId)) p = q;
        if (p == null) return null;
        Tenant t = Tenants.create("independent", mm, 1f, true, "advert", r);
        t.traits().clear();
        t.wealth = Math.min(TenantRules.MAX_WEALTH, p.tier().index + 2);
        Actions.moveIn(p, t);
        return p;
    }

    /** A fresh market and its first listing, for the 1.14.0 mortgage check. */
    private static MarketAPI freshMarket(String id) {
        FakeMarket fm = new FakeMarket();
        fm.id = id; fm.name = id; fm.factionId = "hegemony"; fm.size = 6;
        fm.stability = 7f; fm.hazard = 1f; fm.habitable = true;
        return market(fm);
    }

    private static Property homeAt(String marketId) {
        for (Property q : Portfolio.get().properties()) if (marketId.equals(q.marketId)) return q;
        return null;
    }

    /**
     * 2.0.0 construction: building on your colony, the cost and its parts, crews, a hired company, the days of work,
     * the traits only built homes get, Desirability, a family buying, keeping, cancelling, a lost colony, a save.
     */
    private static void checkConstruction200() {
        MonthlyTick tick = new MonthlyTick();
        FakeMarket bf = new FakeMarket();
        bf.id = "fake_build"; bf.name = "Newhaven"; bf.factionId = "player"; bf.size = 6;
        bf.stability = 7f; bf.hazard = 1f; bf.habitable = true; bf.own = true;
        bf.industries.put("mining", new java.util.HashSet<>(List.of("mining")));
        bf.industries.put("heavyindustry", new java.util.HashSet<>(List.of("heavyindustry")));
        bf.industries.put("aotd_capital_complex", new java.util.HashSet<>());
        MarketAPI m = market(bf);
        Agents.update(new Random(1), false);
        expect(Builds.canBuildOn(m) && Builds.wanted(m) == 17, "17 families want a home on a size 6 colony of yours");
        expect(MarketRules.listings(m).list().isEmpty() && !Agents.hasAgent(m), "your colony lists nothing, no agent");
        // Housing slots by building (2.4.0: size 6 is 4): the residential area 0.5 x 4, mining and heavy industry 1.5 x 4,
        // the capital 4.
        expect(Builds.slots(m, "none") == 2 && Builds.slots(m, "mining") == 6 && Builds.slots(m, "heavyindustry") == 6
                && Builds.slots(m, "aotd_capital_complex") == 4 && Builds.totalSlots(m) == 18,
                "slots: residential 2, mining 6, heavy industry 6, capital 4, all 18: " + Builds.slots(m, "none") + " "
                        + Builds.slots(m, "mining") + " " + Builds.totalSlots(m));

        Builds.Plan plan = new Builds.Plan();
        plan.tierId = "small_house";
        Builds.Cost cost = Builds.cost(m, plan);
        expect(Math.abs(cost.total - 100_000f) < 1f, "a small house costs half its middle price (100,000), got "
                + cost.total);
        expect(Builds.localPrices(m) == 1f, "a good colony builds at full price (2.7.0)");

        // 2.15.1: the market id of a generated planet has a colon of its own.
        String[] click = landlordsector.manage.LandlordPage.parts("colony:market_system_d2f:planet_4", 2);
        expect(click.length == 2 && click[1].equals("market_system_d2f:planet_4"), "a colony button keeps the whole id");
        click = landlordsector.manage.LandlordPage.parts("propose:lls_7:officer:12", 3);
        expect(click.length == 3 && click[1].equals("lls_7") && click[2].equals("officer:12"),
                "a button with two ids keeps the whole second one");
        plan.finish = "fine";
        expect(Math.abs(Builds.cost(m, plan).total - 140_000f) < 1f, "a Fine finish costs 40% more");
        plan.finish = "basic";
        FakeMarket hf = new FakeMarket();
        hf.id = "fake_build_hot"; hf.name = "Cinder"; hf.factionId = "player"; hf.size = 6;
        hf.stability = 7f; hf.hazard = 3f; hf.own = true;
        MarketAPI hot = market(hf);
        // 2.7.0: a poor colony (its homes worth less) builds for less by the same share; 300% hazard still x2.5.
        float hotLocal = Builds.localPrices(hot);
        expect(hotLocal < 1f && Math.abs(hotLocal - MarketRules.mult(hot)) < 0.0001f, "a 300% hazard colony has cheaper"
                + " local prices, its price multiplier: " + hotLocal);
        expect(Math.abs(Builds.cost(hot, plan).total - 250_000f * hotLocal) < 1f, "300% hazard makes it cost 2.5 times as"
                + " much, times the local prices: " + Builds.cost(hot, plan).total);
        // Mining and Heavy Industry build 30% faster; 2.2.0: the local builders take 50% longer.
        expect(Math.abs(Builds.speed(m, "local") - 1.3f / 1.5f) < 0.001f, "local builders with Mining and Heavy"
                + " Industry: x1.3 / 1.5, got " + Builds.speed(m, "local"));
        // 2.2.0 build time: upgrades, the finish and the building next door.
        Builds.Plan slow = new Builds.Plan();
        slow.tierId = "small_house";
        slow.upgrades.add("new_wiring");
        slow.upgrades.add("soundproofing");
        slow.finish = "careful";
        expect(Math.abs(Builds.work(slow) - 74f) < 0.01f, "two upgrades and a Careful finish: 60 x 1.2 + 2 = 74 days,"
                + " got " + Builds.work(slow));
        expect(Math.abs(Builds.speed(m, "local", "aotd_capital_complex") / Builds.speed(m, "local") - 0.9f) < 0.001f,
                "next to the crowded capital homes go up 10% slower");
        // 2.2.0 Desirability counts upgrades only through the stats they change: new wiring changes none of them.
        Builds.Plan bare = new Builds.Plan();
        bare.tierId = "small_house";
        float d0 = Desirability.of(Builds.preview(m, bare));
        bare.upgrades.add("new_wiring");
        float d1 = Desirability.of(Builds.preview(m, bare));
        bare.upgrades.add("soundproofing");
        float d2 = Desirability.of(Builds.preview(m, bare));
        expect(Math.abs(d1 - d0) < 0.01f && d2 > d1, "wiring adds no Desirability, soundproofing (quieter, comfier) does: "
                + d0 + " " + d1 + " " + d2);
        // 2.2.0 colony appeal: two industries (+8%) and no shortages (+5%), then one good short (-3%).
        bf.industries.get("mining").add("industry");
        bf.industries.get("heavyindustry").add("industry");
        expect(Math.abs(Builds.appealMult(m) - 1.08f * 1.05f) < 0.001f, "two industries and no shortages: "
                + Builds.appealMult(m));
        bf.deficits = List.of("food");
        expect(Math.abs(Builds.appealMult(m) - 1.08f * 0.97f) < 0.001f, "one good short takes 3% off");
        expect(Builds.appealMult(hot) == 1f && Builds.appeal(hot).isEmpty(), "a colony with no buildings has no appeal"
                + " parts");
        bf.deficits = null;

        // Order it from the local builders.
        float before = credits.get();
        String ordered = Builds.order(m, plan);
        expect(ordered.startsWith("Ordered") && Math.abs(before - credits.get() - 100_000f) < CREDIT_EPS,
                "ordering pays at once: " + ordered);
        expect(Builds.homesOn(m) == 1 && Portfolio.get().construction().orders().size() == 1, "the order takes room");

        // 2.7.0: no crews. A company: the Sindrian one, hired on Sindria, works beside the local builders.
        FakeMarket sf = new FakeMarket();
        sf.id = "sindria"; sf.name = "Sindria"; sf.factionId = "sindrian_diktat"; sf.size = 6;
        sf.stability = 7f; sf.hazard = 1f;
        market(sf);
        Builders.place(new Random(3));
        Builders.State sindria = Portfolio.get().construction().companies().get("bc_sindria");
        expect(sindria != null && sf.directory.contains(sindria.person), "the Sindrian builders wait on Sindria");
        plan.company = "bc_sindria";
        String notHired = Builds.cannotOrder(m, plan);
        expect(notHired != null && notHired.contains("does not work for you"), "a company you did not hire can't build: "
                + notHired);
        expect(Builders.hire(sindria) == null && sindria.hired && !sf.directory.contains(sindria.person),
                "hiring the company takes it out of the directory");
        expect(Math.abs(Builds.cost(m, plan).total - 70_000f) < 1f, "the Sindrian builders are 30% cheaper");
        expect(Builders.pool().size() == 2 && Portfolio.get().construction().queue("bc_sindria", m.getId()).isEmpty()
                && Portfolio.get().construction().queue("local", m.getId()).size() == 1,
                "every company has its own queue; the local builders' has the first home");
        plan.company = "local";

        // The days of work: 60 at 1.3 / 1.5 a day (2.2.0: the local builders are slow).
        int days = 0;
        Property built = null;
        Random day = new Random(17);
        while (built == null && days < 200) {
            now += DAY;
            days++;
            TenantDaily.runDay(day);
            built = homeAt(m.getId());
        }
        expect(days == 70, "a small house takes 70 days by the local builders with Mining and Heavy Industry, took "
                + days);
        expect(built != null && built.forSale && built.built && built.tenant == null && !built.advertising
                && Math.abs(built.paidPrice - 100_000f) < 1f && "small_house".equals(built.tierId),
                "a finished home is yours, empty and up for sale");
        expect(built == null || Portfolio.get().keptCount() == Portfolio.get().properties().size() - 1,
                "homes for sale don't count against the home limit");
        expect(built == null || Actions.cannotSell(built) != null, "a home on your colony sells to families, not brokers");

        // Traits only built homes get (AoTD's Capital Complex), never on homes for sale; a Fine finish has no flaws.
        Set<String> conds = new java.util.HashSet<>(List.of("aotd_capital"));
        Set<String> inds = new java.util.HashSet<>(List.of("aotd_capital_complex"));
        int capitals = 0, listed = 0, flaws = 0;
        Random tr = new Random(23);
        for (int i = 0; i < 400; i++) {
            if (landlordsector.data.HouseTraits.rollBuilt(conds, inds, "temperate", false, 2, null, null, 1f, 0, tr)
                    .contains("capital")) capitals++;
            if (landlordsector.data.HouseTraits.roll(conds, "temperate", false, 2, tr).contains("capital")) listed++;
            for (String id : landlordsector.data.HouseTraits.rollBuilt(conds, inds, "temperate", false, 2, null, null,
                    0f, 1, tr)) {
                landlordsector.data.HouseTraits.Def d = landlordsector.data.HouseTraits.get(id);
                if (d != null && !d.good) flaws++;
            }
        }
        expect(capitals > 40 && listed == 0, "Capital comes only with built homes on your capital: " + capitals + ", "
                + listed);
        expect(flaws == 0, "no bad traits with no flaw chance: " + flaws);

        // Desirability.
        if (built != null) {
            float d = Desirability.of(built);
            expect(d > 0f && d <= 100f, "Desirability is between 0 and 100: " + d);
            built.condemned = true;
            expect(Desirability.of(built) == 0f, "a condemned home is wanted by nobody");
            built.condemned = false;
            // A family buys it at Bargain.
            built.salePrice = "bargain";
            Portfolio.get().construction().families().put(m.getId(), 2);
            float paid = 0f;
            int months = 0;
            while (Portfolio.get().properties().contains(built) && months < 80) {
                months++;
                month(tick);
                paid = Portfolio.get().construction().lastSales;
            }
            expect(!Portfolio.get().properties().contains(built), "a family buys the home in time");
            expect(Portfolio.get().npcHomes(m.getId()).size() == 1, "the sold home is the family's now");
            // 2.2.0: the family's home keeps its slot in the residential area.
            expect(Builds.slotsUsed(m, "none") == 1 && Integer.valueOf(1).equals(
                    Portfolio.get().construction().npcSlots(m.getId()).get("none")), "a sold home keeps its slot");
            expect(Math.abs(paid - built.askingPrice()) < 2f && Math.abs(built.askingPrice() - (built.value()
                    + built.furnitureValue()) * 0.8f) < 2f, "the family pays the Bargain price: " + paid);
        }

        // Keep it, put it up for sale again, no sale with a tenant.
        Order o = new Order();
        o.tierId = "studio"; o.cost = 10_000f; o.companyId = "local"; o.finish = "basic"; o.salePrice = "fair";
        o.neighbor = "none";
        Property q = Builds.finish(o, m, new Random(4));
        // The earlier checks left homes behind: no home limit for this part.
        sectorMem.put(RuleHooks.NO_HOME_LIMIT, true);
        expect(Builds.keep(q).contains("off the market") && !q.forSale && q.advertising, "keeping a home rents it out");
        sectorMem.remove(RuleHooks.NO_HOME_LIMIT);
        expect(Builds.putUpForSale(q).contains("up for sale") && q.forSale && !q.advertising, "and it can go back up");
        Builds.keep(q);
        q.tenant = Tenants.create("independent", m, 1f, true, "advert", new Random(2));
        expect(Builds.cannotPutUp(q) != null, "a home with a tenant can't go up for sale");
        q.tenant = null;

        // 2.2.0 Not for sale: yours when done if the home limit allows, else it waits and nobody buys it.
        Order mine = new Order();
        mine.tierId = "studio"; mine.cost = 10_000f; mine.companyId = "local"; mine.finish = "basic";
        mine.salePrice = "keep"; mine.neighbor = "none"; mine.homeId = "lls_planned_1"; mine.artPath = "planned.jpg";
        sectorMem.put(RuleHooks.NO_HOME_LIMIT, true);
        Property claimed = Builds.finish(mine, m, new Random(5));
        sectorMem.remove(RuleHooks.NO_HOME_LIMIT);
        expect(!claimed.forSale && !claimed.advertising && claimed.tenant == null, "a Not for sale home is yours, empty");
        expect("lls_planned_1".equals(claimed.id) && "planned.jpg".equals(claimed.artPath),
                "the finished home has the planned id and picture");
        // At the home limit (Rule Book's cap of 1: the claimed home fills it).
        sectorMem.put(RuleHooks.HOMES_CAP, 1f);
        Property waiting = Builds.finish(mine, m, new Random(6));
        sectorMem.remove(RuleHooks.HOMES_CAP);
        expect(!"lls_planned_1".equals(waiting.id), "an id already taken is never used twice");
        expect(waiting.forSale && Builds.saleChance(waiting) == 0f && Builds.onMarket(m) == Builds.forSale(m).size() - 1,
                "over the home limit it waits, and nobody buys it");
        expect(Family.cannotDeclare(waiting) != null, "you can't move into a home that waits for a buyer");
        Builds.putUpForSale(claimed);
        expect("fair".equals(claimed.salePrice), "putting a Not for sale home up for sale asks Fair");
        Portfolio.get().properties().remove(claimed);
        Portfolio.get().properties().remove(waiting);

        // 2.2.0: a full building takes no more homes.
        int free = Builds.slotsFree(m, "none");
        Portfolio.get().construction().npcSlots(m.getId()).merge("none", free, Integer::sum);
        Builds.Plan full = new Builds.Plan();
        full.tierId = "shack";
        String noRoom = Builds.cannotOrder(m, full);
        expect(noRoom != null && noRoom.startsWith("No room left in the residential area"), "a full area: " + noRoom);
        full.neighbor = "mining";
        expect(Builds.cannotOrder(m, full) == null, "next to Mining there is room");
        Portfolio.get().construction().npcSlots(m.getId()).merge("none", -free, Integer::sum);

        // 2.3.0 area upgrades: a park in the residential area, ordered and built like a home; every home there gets it.
        Builds.Plan here = new Builds.Plan();
        here.tierId = "small_house";
        Property before0 = Builds.preview(m, here);
        float v0 = before0.value(), dPark0 = Desirability.of(before0), air0 = before0.stats().env.get("air");
        expect(Builds.cannotOrderArea(m, "none", "area_sound_walls", "local") != null, "no sound walls where it is quiet");
        expect(Builds.cannotOrderArea(m, "aotd_capital_complex", "area_tram", "local") != null, "no tram in the capital");
        landlordsector.data.BuilderDefs.Level localLevel = Builds.level("local");
        float parkCost = 100_000f * Pricing.sizeMult(6) * (localLevel != null ? localLevel.cost : 1f);
        expect(Math.abs(Builds.areaCost(m, "area_park", "local").total - parkCost) < 1f, "a park on a size 6 colony costs "
                + parkCost + ", got " + Builds.areaCost(m, "area_park", "local").total);
        int homesQueued = Builds.queued(m);
        before = credits.get();
        String parkOrder = Builds.orderArea(m, "none", "area_park", "local");
        expect(parkOrder.startsWith("Ordered: Park in the residential area") && Math.abs(before - credits.get() - parkCost)
                < CREDIT_EPS, "ordering a park pays at once: " + parkOrder);
        expect(Builds.queued(m) == homesQueued && Builds.areaQueued(m, "none", "area_park")
                && Builds.cannotOrderArea(m, "none", "area_park", "local") != null, "a park on order is not a home, and"
                        + " can't be ordered twice");
        Order park = null;
        for (Order k : Portfolio.get().construction().orders()) if ("area_park".equals(k.areaId)) park = k;
        expect(park != null && Math.abs(park.work - 23f) < 0.01f, "a park takes 23 days of work (2.4.0)");
        Portfolio.get().construction().orders().remove(park);
        Builds.finishArea(park, m);
        Property after0 = Builds.preview(m, here);
        expect(Builds.areasAt(m, "none").contains("area_park") && after0.features().contains("area_park"),
                "the park is there, and the homes there count it");
        expect(Math.abs(after0.value() / v0 - 1.04f) < 0.001f, "the park makes homes there worth 4% more: "
                + after0.value() / v0);
        expect(Desirability.of(after0) > dPark0 && after0.stats().env.get("air") > air0, "and cleaner, and more wanted");
        expect(Builds.areasAt(m, "mining").isEmpty(), "the homes by the mine get nothing from it");
        int roomBefore = Builds.slots(m, "none");
        Order tall = new Order();
        tall.areaId = "area_taller";
        tall.marketId = m.getId();
        tall.neighbor = "none";
        Builds.finishArea(tall, m);
        expect(Builds.slots(m, "none") > roomBefore, "taller buildings make more room: " + roomBefore + " -> "
                + Builds.slots(m, "none"));

        // Cancelling: the full price before work starts, half after.
        plan.tierId = "shack";
        plan.company = "bc_sindria";
        before = credits.get();
        Builds.order(m, plan);
        Order shack = Portfolio.get().construction().queue("bc_sindria", m.getId()).get(0);
        expect(Builds.cancel(shack).startsWith("Cancelled") && Math.abs(credits.get() - before) < CREDIT_EPS,
                "cancelling before the work starts gives the full price back");
        Builds.order(m, plan);
        shack = Portfolio.get().construction().queue("bc_sindria", m.getId()).get(0);
        now += DAY;
        Builds.daily(new Random(1));
        before = credits.get();
        Builds.cancel(shack);
        expect(Math.abs(credits.get() - before - shack.cost * 0.5f) < CREDIT_EPS, "once started, half comes back");

        // Save round trip (the companies' people are stand-ins, which cannot be saved).
        Builds.order(m, plan);
        com.thoughtworks.xstream.XStream x = new com.thoughtworks.xstream.XStream(new com.thoughtworks.xstream.io.xml.DomDriver());
        com.thoughtworks.xstream.XStream.setupDefaultSecurity(x);
        x.allowTypesByWildcard(new String[] {"landlordsector.**", "java.util.**", "java.lang.**"});
        Map<String, Builders.State> companies = new HashMap<>(Portfolio.get().construction().companies());
        Portfolio.get().construction().companies().clear();
        Construction back = (Construction) x.fromXML(x.toXML(Portfolio.get().construction()));
        Portfolio.get().construction().companies().putAll(companies);
        expect(back.orders().size() == 1 && "bc_sindria".equals(back.orders().get(0).companyId)
                && back.families(m.getId()) == Portfolio.get().construction().families(m.getId()),
                "orders, their companies and families survive a save");
        expect(back.areas(m.getId(), "none").contains("area_park") && back.areas(m.getId(), "none").contains("area_taller"),
                "area upgrades survive a save");
        Builds.putUpForSale(q);
        Property qBack = (Property) x.fromXML(x.toXML(q));
        expect(qBack.built && qBack.forSale && "fair".equals(qBack.salePrice), "a home for sale survives a save");

        // A colony you lose stops its building: half the price back.
        bf.own = false;
        bf.factionId = "hegemony";
        before = credits.get();
        float lost = Portfolio.get().construction().orders().get(0).cost;
        Builds.daily(new Random(1));
        expect(Portfolio.get().construction().orders().isEmpty() && Math.abs(credits.get() - before - lost * 0.5f)
                < CREDIT_EPS, "building on a lost colony stops and half comes back");
        // 2.1.1: a home left for sale there comes off the market at the month's end (it counts against the limit again).
        expect(q.forSale, "the home is still for sale before the month ends");
        month(tick);
        expect(!q.forSale && q.advertising, "a home for sale on a lost colony comes off the market");
        bf.own = true;
        bf.factionId = "player";

        // 2.1.1: no paying for an upgrade that does nothing here, and "An estate", not "A estate".
        Builds.Plan p2 = new Builds.Plan();
        p2.tierId = "estate";
        for (landlordsector.data.Upgrades.Def d : Builds.upgradeChoices(m, TierTable.get("estate"))) {
            if (!Builds.useless(m, d)) continue;
            p2.upgrades.add(d.id);
            String no = Builds.cannotOrder(m, p2);
            expect(no != null && no.contains("would do nothing"), "a useless upgrade can't be ordered: " + no);
            p2.upgrades.clear();
            break;
        }
        for (int i = 0; i < 9; i++) p2.furniture.add("piece" + i);
        String slots = Builds.cannotOrder(m, p2);
        expect(slots != null && slots.startsWith("An estate has room for 8"), "estate slots message: " + slots);

        // 2.3.0 loyalty: the Sindrian builders after 14 homes, then their 15th makes them Trusted.
        Construction cons = Portfolio.get().construction();
        Builds.Plan sp = new Builds.Plan();
        sp.tierId = "small_house";
        sp.company = "bc_sindria";
        cons.companyHomes().put("bc_sindria", 14);
        expect(Math.abs(Builds.cost(m, sp).total - 70_000f * 0.95f) < 1f, "Regular (5+ homes): 5% off, got "
                + Builds.cost(m, sp).total);
        float slowSpeed = Builds.speed(m, "bc_sindria");
        Order fifteenth = new Order();
        fifteenth.tierId = "studio"; fifteenth.cost = 10_000f; fifteenth.companyId = "bc_sindria";
        fifteenth.finish = "basic"; fifteenth.salePrice = "fair"; fifteenth.neighbor = "mining";
        Property sindrian = Builds.finish(fifteenth, m, new Random(9));
        expect(cons.companyHomes("bc_sindria") == 15 && Builds.level("bc_sindria") != null
                && "Trusted".equals(Builds.level("bc_sindria").name), "the 15th home makes them Trusted");
        expect(Math.abs(Builds.cost(m, sp).total - 70_000f * 0.9f) < 1f
                && Math.abs(Builds.speed(m, "bc_sindria") / slowSpeed - 1.1f) < 0.001f, "Trusted: 10% off, 10% faster");
        Portfolio.get().properties().remove(sindrian);
        // 2.4.0 (the author: "Once a group is your contractor, they never leave"): a year on, they still work for you.
        for (int i = 0; i < 12; i++) month(tick);
        expect(Builders.isHired("bc_sindria") && Builders.pool().stream().anyMatch(d -> "bc_sindria".equals(d.id)),
                "contractors never leave");
        // 2.5.0 Sephira Conclave: Berrec Lamarre lends the Sephiran builders at relationship 66 and up.
        float[] berrecRel = {0.5f};
        com.fs.starfarer.api.characters.RelationshipAPI rel = mock(com.fs.starfarer.api.characters.RelationshipAPI.class,
                Map.of("getRel", a -> berrecRel[0]));
        com.fs.starfarer.api.characters.PersonAPI berrec = mock(com.fs.starfarer.api.characters.PersonAPI.class,
                Map.of("getId", a -> "bbplus_berrec", "getRelToPlayer", a -> rel, "getNameString", a -> "Berrec Lamarre"));
        landlordsector.data.BuilderDefs.Def seph = landlordsector.data.BuilderDefs.byVia("bbplus_berrec");
        String notYet = Builders.cannotHireVia(seph, berrec);
        expect(notYet != null && notYet.contains("trust you more"), "at 50 Berrec says no: " + notYet);
        berrecRel[0] = 0.7f;
        credits.add(2_000_000f);
        before = credits.get();
        expect(Builders.hireVia(seph, berrec) == null && Builders.isHired("bc_sephira")
                && Math.abs(before - credits.get() - 1_500_000f) < CREDIT_EPS, "at 70 the Sephiran builders are hired");
        expect(Builders.cannotHireVia(seph, berrec) != null, "and only once");
        Order sephOrder = new Order();
        sephOrder.tierId = "house"; sephOrder.cost = 10_000f; sephOrder.companyId = "bc_sephira";
        sephOrder.finish = "basic"; sephOrder.salePrice = "fair"; sephOrder.neighbor = "mining";
        Property sephHome = Builds.finish(sephOrder, m, new Random(11));
        boolean flawless = true;
        for (String id : sephHome.traits()) {
            landlordsector.data.HouseTraits.Def td = landlordsector.data.HouseTraits.get(id);
            if (td != null && !td.good) flawless = false;
        }
        expect(sephHome.traits().contains("sephiran") && flawless, "a Sephiran home: the Sephiran trait, no flaws: "
                + sephHome.traits());
        Portfolio.get().properties().remove(sephHome);
        // 2.5.0 United Aurora Federation: the Interplanetary Confectionery only with the Auroran builders at Trusted.
        expect(!Builds.unlocked("uaf_bakery_branch") && Builds.unlockReason("uaf_bakery_branch").contains("Trusted (15"),
                "no bakery without the Auroran builders: " + Builds.unlockReason("uaf_bakery_branch"));
        Builders.State auroran = new Builders.State();
        auroran.id = "bc_uaf";
        auroran.hired = true;
        cons.companies().put("bc_uaf", auroran);
        cons.companyHomes().put("bc_uaf", 14);
        expect(!Builds.unlocked("uaf_bakery_branch"), "not at 14 homes (Regular)");
        cons.companyHomes().put("bc_uaf", 15);
        expect(Builds.unlocked("uaf_bakery_branch"), "at Trusted the bakery can be built");
        cons.companies().remove("bc_uaf");

        // 2.4.0: Industrial Evolution's Mandated Overtime doubles the building speed on that colony.
        float plain = Builds.speed(m, "local");
        bf.conditions.add(Builds.INDEVO_FAST_BUILD);
        expect(Math.abs(Builds.speed(m, "local") / plain - 2f) < 0.001f, "Mandated Overtime builds homes twice as fast");
        bf.conditions.remove(Builds.INDEVO_FAST_BUILD);

        // Clean up for the checks after this one.
        Portfolio.get().properties().removeIf(p -> m.getId().equals(p.marketId));
        Portfolio.get().npcHomes().remove(m.getId());
        Portfolio.get().construction = null;
        markets.remove(bf.id);
        markets.remove(hf.id);
        markets.remove(sf.id);
    }

    /** 1.18.0: "Invested thus far" and the rent at the setting you ask. */
    private static void checkInvested1180() {
        MarketAPI a = freshMarket("fake_invested");
        Listing l = MarketRules.listings(a).list().get(0);
        float price = MarketRules.buyPrice(a, l);
        Actions.buy(a, l);
        Property p = homeAt(a.getId());
        expect(p != null && p.costsCounted && Math.abs(p.invested() - price) < 1f,
                "a new home's money in is its price");
        if (p == null) return;
        p.condition = 0.5f;
        float cost = p.repairCost();
        Actions.repair(p);
        expect(cost > 0f && Math.abs(p.spentRepairs - cost) < 1f && Math.abs(p.invested() - price - cost) < 1f,
                "a repair counts as money in: " + cost);
        float normal = p.rentAt(RentSetting.NORMAL);
        expect(p.tenant == null && normal > 0f && p.rentAt(RentSetting.GREEDY) > normal
                && p.rentAt(RentSetting.FREE) < normal, "the rent follows the setting, even with nobody living there");
        Actions.sell(p);
    }

    /** 1.14.0 (LLS-44): mortgages. */
    private static void checkMortgage1140() {
        // Andrzej's example: 115,000 over 10 cycles at 10% = 1,216 a month and about 53,900 interest.
        float pay = Mortgage.payment(92_000f, 120);
        expect(Math.abs(pay - 1216f) < 2f && Math.abs(Mortgage.totalInterest(115_000f, 10) - 53_894f) < 60f
                && Math.abs(Mortgage.payment(92_000f, 60) - 1955f) < 2f,
                "mortgage payments match the 1.14.0 table: " + pay);
        MonthlyTick tick = new MonthlyTick();

        MarketAPI a = freshMarket("fake_mortgage_a");
        Listing l = MarketRules.listings(a).list().get(0);
        float price = MarketRules.buyPrice(a, l);
        float before = credits.get();
        String res = Actions.buy(a, l, 10);
        Property p = homeAt(a.getId());
        expect(p != null && res.contains("mortgage") && Math.abs(before - credits.get() - price * 0.2f) < CREDIT_EPS,
                "a mortgage takes 20% now: " + res);
        if (p == null) return;
        expect(Mortgage.has(p) && Math.abs(p.loanLeft - price * 0.8f) < 1f && p.loanMonthsLeft == 120
                && Math.abs(p.loanPayment - Mortgage.payment(price * 0.8f, 120)) < 0.5f, "the loan is 80% over 120 months");
        float left = p.loanLeft;
        float interest = left * Mortgage.monthlyRate();
        float due = Mortgage.due(p);
        month(tick);
        expect(p.loanMonthsLeft == 119 && Math.abs(p.loanLeft - (left + interest - due)) < 1f
                && Portfolio.get().lastMortgage >= due - 0.5f, "a month pays the mortgage: " + p.loanLeft);

        // Paying off early.
        before = credits.get();
        left = p.loanLeft;
        String off = Actions.payOff(p);
        expect(!Mortgage.has(p) && Math.abs(before - credits.get() - left) < CREDIT_EPS && off.startsWith("Paid off"),
                "paying off clears the loan: " + off);
        Actions.sell(p);

        // Selling pays the rest of the loan first.
        MarketAPI b = freshMarket("fake_mortgage_b");
        Listing lb = MarketRules.listings(b).list().get(0);
        Actions.buy(b, lb, 5);
        Property pb = homeAt(b.getId());
        expect(pb != null && pb.loanMonthsLeft == 60, "a 5-cycle mortgage runs 60 months");
        if (pb != null) {
            float loan = pb.loanLeft;
            float sale = pb.saleValue(false);
            before = credits.get();
            String sold = Actions.sell(pb);
            expect(Math.abs(credits.get() - before - (sale - loan)) < CREDIT_EPS && sold.contains("mortgage"),
                    "selling pays off the mortgage first: " + sold);
        }

        // Three missed payments in a row: the bank takes the home.
        MarketAPI c = freshMarket("fake_mortgage_c");
        Listing lc = MarketRules.listings(c).list().get(0);
        Actions.buy(c, lc, 10);
        Property pc = homeAt(c.getId());
        float keep = credits.get();
        credits.subtract(keep);
        month(tick);
        expect(pc != null && pc.loanMissed == 1 && homeAt(c.getId()) != null, "a missed payment is counted");
        // Other homes' rent comes in each month: empty the purse again before each payment.
        credits.subtract(credits.get());
        month(tick);
        credits.subtract(credits.get());
        month(tick);
        expect(homeAt(c.getId()) == null, "three missed payments in a row: the bank takes the home");
        credits.subtract(credits.get());
        credits.add(keep);
    }

    /** 2.12.0: no leases. Rent changes count at once, evicting is free and an unhappy tenant can leave. */
    private static void checkRent2120() {
        Random r = new Random(7);
        Property p = rentedHome("fake_lease", r);
        expect(p != null && p.tenant != null, "a rented home for the rent check");
        if (p == null || p.tenant == null) return;
        Tenant t = p.tenant;
        // What a save from before 2.12.0 still carries.
        t.leaseEnd = now + 300 * DAY;
        t.leaseMonths = 12;
        t.leaseRent = RentSetting.FREE;
        for (RentSetting s : RentSetting.values()) {
            expect(Actions.setRent(p, s) == null && p.setting() == s, "a rent change counts at once: " + s);
        }
        expect(landlordsector.data.TenantEvents.get("lease_end") == null
                && landlordsector.data.TenantEvents.get("early_leave") == null, "no lease questions are left");
        Random always = new Random() {
            @Override
            public float nextFloat() {
                return 0f;
            }
        };
        t.mood = -30f;
        p.condition = 0.3f;
        float low = p.stats().happiness;
        float before = credits.get();
        TenantDaily.maybeMoveOut(p, always);
        expect(low < TenantRules.MOVE_OUT_BELOW && p.tenant == null && credits.get() == before,
                "an unhappy tenant moves out, old lease or not (happiness " + low + ")");
        p.condition = 1f;
        t.mood = 0f;
        Actions.setRent(p, RentSetting.NORMAL);
        Actions.moveIn(p, t);
        expect(p.tenant == t, "the tenant moves back in");
        before = credits.get();
        String ev = Actions.evict(p);
        expect(ev.startsWith("Evicted") && p.tenant == null && credits.get() == before, "evicting is free: " + ev);
        Actions.sell(p);
    }

    /** 2.12.0: one-time services are paid once, leave nothing behind and the problem can come back. */
    private static void checkOneTime2120() {
        Random r = new Random(8);
        Property p = rentedHome("fake_pests", r);
        expect(p != null, "a home for the one-time service check");
        if (p == null) return;
        int jobs = 0;
        for (landlordsector.data.Upgrades.Def d : landlordsector.data.Upgrades.of(
                landlordsector.data.Upgrades.Kind.RENOVATION)) {
            if (!d.oneTime) continue;
            jobs++;
            p.traits().removeAll(d.needs);
            expect(!landlordsector.data.Upgrades.fits(d, p), d.name + " is hidden in a home without the problem");
            for (int time = 0; time < 2; time++) {
                p.traits().add(d.needs.iterator().next());
                float cost = Actions.renovationCost(p, d);
                float before = credits.get();
                float services = p.spentTenants;
                float built = p.spentUpgrades;
                int hired = p.services().size();
                String res = Actions.build(p, d);
                expect(res.startsWith("Done: " + d.name) && Math.abs(before - credits.get() - cost) < CREDIT_EPS
                        && Math.abs(p.spentTenants - services - cost) < CREDIT_EPS && p.spentUpgrades == built,
                        "a one-time service is paid once, as a service: " + res);
                expect(!p.has(d.id) && p.services().size() == hired && !landlordsector.data.Upgrades.fits(d, p),
                        d.name + " removes the problem and starts no monthly service");
            }
        }
        expect(jobs == 5, "five one-time services: " + jobs);
        Actions.sell(p);
    }

    private static boolean brokenNote(Property p) {
        for (PropertyStats.Note n : p.stats().notes) {
            if (n.text.startsWith("You raised the rent after agreeing")) return true;
        }
        return false;
    }

    /** 1.12.0 (LLS-32): questions. */
    private static void checkChoices1120() {
        Random r = new Random(9);
        Random yes = new Random() {
            @Override
            public float nextFloat() {
                return 0f;
            }
        };
        Random no = new Random() {
            @Override
            public float nextFloat() {
                return 0.999f;
            }
        };
        Property p = rentedHome("fake_choice", r);
        expect(p != null && p.tenant != null, "a rented home for the question check");
        if (p == null || p.tenant == null) return;
        landlordsector.data.TenantEvents.Def cant = landlordsector.data.TenantEvents.get("cant_pay");
        expect(cant != null && cant.isQuestion() && cant.choices.size() == 3, "the can't-pay question has 3 answers");
        for (landlordsector.data.TenantEvents.Def d : landlordsector.data.TenantEvents.all()) {
            if (!d.isQuestion()) continue;
            landlordsector.data.TenantEvents.Def def = d.choices.get(d.defaultChoice);
            expect(def.cost <= 0f && def.sellMult <= 0f, "a question's default answer is free: " + d.id);
            for (landlordsector.data.TenantEvents.Def a : d.choices) {
                expect(!a.label.isEmpty(), "every answer has a button text: " + a.id);
                expect(!a.text.isEmpty() || a.sellMult > 0f, "every answer says what happened: " + a.id);
            }
        }
        Choices.ask(p, cant, r);
        expect(p.decision != null && "cant_pay".equals(p.decision.eventId), "a question waits for an answer");
        Choices.ask(p, landlordsector.data.TenantEvents.get("leaky_pipes"), r);
        expect("cant_pay".equals(p.decision.eventId), "one question at a time");
        now += 8 * DAY;
        Choices.daily(p, r);
        expect(p.decision == null && p.rentCut == 1f && p.tenant != null && p.later().size() == 1,
                "no answer in 7 days takes the default: a month off, a payback may follow");
        p.rentCut = 0f;
        float before = credits.get();
        now += 36 * DAY;
        Choices.daily(p, yes);
        expect(p.later().isEmpty() && credits.get() > before, "the tenant pays back the month you gave them");

        landlordsector.data.TenantEvents.Def pipes = landlordsector.data.TenantEvents.get("leaky_pipes");
        Choices.ask(p, pipes, r);
        before = credits.get();
        float cost = Choices.credits(p, pipes.choices.get(0));
        expect(p.log().get(p.log().size() - 1).startsWith("-") || p.log().get(p.log().size() - 2).startsWith("-"),
                "a bad question is red in the log");
        String res = Choices.answer(p, 0, Choices.PLAYER, r);
        expect(res.contains("Happiness +2"), "an answer says what it did: " + res);
        expect(p.decision == null && Math.abs(before - credits.get() - cost) < CREDIT_EPS && cost > 0f,
                "calling a plumber costs " + cost + ": " + res);
        float cond = p.condition;
        Choices.ask(p, pipes, r);
        Choices.answer(p, 1, Choices.PLAYER, yes);
        expect(p.condition < cond, "a cheap patch can give way");

        Choices.ask(p, cant, r);
        Tenant t = p.tenant;
        Choices.answer(p, 0, Choices.PLAYER, r);
        expect(p.tenant == null && p.decision == null && p.advertising, "evicting over unpaid rent puts them out: " + t.name);

        // The tenant leaving drops the question.
        Tenant t2 = Tenants.create("independent", p.market(), 1f, true, "advert", r);
        t2.traits().clear();
        t2.wealth = Math.min(TenantRules.MAX_WEALTH, p.tier().index + 2);
        Actions.moveIn(p, t2);
        Choices.ask(p, landlordsector.data.TenantEvents.get("big_party"), r);
        p.tenant = null;
        Choices.daily(p, r);
        expect(p.decision == null, "a question goes away with the tenant");
        Actions.moveIn(p, t2);

        // Rent cut: one step lower, and the tenant counts on it for 180 days (2.12.0).
        Actions.setRent(p, RentSetting.NORMAL);
        Choices.ask(p, landlordsector.data.TenantEvents.get("rent_cut_request"), r);
        Choices.answer(p, 0, Choices.PLAYER, no);
        expect(p.setting() == RentSetting.LOW && t2.promisedRent() == RentSetting.LOW, "lowering the rent a step works");
        t2.mood = 0f;
        expect(!brokenNote(p), "no complaint while the rent stays low");
        String raised = Actions.setRent(p, RentSetting.NORMAL);
        float broken = p.stats().happiness;
        expect(raised != null && brokenNote(p), "raising the rent again makes the tenant unhappy: " + raised);
        RentSetting kept = t2.promised;
        t2.promised = null;
        float unasked = p.stats().happiness;
        t2.promised = kept;
        expect(Math.abs(unasked - broken - Tenant.BROKEN_PROMISE) < 0.01f || broken <= 0f || unasked >= 100f,
                "a broken promise costs " + Tenant.BROKEN_PROMISE + " happiness: " + unasked + " to " + broken);
        expect(Actions.setRent(p, RentSetting.LOW) == null && !brokenNote(p), "lowering it again makes up for it");
        float decor = p.decorBonus;
        p.decorBonus = 200f;
        t2.mood = 30f;
        t2.wealth = TenantRules.MAX_WEALTH;
        Manager.day(p);
        expect(p.setting() == RentSetting.LOW, "the manager keeps the lower rent (happiness " + p.stats().happiness + ")");
        now += 181 * DAY;
        expect(t2.promisedRent() == null && Actions.setRent(p, RentSetting.NORMAL) == null && !brokenNote(p),
                "after 180 days the rent can go up again");
        p.decorBonus = decor;
        t2.mood = 0f;

        // The tenant manager answers at once.
        Actions.toggleService(p, Manager.ID);
        p.rentCut = 0f;
        Choices.ask(p, cant, r);
        expect(p.decision == null && Math.abs(p.rentCut - 0.5f) < 1e-3, "the tenant manager takes half the rent");
        Actions.toggleService(p, Manager.ID);

        // A neighbor's offer sells the home for more.
        landlordsector.data.TenantEvents.Def offer = landlordsector.data.TenantEvents.get("neighbor_offer");
        Choices.ask(p, offer, r);
        expect(p.decision != null && !p.decision.text.contains("$price"), "the offer names its price: " + p.decision.text);
        float value = p.saleValue(false);
        before = credits.get();
        Choices.answer(p, 0, Choices.PLAYER, r);
        expect(!Portfolio.get().properties().contains(p) && Math.abs(credits.get() - before - value * 1.25f) < CREDIT_EPS,
                "selling to the neighbor pays a quarter more than the sale value");
    }

    private static void checkFamily120() {
        Random yes = new Random() {
            @Override
            public float nextFloat() {
                return 0f;
            }
        };
        Random half = new Random(5) {
            @Override
            public float nextFloat() {
                return 0.5f;
            }
        };
        FakeMarket ff = new FakeMarket();
        ff.id = "fake_family"; ff.name = "Hearth"; ff.factionId = "hegemony"; ff.size = 6;
        ff.stability = 7f; ff.hazard = 1f; ff.habitable = true;
        MarketAPI fm = market(ff);
        Listing l = MarketRules.listings(fm).list().get(MarketRules.listings(fm).list().size() - 1);
        String bought = Actions.buy(fm, l);
        Property home = null;
        for (Property p : Portfolio.get().properties()) if ("fake_family".equals(p.marketId)) home = p;
        expect(home != null, "a home on the family test market: " + bought);
        if (home == null) return;
        expect(Family.cannotDeclare(home) == null && Family.declareHome(home).startsWith("You moved"),
                "an empty home can be declared the player's home");
        expect(home.playerHome && !home.advertising && home.applicants().isEmpty(), "your home stops advertising");
        expect(Family.cannotDeclare(home) != null, "a home is declared once");

        com.fs.starfarer.api.characters.PersonAPI she = familyPerson("Mira Vance",
                com.fs.starfarer.api.characters.FullName.Gender.FEMALE, 7);
        com.fs.starfarer.api.characters.PersonAPI he = familyPerson("Tom Hale",
                com.fs.starfarer.api.characters.FullName.Gender.MALE, 7);
        com.fs.starfarer.api.characters.PersonAPI shy = familyPerson("Ana Brask",
                com.fs.starfarer.api.characters.FullName.Gender.FEMALE, 2);
        officers.add(she);
        officers.add(he);
        officers.add(shy);
        List<com.fs.starfarer.api.characters.PersonAPI> cands = Family.candidates();
        expect(cands.contains(she) && cands.contains(shy) && !cands.contains(he),
                "only officers of the opposite sex are on the list");
        expect(cands.indexOf(she) < cands.indexOf(shy), "those who would say yes come first");
        // 1.2.2 (Andrzej, 2026-11-16): officers say yes at their highest level only (5 without the game's settings).
        expect(Family.maxLevel(she) == 5 && Family.wouldRefuse(she) == null && Family.wouldRefuse(shy) != null,
                "a level 7 officer says yes, a level 2 officer says no: " + Family.wouldRefuse(shy));
        expect("Officer, level 2 of 5".equals(Family.role(shy)), "the list shows the level: " + Family.role(shy));
        expect(Family.cannotPropose(home, shy) != null, "you can't propose to a level 2 officer");

        // Administrators say yes after governing one of your colonies for a cycle.
        com.fs.starfarer.api.characters.PersonAPI gov = familyPerson("Lena Orr",
                com.fs.starfarer.api.characters.FullName.Gender.FEMALE, 1);
        admins.add(new com.fs.starfarer.api.characters.AdminData(gov));
        FakeMarket govF = new FakeMarket();
        govF.id = "fake_governed"; govF.name = "Orrstead"; govF.factionId = "player"; govF.size = 4;
        govF.stability = 5f; govF.hazard = 1.5f; govF.own = true; govF.admin = gov;
        market(govF);
        expect(Family.wouldRefuse(gov) != null && Family.role(gov).equals("Administrator, governed 0 of 12 months"),
                "a new administrator says no: " + Family.role(gov));
        for (int i = 0; i < 364; i++) Family.countGovernance();
        expect(Family.wouldRefuse(gov) != null, "364 days of governing are not enough");
        Family.countGovernance();
        expect(Family.wouldRefuse(gov) == null && Family.role(gov).equals("Administrator, governed 12 of 12 months"),
                "an administrator says yes after 365 days of governing: " + Family.role(gov));

        String said = Family.propose(home, she, new Random(3) {
            @Override
            public float nextFloat() {
                return 0.5f;
            }
        });
        Tenant wife = home.partner();
        expect(said.contains(" is now your ") && wife != null && wife.person == she && wife.isSpouse(),
                "a level 7 officer says yes and is your wife at once: " + said);
        expect(!officers.contains(she) && ff.directory.contains(she), "your wife leaves the fleet for the comm directory");
        if (wife == null) return;
        for (String t : wife.traits()) expect(!Family.PARTNER_SKIP_TRAITS.contains(t), "no " + t + " partner");
        expect(!home.isRented() && home.expectedRent() == 0f, "your wife pays no rent");
        // 1.16.0 (LLS-46): new relationship energy, her own wording, her events, and a home she looks after.
        expect(Partners.newLove(wife) == 30f && Partners.honeymoon(wife), "a new wife: +30 and no leaving for 6 months");
        boolean nre = false;
        for (PropertyStats.Note n : home.stats().notes) nre |= n.text.equals("New relationship energy (+30)");
        expect(nre, "the happiness tooltip names new relationship energy");
        String nights = TenantDaily.tenantWords("$tenant's late nights kept the neighbors up again.", wife);
        expect(nights.equals("Your wife Mira Vance's late nights kept the neighbors up again."), "her nights: " + nights);
        expect(!Partners.allowed(wife, "graffiti") && !Partners.allowed(wife, "promotion")
                && !Partners.allowed(wife, "sabotage") && Partners.allowed(wife, "small_fire"),
                "no graffiti, promotion or sabotage for a wife who is no Zealot");
        expect(Partners.caredFor(home) && Math.abs(Partners.monthlyCare(home, 0f) - TierTable.economy().happyRepair) < 1e-4f,
                "a wife at home gives the full monthly repair, however unhappy");
        float cond0 = home.condition;
        home.condition = 0.2f;
        Partners.daily(home);
        int warned = home.careWarned;
        String row = Partners.repairWarning(home);
        Partners.daily(home);
        expect(warned == 1 && "Needs repairs: 20%".equals(row) && home.careWarned == 1,
                "one warning below 25%: " + row);
        home.condition = 0.05f;
        Partners.daily(home);
        expect(home.careWarned == 2, "a second warning below 10%");
        home.condemned = true;
        Partners.daily(home);
        expect(Partners.waits(home) && home.condemnedAt != 0L
                && "Condemned. Repair within 30 days".equals(Partners.repairWarning(home)),
                "a condemned home gives your family 30 days: " + Partners.repairWarning(home));
        now += 31 * DAY;
        expect(!Partners.waits(home), "after 30 days they leave");
        now -= 31 * DAY;
        home.condemned = false;
        home.condition = cond0;
        Partners.daily(home);
        expect(home.careWarned == 0 && home.condemnedAt == 0L, "repaired: the warnings reset");
        MonthlyTick tick = new MonthlyTick();
        month(tick);
        expect(home.lastRent == 0f, "no rent from your own home at the month's end");

        Family.visit(fm);
        float fresh = home.stats().happiness;
        now += 90 * DAY;
        PropertyStats away = home.stats();
        boolean noted = false;
        for (PropertyStats.Note n : away.notes) noted |= n.text.startsWith("Last visited: 90 days ago (-30)");
        expect(noted, "the happiness tooltip says Last visited: 90 days ago (-30)");
        // 1.18.0: a partner above 100 before the penalty stays at the cap of 100.
        expect(away.happiness < fresh || fresh <= 0f || fresh >= 99.5f, "90 days away make your partner unhappier");
        Family.visit(fm);
        expect(Family.daysSince(wife.lastVisit) == 0f && wife.lastGap >= 89f, "docking there is a visit");

        for (int i = 0; i < 300; i++) {
            landlordsector.data.TenantEvents.Def e = TenantDaily.pickTenantEvent(home, new Random(i));
            expect(e == null || !Family.PARTNER_SKIP_EVENTS.contains(e.id), "no rent events for your wife: "
                    + (e == null ? "" : e.id));
        }

        expect(Family.tryForChild(home, yes) == 2 && wife.conceivedAt != 0L && now < 0L, "a lucky try starts a child");
        expect(Family.tryForChild(home, yes) == 0, "one try a day");
        now += 21 * DAY;
        Family.daily(half);
        expect(wife.toldPregnant && home.children().isEmpty(), "pregnant after 20 days, not born yet");
        now += 10 * DAY;
        Family.daily(half);
        expect(home.children().size() == 1 && wife.conceivedAt == 0L, "born 30 days after the try");
        Child kid = home.children().isEmpty() ? null : home.children().get(0);
        // 1.16.0 (LLS-46): a first name of their own (the stand-in faction makes none, so the fallback) and the
        // mother's surname.
        expect(kid != null && kid.name.equals("Sam Vance"), "a baby takes its own first name and the parent's surname: "
                + (kid == null ? null : kid.name));
        if (kid == null) return;
        expect(Family.offerSurname(kid) && Family.useYourSurname(home, kid).equals("Sam Vance now goes by Sam Pilot.")
                && kid.name.equals("Sam Pilot") && !Family.offerSurname(kid), "Use your surname: " + kid.name);
        Family.rename(kid, "Ada");
        expect(kid.name.equals("Ada Pilot"), "a new first name keeps the kid's surname: " + kid.name);
        kid.heartbreakAt = now;
        float hurt = Family.heartbreak(kid);
        kid.heartbreakAt = now - 400L * DAY;
        expect(Math.abs(hurt + Family.HEARTBREAK) < 0.01f && Family.heartbreak(kid) == 0f,
                "a kid who took a loss hard: -20, gone after a cycle: " + hurt);
        kid.heartbreakAt = 0L;
        for (String t : kid.traits()) expect(!Family.CHILD_SKIP_TRAITS.contains(t), "no " + t + " child");
        Family.daily(half);
        expect(kid.happyDays >= 1 && wife.kidsAtHome == 1 && wife.hasKids(), "a child's days are counted");
        // 1.2.2 (Andrzej: "the more you have, the higher the happiness and comfort requirements").
        float[] second = Family.childNeeds(1), seventh = Family.childNeeds(6);
        expect(Family.childNeeds(0) == null && second[0] == 50f && second[1] == 40f && seventh[0] == 95f
                && seventh[1] == 90f, "another child needs more happiness and comfort with each kid");
        PropertyStats now2 = home.stats();
        boolean enough = now2.happiness >= 50f && now2.comfort >= 40f;
        expect((Family.cannotTry(home) == null) == enough, "the second child's needs follow the home: "
                + Family.cannotTry(home));
        if (!enough) expect(Family.tryForChild(home, yes) == 3, "no try for a second child without the needs");
        expect(Actions.cannotSell(home) != null, "you can't sell the home your family lives in");

        // 1.16.0 (LLS-46): a divorce keeps the home; your ex is owed half its worth before fees at the month's end.
        float owed = Family.homeShare(home);
        float c0 = credits.get();
        String tip = Family.breakupTip(home);
        expect(tip != null && tip.contains("Ada leaves with Mira Vance. You pay child support until she comes of age.")
                && tip.contains("The home stays yours."), "the breakup tooltip: " + tip);
        String split = Family.breakUp(home);
        expect(Portfolio.get().properties().contains(home) && home.playerHome && home.tenant == null,
                "a divorce keeps the home: " + split);
        expect(credits.get() == c0 && owed > 0f && Portfolio.get().homeShares().size() == 1
                && Math.abs(Portfolio.get().homeShares().get(0).amount - owed) < CREDIT_EPS
                && split.contains("comes due at the end of the month"), "her share is owed, not paid at once: " + split);
        expect(Portfolio.get().exKids().contains(kid) && !ff.directory.contains(she),
                "your ex takes the kids and leaves the comm directory");
        month(tick);
        expect(Math.abs(Portfolio.get().lastHomeShares - owed) < CREDIT_EPS && Portfolio.get().homeShares().isEmpty(),
                "her share is paid with the month: " + Portfolio.get().lastHomeShares);
        expect(Portfolio.get().lastAlimony == Kids.upkeep(kid) * Family.SUPPORT_SHARE && Portfolio.get().lastAlimony > 0f,
                "child support for the child, half the cost at home: " + Portfolio.get().lastAlimony);
        now += (long) (Family.growUpDays() * DAY) + DAY;
        month(tick);
        expect(Portfolio.get().exKids().isEmpty() && Portfolio.get().lastAlimony == 0f,
                "no child support once the kid grows up");
        Family.release(home);
        Portfolio.get().properties().remove(home);

        Listing l2 = MarketRules.listings(fm).list().get(0);
        Actions.buy(fm, l2);
        Property home2 = null;
        for (Property p : Portfolio.get().properties()) if ("fake_family".equals(p.marketId)) home2 = p;
        if (home2 == null) {
            expect(false, "a second home on the family test market");
            return;
        }
        Family.declareHome(home2);
        Random cheat = new Random() {
            @Override
            public float nextFloat() {
                return 0.01f;
            }
        };
        // 1.16.0 (LLS-46): an administrator away from you says no 85% of the time, then only in person.
        String afar = Family.propose(home2, gov, new Random(5) {
            @Override
            public float nextFloat() {
                return 0.5f;
            }
        });
        expect(afar.equals("Lena Orr: \"Not like this. Ask me in person.\"") && home2.partner() == null
                && Partners.ASK_REASON.equals(Family.cannotPropose(home2, gov))
                && Partners.awayLine(gov).equals("On Orrstead. Wants to be asked in person"),
                "a proposal from afar: " + afar + " / " + Partners.awayLine(gov));
        gov.getMemoryWithoutUpdate().unset(Partners.ASK_IN_PERSON);
        String no = Family.propose(home2, gov, cheat);
        expect(no.contains("cheating on you") && home2.partner() == null && Family.isAdmin(gov)
                && "Seeing someone else.".equals(Family.wouldRefuse(gov)),
                "2% are cheating on you, stay in your service and say no for good: " + no);
        // 1.7.0: AoTD stores Sophia as a man; she is still a wife.
        com.fs.starfarer.api.characters.PersonAPI sophia = familyPerson("Sophia Anderson",
                com.fs.starfarer.api.characters.FullName.Gender.MALE, 1);
        String yes2 = Family.propose(home2, sophia, cheat);
        expect(Family.isSophia(sophia) && yes2.contains(" is now your ") && home2.partner() != null
                && home2.partner().person == sophia, "Sophia always says yes: " + yes2);
        expect("wife".equals(Family.noun(home2.partner())) && "she".equals(Family.he(home2.partner())),
                "Sophia is a wife: " + Family.noun(home2.partner()));
        for (int i = 0; i < 300; i++) {
            landlordsector.data.TenantEvents.Def e = TenantDaily.pickTenantEvent(home2, new Random(i));
            expect(e == null || !e.dies, "tenant events never kill Sophia: " + (e == null ? "" : e.id));
        }

        Child miner = new Child();
        miner.id = "kid_test";
        miner.name = "Test Miner";
        miner.path = Child.WORKER;
        miner.grown = true;
        miner.happySum = 75f;
        miner.happyDays = 1;
        home2.children().add(miner);
        expect(Family.startLife(home2, miner, half) && Portfolio.get().adultKids().contains(miner)
                && miner.pay == Family.WORKER_PAY * 2.5f && home2.children().isEmpty(),
                "a grown miner sends pay home: " + miner.pay);
        expect(home2.id.equals(miner.homeId), "a miner sends money to the home they grew up in");
        float fundBefore = home2.homeFund;
        int upgradesBefore = home2.upgrades().size();
        month(tick);
        expect(Portfolio.get().lastKidPay == miner.pay, "the miner's pay arrives at the month's end");
        expect(home2.homeFund > fundBefore || home2.upgrades().size() > upgradesBefore,
                "1.3.0: the pay goes to the home (its fund or what it bought): fund " + home2.homeFund);
        // 1.3.0 Kite drive: 2% plus 5% a D-mod; no Kite in the headless fleet, so the drive is always safe here.
        expect(Math.abs(Family.crashChance(0) - 0.02f) < 1e-6f && Math.abs(Family.crashChance(3) - 0.17f) < 1e-6f,
                "a Kite crashes 2% of the time, plus 5% per D-mod");
        expect(Family.kiteDrive(home2, miner, new Random(1)) == null, "no Kite, no crash");
        // 1.3.0: "$HeIs" in event text.
        landlordsector.Tenant woman = new landlordsector.Tenant();
        woman.gender = "F";
        landlordsector.Tenant old = new landlordsector.Tenant();
        expect("She's".equals(TenantDaily.heIs(woman)) && "They're".equals(TenantDaily.heIs(old)),
                "event text says She's, He's or They're");
        expect(Family.visitPenalty(10f) == 0f && Family.visitPenalty(130f) == Family.VISIT_PENALTY_MAX,
                "visits: free for 30 days, at most -50");
        checkKids180(home2, tick, half);
    }

    /** 1.8.0 (LLS-28, LLS-29, LLS-5 changes): kid stages, training, careers, events, nicknames, the bedroom. */
    private static void checkKids180(Property home, MonthlyTick tick, Random half) {
        Tenant wife = home.partner();
        if (wife == null) {
            expect(false, "1.8.0: a wife for the kid checks");
            return;
        }
        // LLS-5: "Your wife, Name," in her events.
        String line = TenantDaily.tenantWords("$tenant fell sick.", wife);
        expect(line.startsWith("Your wife, " + wife.name + ", fell sick."), "a wife's event starts with Your wife: "
                + line);
        expect(TenantDaily.tenantWords("Police raided the home looking for $tenant.", wife)
                .endsWith("looking for your wife " + wife.name + "."), "inside a line: your wife Name");
        Tenant renter = new Tenant();
        renter.name = "Olivia Denkel";
        expect(TenantDaily.tenantWords("$tenant fell sick.", renter).equals("Olivia Denkel fell sick."),
                "a tenant's event keeps the name");

        // LLS-29 nicknames.
        renter.setNickname("Pirate tenant");
        expect("Pirate tenant".equals(renter.name) && "Olivia Denkel".equals(renter.realName)
                && "Pirate tenant".equals(renter.firstName()), "a nickname shows instead of the name");
        renter.setNickname("  ");
        expect("Olivia Denkel".equals(renter.name) && !renter.hasNickname(), "an empty nickname brings the name back");

        // 2.15.0: your own name for a home.
        String firstName = home.shortName();
        home.rename(" Smuggler den ");
        expect("Smuggler den".equals(home.name) && firstName.equals(home.firstName)
                && home.displayName().startsWith("Smuggler den on "), "a renamed home shows its new name");
        home.rename("Bunker");
        expect("Bunker".equals(home.name) && firstName.equals(home.firstName), "a second rename keeps the first name");
        home.rename("");
        expect(firstName.equals(home.shortName()) && !home.renamed(), "an empty name brings the first name back");

        // LLS-5: the Romantic bedroom, your own home only, +25% a try.
        landlordsector.data.Upgrades.Def bed = landlordsector.data.Upgrades.get("romantic_bedroom");
        expect(bed != null && bed.homeOnly && bed.childChance > 0f, "the Romantic bedroom is in upgrades.json");
        if (bed != null) {
            Property rented = null;
            for (Property p : Portfolio.get().properties()) if (!p.playerHome) rented = p;
            expect(rented == null || !landlordsector.data.Upgrades.fits(bed, rented), "no Romantic bedroom in a rental");
            expect(landlordsector.data.Upgrades.fits(bed, home), "a Romantic bedroom fits your home");
            float before = Family.childChance(home);
            home.upgrades().add(landlordsector.Installed.done(bed.id));
            expect(Math.abs(before - 0.25f) < 1e-4f && Math.abs(Family.childChance(home) - 0.5f) < 1e-4f,
                    "a try's chance goes from 25% to 50% with the bedroom: " + Family.childChance(home));
        }

        // A baby: no traits, the Baby stage, no career talk yet.
        int kidsBefore = home.children().size();
        Family.birth(home, wife, new Random(11));
        expect(home.children().size() == kidsBefore + 1, "a baby is born");
        Child kid = home.children().get(home.children().size() - 1);
        expect(kid.traits().isEmpty() && Kids.stageOf(kid) == Kids.BABY && kid.stage == Kids.BABY,
                "a baby has no traits (Andrzej: only at the Child stage): " + kid.traits());
        expect(Kids.upkeep(kid) == Kids.UPKEEP_BABY, "a baby costs " + Kids.UPKEEP_BABY + " a month");
        List<Object[]> load = Kids.burden(wife);
        expect(!load.isEmpty() && ((Float) load.get(load.size() - 1)[1]) == Kids.BURDEN_BABY,
                "a baby wears your wife out");
        boolean listed = false;
        for (PropertyStats.Note n : home.stats().notes) listed |= n.text.startsWith("Your baby, ");
        expect(listed, "the happiness tooltip names the baby");
        expect(Kids.cannotLesson(kid) != null && Kids.cannotBond(kid) != null, "no lessons or days out for a baby");
        month(tick);
        expect(Portfolio.get().lastKidCost >= Kids.UPKEEP_BABY, "raising the baby shows at the month's end: "
                + Portfolio.get().lastKidCost);

        // 1.8.1: the faction portrait picked at birth is kept for the Adult stage and the grown-up life.
        Child face = new Child();
        face.portrait = "graphics/portraits/portrait_hegemony05.png";
        face.bornAt = now - (long) (Kids.stageDays() * 4.5f * DAY);
        face.stage = Kids.ADULT;
        Kids.refreshPortrait(face);
        expect("graphics/portraits/portrait_hegemony05.png".equals(face.adultPortrait)
                && face.adultPortrait.equals(face.portrait), "an adult kid shows the portrait picked at birth");

        // Old saves: a baby born with traits loses them.
        Child old = new Child();
        old.id = "kid_old";
        old.name = "Old Save Junior";
        old.bornAt = now;
        old.traits().add("tidy");
        old.traits().add("athletic");
        Kids.migrate(home, old, half);
        expect(old.traits().isEmpty() && old.stage == Kids.BABY, "1.8.0 load: a baby's traits are cleared");

        // Child stage: traits from the home and the family, then the wish.
        long stage = (long) (Kids.stageDays() * DAY);
        now += stage + DAY;
        Family.daily(half);
        expect(Kids.stageOf(kid) == Kids.TODDLER && kid.stage == Kids.TODDLER && kid.traits().isEmpty(),
                "a toddler after one stage, still no traits");
        now += stage;
        Family.daily(half);
        expect(kid.stage == Kids.CHILD && !kid.traits().isEmpty(), "a child gets traits: " + kid.traits());
        for (String t : kid.traits()) {
            landlordsector.data.TenantTraits.Def d = landlordsector.data.TenantTraits.get(t);
            expect(!Family.CHILD_SKIP_TRAITS.contains(t) && d != null && !d.teenOnly, "no " + t + " child");
        }
        expect(!kid.pathLocked && kid.path == null, "a child's wish is still open");
        kid.path = Child.WORKER;

        // Teen: the wish is locked, lessons and days together.
        now += stage;
        Family.daily(half);
        expect(kid.stage == Kids.TEEN && kid.pathLocked && Child.WORKER.equals(kid.path),
                "a teen keeps the wish for good");
        float c0 = credits.get();
        expect(Kids.cannotLesson(kid) == null, "a teen can take lessons: " + Kids.cannotLesson(kid));
        Kids.lesson(home, kid);
        expect(kid.lessons == 1 && Math.abs(c0 - credits.get() - Kids.LESSON_COST) < CREDIT_EPS,
                "lessons cost " + Kids.LESSON_COST);
        expect(Kids.cannotLesson(kid) != null, "the next lessons wait a month");
        now += (long) (Kids.LESSON_DAYS * DAY);
        expect(Kids.cannotLesson(kid) == null, "new lessons after a month");
        expect(Kids.cannotBond(kid) == null, "a day together with a teen");
        Kids.bond(home, kid);
        expect(kid.bonds == 1 && Kids.cannotBond(kid) != null, "one day together a week");
        load = Kids.burden(wife);
        expect(Math.abs(Math.abs((Float) load.get(load.size() - 1)[1]) - Kids.TEEN_SWING) < 1e-4f,
                "a teen helps or burdens your wife by " + Kids.TEEN_SWING);
        expect(Kids.upkeep(kid) == Kids.UPKEEP_TEEN, "a teen costs " + Kids.UPKEEP_TEEN);

        // Adult: no cost, the Academy needs one, classes.
        now += stage;
        Family.daily(half);
        expect(kid.stage == Kids.ADULT && Kids.upkeep(kid) == 0f, "an adult costs nothing");
        expect(Kids.cannotAcademy(kid) != null, "a future miner doesn't go to the Academy");
        expect(Kids.cannotClasses(kid) == null, "an adult can take extra classes");
        Kids.takeClasses(home, kid);
        expect(kid.classes, "extra classes taken");

        // Grown: a miner's pay follows the childhood, what they learned and the bad marks.
        expect(kid.healthDays > 0 && kid.health > 0f, "1.9.0: a kid's health is counted every day: " + kid.health);
        now += stage;
        Family.daily(half);
        int learned = Kids.training(kid), bad = Kids.badMarks(kid), q = kid.quality(), good = Kids.goodTraits(kid);
        float expected = Math.round(Family.WORKER_PAY * (1f + q * 0.5f) * (1f + learned * 0.25f)
                * (float) Math.pow(0.8, bad) * (1f + Kids.GOOD_TRAIT_BONUS * good));
        expect(!home.children().contains(kid) && Portfolio.get().adultKids().contains(kid) && kid.pay == expected,
                "a grown miner's pay: " + kid.pay + " (learned " + learned + ", bad " + bad + ")");

        // Skills: bad traits and a hard childhood.
        Child rough = new Child();
        rough.traits().add("adhd");
        rough.traits().add("asthma");
        rough.happySum = 10f;
        rough.happyDays = 1;
        List<String> off = Kids.badSkills(rough, true), adm = Kids.badSkills(rough, false);
        // 1.16.0 (LLS-46): ADHD and Asthma are no flaws: ADHD gives its mixed skills, Asthma none.
        expect(!off.contains("lls_adhd") && !off.contains("lls_weak_lungs") && off.contains("lls_timid")
                && off.contains("lls_hothead"), "a rough childhood: officer skills " + off);
        expect(!adm.contains("lls_slacker") && adm.contains("lls_wasteful") && adm.contains("lls_unpopular"),
                "a rough childhood: administrator skills " + adm);
        expect(Kids.neutralSkills(rough, true).equals(java.util.Arrays.asList("lls_adhd"))
                && Kids.neutralSkills(rough, false).equals(java.util.Arrays.asList("lls_big_ideas")),
                "ADHD gives Hyperfocus or Big ideas: " + Kids.neutralSkills(rough, true) + Kids.neutralSkills(rough, false));
        Child loner = new Child();
        loner.traits().add("loner");
        loner.traits().add("neet");
        expect(Kids.neutralSkills(loner, true).equals(java.util.Arrays.asList("lls_self_reliant", "lls_careful"))
                && Kids.neutralSkills(loner, false).equals(java.util.Arrays.asList("lls_independent", "lls_keeps_watch"))
                && Kids.badMarks(loner) == 0 && Kids.training(loner) == 0,
                "Loner and Homebody: mixed skills, no bad marks, training +1 -1: " + Kids.neutralSkills(loner, true));
        // 1.9.0: a sickly childhood adds Weak lungs / Wasteful and a bad mark; good traits give good skills.
        Child sick = new Child();
        sick.healthSum = 30f;
        sick.healthDays = 1;
        sick.happySum = 60f;
        sick.happyDays = 1;
        expect(Kids.badSkills(sick, true).contains("lls_weak_lungs") && Kids.badSkills(sick, false).contains("lls_wasteful")
                && Kids.badMarks(sick) == 1, "a sickly childhood: Weak lungs, Wasteful and one bad mark");
        Child bright = new Child();
        bright.traits().add("athletic");
        bright.traits().add("many_friends");
        bright.traits().add("adhd");
        expect(Kids.goodSkills(bright, true).equals(java.util.Arrays.asList("lls_fit", "lls_team_player"))
                && Kids.goodSkills(bright, false).equals(java.util.Arrays.asList("lls_hard_worker", "lls_beloved"))
                && !Kids.goodSkills(bright, true).contains("lls_adhd") && !Kids.badSkills(bright, true).contains("lls_adhd")
                && Kids.goodTraits(bright) == 2, "good traits give good skills: " + Kids.goodSkills(bright, true));
        Child wheezy = new Child();
        wheezy.traits().add("asthma");
        expect(Kids.healthOf(home, wheezy).health < Kids.healthOf(home, new Child()).health,
                "Asthma lowers a kid's health");
        rough.traits().add("book_reader");
        rough.lessons = 2;
        rough.bonds = 9;
        expect(Kids.training(rough) == 1 + 2 + 2, "training: book reader, 2 lessons, 9 days (2 points)");

        // Events: only for the kid's stage, deaths only where they can happen.
        Child baby = new Child();
        baby.id = "kid_events";
        baby.bornAt = now;
        baby.happiness = 50f;
        for (int i = 0; i < 500; i++) {
            Kids.Event e = Kids.pick(home, baby, new Random(i));
            expect(e != null && e.minStage <= Kids.BABY && Kids.BABY <= e.maxStage && !e.dies,
                    "a baby's event fits a baby and never kills: " + (e == null ? null : e.id));
        }
        // 1.8.2 (Andrzej): 1% over the childhood when raised well, 10% when raised badly.
        // 1.9.0: "raised" is happiness and health, half each.
        Child well = new Child();
        well.happySum = 90f;
        well.happyDays = 1;
        well.healthSum = 90f;
        well.healthDays = 1;
        Child badly = new Child();
        badly.happySum = 10f;
        badly.happyDays = 1;
        badly.healthSum = 10f;
        badly.healthDays = 1;
        Child middle = new Child();
        middle.happySum = 70f;
        middle.happyDays = 1;
        middle.healthSum = 30f;
        middle.healthDays = 1;
        double days = Family.growUpDays();
        double wellTotal = 1.0 - Math.pow(1.0 - Kids.dailyDeathChance(well), days);
        double badTotal = 1.0 - Math.pow(1.0 - Kids.dailyDeathChance(badly), days);
        expect(Math.abs(wellTotal - 0.01) < 1e-4 && Math.abs(badTotal - 0.10) < 1e-4,
                "dying over the whole childhood: raised well " + wellTotal + ", badly " + badTotal);
        expect(Math.abs(Kids.lifetimeDeathChance(middle) - 0.055f) < 1e-4f, "halfway raised: 5.5%");
        for (int st = Kids.BABY; st <= Kids.ADULT; st++) {
            Child k = new Child();
            k.bornAt = now - (long) (Kids.stageDays() * (st - 0.5f) * DAY);
            Kids.Event e = Kids.pickDeath(home, k, new Random(st));
            expect(e != null && e.dies && e.minStage <= st && st <= e.maxStage,
                    "a deadly event fits stage " + st + ": " + (e == null ? null : e.id));
        }
        Child doomed = new Child();
        doomed.id = "kid_doomed";
        doomed.name = "Doomed Junior";
        doomed.bornAt = now;
        home.children().add(doomed);
        Kids.Event fever = null;
        for (Kids.Event e : Kids.events()) if ("fever".equals(e.id)) fever = e;
        expect(fever != null && fever.dies, "kid_events.json has the fever");
        if (fever != null) {
            Kids.apply(home, doomed, fever);
            expect(!home.children().contains(doomed), "a deadly event takes the kid");
        }
    }

    private static MarketAPI market(FakeMarket f) {
        FactionAPI fac = faction(f.factionId);
        Map<String, Function<Object[], Object>> h = new HashMap<>();
        h.put("getId", a -> f.id);
        h.put("getName", a -> f.name);
        h.put("getSize", a -> f.size);
        h.put("getStabilityValue", a -> f.stability);
        h.put("getHazardValue", a -> f.hazard);
        h.put("hasCondition", a -> ("habitable".equals(a[0]) && f.habitable) || ("mild_climate".equals(a[0]) && f.mild)
                || f.conditions.contains(a[0]));
        h.put("getConditions", a -> {
            List<com.fs.starfarer.api.campaign.econ.MarketConditionAPI> out = new ArrayList<>();
            for (String c : f.conditions) {
                out.add(mock(com.fs.starfarer.api.campaign.econ.MarketConditionAPI.class, Map.of("getId", b -> c)));
            }
            return out;
        });
        CargoAPI openCargo = specialsCargo(f.openStock, Map.of());
        com.fs.starfarer.api.campaign.econ.SubmarketAPI open = mock(com.fs.starfarer.api.campaign.econ.SubmarketAPI.class,
                Map.of("getCargo", a -> openCargo));
        h.put("getSubmarket", a -> "open_market".equals(a[0]) ? open : null);
        h.put("getIndustries", a -> {
            List<com.fs.starfarer.api.campaign.econ.Industry> out = new ArrayList<>();
            for (Map.Entry<String, java.util.Set<String>> e : f.industries.entrySet()) {
                out.add(industry(e.getKey(), e.getValue(), f));
            }
            return out;
        });
        h.put("getIndustry", a -> f.industries.containsKey(a[0])
                ? industry((String) a[0], f.industries.get(a[0]), f) : null);
        h.put("hasIndustry", a -> f.industries.containsKey(a[0]));
        h.put("getFaction", a -> fac);
        h.put("getFactionId", a -> f.factionId);
        h.put("getAdmin", a -> f.admin);
        h.put("isInEconomy", a -> true);
        h.put("isPlayerOwned", a -> f.own);
        h.put("getTariff", a -> f.tariff);
        h.put("getStability", a -> f.stabilityStat);
        h.put("addTransientImmigrationModifier", a -> f.growth.add((MarketImmigrationModifier) a[0]));
        com.fs.starfarer.api.campaign.CommDirectoryAPI dir = mock(com.fs.starfarer.api.campaign.CommDirectoryAPI.class,
                Map.of("addPerson", a -> {
                    f.directory.add(a[0]);
                    f.agentsArrived++;
                    return "entry";
                }, "removePerson", a -> f.directory.remove(a[0])));
        h.put("getCommDirectory", a -> dir);
        MarketAPI m = mock(MarketAPI.class, h);
        markets.put(f.id, m);
        return m;
    }

    /**
     * A building stand-in (0.5.0): its id, its tags and its name (the id). 2.2.0: a building tagged "industry" is an
     * industry (a workplace); the market's deficits are reported by each building (Builds.appeal counts each good once).
     */
    private static com.fs.starfarer.api.campaign.econ.Industry industry(String id, java.util.Set<String> tags,
            FakeMarket f) {
        com.fs.starfarer.api.loading.IndustrySpecAPI spec = mock(com.fs.starfarer.api.loading.IndustrySpecAPI.class,
                Map.of("getTags", a -> tags));
        return mock(com.fs.starfarer.api.campaign.econ.Industry.class, Map.of(
                "getId", a -> id, "getSpec", a -> spec, "getCurrentName", a -> id,
                "isIndustry", a -> tags.contains("industry"), "isFunctional", a -> true,
                "getAllDeficit", a -> {
                    if (f.deficits == null) return null;
                    List<com.fs.starfarer.api.util.Pair<String, Integer>> out = new ArrayList<>();
                    for (String c : f.deficits) out.add(new com.fs.starfarer.api.util.Pair<>(c, 2));
                    return out;
                }));
    }

    /** A cargo that holds special items by id (0.4.0 furniture). */
    private static CargoAPI specialsCargo(Map<String, Float> items, Map<String, Function<Object[], Object>> more) {
        Map<String, Function<Object[], Object>> h = new HashMap<>(more);
        h.put("addSpecial", a -> items.merge(((com.fs.starfarer.api.campaign.SpecialItemData) a[0]).getId(),
                (Float) a[1], Float::sum));
        h.put("getQuantity", a -> a[1] instanceof com.fs.starfarer.api.campaign.SpecialItemData
                ? items.getOrDefault(((com.fs.starfarer.api.campaign.SpecialItemData) a[1]).getId(), 0f) : 0f);
        h.put("removeItems", a -> {
            if (a[1] instanceof com.fs.starfarer.api.campaign.SpecialItemData) {
                items.merge(((com.fs.starfarer.api.campaign.SpecialItemData) a[1]).getId(), -(Float) a[2], Float::sum);
            }
            return null;
        });
        return mock(CargoAPI.class, h);
    }

    @SuppressWarnings("unchecked")
    private static <T> T mock(Class<T> type, Map<String, Function<Object[], Object>> handlers) {
        InvocationHandler ih = (proxy, method, args) -> {
            Function<Object[], Object> fn = handlers.get(method.getName());
            if (fn != null) {
                Object r = fn.apply(args == null ? new Object[0] : args);
                if (method.getReturnType() == void.class) return null;
                if (r == null || method.getReturnType().isInstance(r) || method.getReturnType().isPrimitive()) {
                    return r == null ? fallback(method.getReturnType()) : r;
                }
                return fallback(method.getReturnType());
            }
            if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
            if ("equals".equals(method.getName())) return proxy == args[0];
            if ("toString".equals(method.getName())) return type.getSimpleName() + " stand-in";
            return fallback(method.getReturnType());
        };
        return (T) Proxy.newProxyInstance(RuntimeCheck.class.getClassLoader(), new Class<?>[] {type}, ih);
    }

    private static Object fallback(Class<?> t) {
        if (t == boolean.class) return false;
        if (t == int.class) return 0;
        if (t == long.class) return 0L;
        if (t == float.class) return 0f;
        if (t == double.class) return 0d;
        if (t == List.class || t == Collection.class) return new ArrayList<>();
        if (t == Map.class) return new HashMap<>();
        return null;
    }
}
