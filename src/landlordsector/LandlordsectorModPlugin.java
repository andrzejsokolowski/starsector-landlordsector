package landlordsector;

import java.awt.Color;
import java.util.Random;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;

import java.util.Map;

import landlordsector.data.ConditionTable;
import landlordsector.data.FinderDefs;
import landlordsector.data.HouseTraits;
import landlordsector.data.TenantEvents;
import landlordsector.data.TenantTraits;
import landlordsector.manage.RealEstatePage;
import oddiszcommons.manage.Manage;

public class LandlordsectorModPlugin extends BaseModPlugin {

    @Override
    public void onApplicationLoad() throws Exception {
        TierTable.load(Global.getSettings().getMergedJSON(TierTable.PATH));
        Art.load(Global.getSettings().getMergedJSON(Art.PATH));
        ConditionTable.load(Global.getSettings().getMergedJSON(ConditionTable.PATH));
        HouseTraits.load(Global.getSettings().getMergedJSON(HouseTraits.PATH));
        TenantTraits.load(Global.getSettings().getMergedJSON(TenantTraits.PATH));
        TenantEvents.load(Global.getSettings().getMergedJSON(TenantEvents.PATH));
        FinderDefs.load(Global.getSettings().getMergedJSON(FinderDefs.PATH));
        landlordsector.data.Names.load(Global.getSettings().getMergedJSON(landlordsector.data.Names.PATH));
        landlordsector.data.Upgrades.load(Global.getSettings().getMergedJSON(landlordsector.data.Upgrades.PATH));
        // 2.10.0: home effects for other mods' furniture (From Zero) stay only for pieces that mod really has.
        int linked = landlordsector.data.Upgrades.linkItems(item -> {
            try {
                com.fs.starfarer.api.campaign.SpecialItemSpecAPI spec = Global.getSettings().getSpecialItemSpec(item);
                return spec == null ? null : spec.getName();
            } catch (RuntimeException e) {
                return null;
            }
        });
        Global.getLogger(LandlordsectorModPlugin.class).info("Landlordsector: home effects for " + linked
                + " pieces of other mods' furniture");
        landlordsector.data.Levels.load(Global.getSettings().getMergedJSON(landlordsector.data.Levels.PATH));
        landlordsector.data.Environment.load(
                Global.getSettings().getMergedJSON(landlordsector.data.Environment.PATH));
        landlordsector.data.Services.load(Global.getSettings().getMergedJSON(landlordsector.data.Services.PATH));
        landlordsector.data.Worlds.load(Global.getSettings().getMergedJSON(landlordsector.data.Worlds.PATH));
        Kids.load(Global.getSettings().getMergedJSON(Kids.EVENTS_PATH));
        landlordsector.data.BuildTable.load(Global.getSettings().getMergedJSON(landlordsector.data.BuildTable.PATH));
        landlordsector.data.BuilderDefs.load(
                Global.getSettings().getMergedJSON(landlordsector.data.BuilderDefs.PATH));
        landlordsector.data.Areas.load(Global.getSettings().getMergedJSON(landlordsector.data.Areas.PATH));
        // 2.5.0: with United Aurora Federation on, its Interplanetary Confectionery is built only with the Auroran builders
        // at Trusted (UafBakery). The class is named here only, and only while UAF is on.
        if (Global.getSettings().getModManager().isModEnabled("uaf")) {
            try {
                com.fs.starfarer.api.loading.IndustrySpecAPI spec = Global.getSettings().getIndustrySpec(UafBakery.INDUSTRY);
                // By name, so this class never loads UAF's without UAF.
                if (spec != null) spec.setPluginClass("landlordsector.UafBakery");
            } catch (Throwable t) {
                Global.getLogger(LandlordsectorModPlugin.class).warn("Landlordsector: UAF bakery permit not set up", t);
            }
        }
        Art.loadFurnitureIcons();
        // 2.9.0: the furniture storage is OddiszCommons's shared one; item tooltips say what a piece does in a home.
        HomeFurniture.register();
        Manage.addPage(Settings.MOD_ID, "Real estate", new Color(200, 170, 80), new RealEstatePage());
        // 1.16.0 (LLS-46, from Landlordsector Renewed): the family has its own page next to Real estate.
        Manage.addPage(landlordsector.manage.FamilyPage.PAGE_ID, "Family", new Color(200, 170, 80),
                new landlordsector.manage.FamilyPage());
        // 2.0.0 (the author: "a dedicated screen under manage that lets you pick a planet to build on").
        Manage.addPage(landlordsector.manage.ConstructionPage.PAGE_ID, "Construction", new Color(200, 170, 80),
                new landlordsector.manage.ConstructionPage());
    }

    @Override
    public void onGameLoad(boolean newGame) {
        Global.getSector().getListenerManager().addListener(new MonthlyTick(), true);
        HomeownerScript.install();
        Global.getSector().addTransientScript(new TenantDaily());
        // 1.4.0: free storage where you own a home.
        Global.getSector().addTransientListener(new FreeStorage.Listener());
        FreeStorage.unlockAll();
        Global.getSector().addTransientListener(new FamilyListener());
        FurnitureSources.install();
        repairArtPaths();
        Portfolio p = Portfolio.get();
        Random random = new Random();
        Agents.update(random, !p.agentsSeeded);
        p.agentsSeeded = true;
        Finders.place(random);
        p.findersSeeded = true;
        Builders.place(random);
        upgradeTo200(p);
        upgradeTo030(p, random);
        upgradeTo040(p);
        upgradeTo050(p, random);
        upgradeTo060(p);
        upgradeTo080(p);
        upgradeTo101(p);
        upgradeTo1120(p);
        upgradeTo1130(p);
        Family.marryEveryPartner();
        // 1.8.0: kids from older saves get their stage (and babies lose the traits they were born with).
        for (Property home : p.properties()) {
            for (Child c : new java.util.ArrayList<>(home.children())) {
                Kids.migrate(home, c, random);
                Kids.refreshPortrait(c);
            }
        }
    }

    /**
     * 2.0.0: your colonies no longer list homes (you build them), so their lists from older saves go, and every colony
     * of yours starts with no families looking (they arrive month by month). Public for the headless check.
     */
    public static void upgradeTo200(Portfolio p) {
        if (p.upgraded200) return;
        p.upgraded200 = true;
        p.listings().entrySet().removeIf(e -> {
            com.fs.starfarer.api.campaign.econ.MarketAPI m = Global.getSector().getEconomy().getMarket(e.getKey());
            return m != null && MarketRules.isOwn(m);
        });
        p.construction();
    }

    /**
     * 1.12.0 (LLS-33): tenants already living in your homes sign the home's lease (12 months) at the rent they pay
     * now, so leases show up at once. Public for the headless check.
     */
    public static void upgradeTo1120(Portfolio p) {
        if (p.upgraded1120) return;
        p.upgraded1120 = true;
        for (Property pr : p.properties()) {
            if (pr.tenant == null || pr.tenant.isPartner() || pr.playerHome || pr.tenant.leaseEnd != 0L) continue;
            Leases.start(pr, pr.tenant);
        }
    }

    /**
     * 1.13.0 (LLS-43): "No lease" is gone. A tenant who lived here without a lease has an open-ended one, and a home
     * set to No lease signs 12 months with the next tenant. Public for the headless check.
     */
    public static void upgradeTo1130(Portfolio p) {
        if (p.upgraded1130) return;
        p.upgraded1130 = true;
        for (Property pr : p.properties()) {
            if (pr.leaseSet && pr.leaseTerm <= 0) pr.leaseTerm = Leases.DEFAULT_MONTHS;
            Tenant t = pr.tenant;
            if (t == null || t.isPartner() || pr.playerHome || t.leaseEnd != 0L) continue;
            t.openEnded = true;
        }
    }

    /**
     * 1.0.1: services that are no longer in services.json (Andrzej: remove "night watchman") are cancelled on load.
     * Public for the headless check.
     */
    public static void upgradeTo101(Portfolio p) {
        for (Property pr : p.properties()) {
            java.util.Iterator<String> it = pr.services().iterator();
            while (it.hasNext()) {
                String id = it.next();
                if (landlordsector.data.Services.get(id) != null) continue;
                // 1.3.0 (Andrzej: no log for things removed during development).
                it.remove();
            }
        }
    }

    /**
     * 0.8.0: every market's homes for sale are rolled again once, so old saves get the bigger lists, estates from size
     * 6 and each world's own mix at once instead of after the 90-day refresh. Public for the headless check.
     */
    public static void upgradeTo080(Portfolio p) {
        if (p.upgraded080 && p.upgraded081) return;
        // 0.8.1: once more, so saves already on 0.8.0 get each world's lore traits on its homes for sale.
        p.listings().clear();
        p.upgraded080 = true;
        p.upgraded081 = true;
    }

    /** 0.6.0: the old screening service flag becomes the screening service. Public for the headless check. */
    public static void upgradeTo060(Portfolio p) {
        for (Property pr : p.properties()) {
            if (!pr.screeningService) continue;
            pr.screeningService = false;
            if (!pr.services().contains(landlordsector.data.Services.SCREENING)) {
                pr.services().add(landlordsector.data.Services.SCREENING);
            }
        }
    }

    /**
     * 0.5.0: homes get the building they sit next to, renovations still being built finish (upgrades are instant
     * now), and every market's homes for sale are rolled again so they have neighbours and the new counts (one home
     * per point of market size). Public for the headless check.
     */
    public static void upgradeTo050(Portfolio p, Random random) {
        for (Property pr : p.properties()) {
            if (pr.neighbor == null) {
                com.fs.starfarer.api.campaign.econ.MarketAPI m = pr.market();
                pr.neighbor = m != null ? Surroundings.roll(m, random) : landlordsector.data.Environment.NOTHING;
            }
            TenantDaily.finishWork(pr);
            // Renovation slots are gone: nothing to trim. Two of the same furniture in one home: one goes to storage.
            java.util.Set<String> seen = new java.util.HashSet<>();
            java.util.Iterator<Installed> it = pr.upgrades().iterator();
            while (it.hasNext()) {
                Installed i = it.next();
                if (!i.furniture) continue;
                if (!seen.add(i.id)) {
                    it.remove();
                    HomeFurniture.store(i.id, 1);
                }
            }
        }
        if (!p.upgraded050) {
            p.listings().clear();
            p.upgraded050 = true;
        }
        for (Map.Entry<String, MarketListings> e : p.listings().entrySet()) {
            com.fs.starfarer.api.campaign.econ.MarketAPI m = Global.getSector().getEconomy().getMarket(e.getKey());
            for (Listing l : e.getValue().list()) {
                if (l.neighbor == null) {
                    l.neighbor = m != null ? Surroundings.roll(m, random) : landlordsector.data.Environment.NOTHING;
                }
            }
        }
    }

    /**
     * 0.4.0: house traits that became renovations (Toasty, Air-conditioned, Renovated, Fortified, Barred, Shielded,
     * Poolside) move from a home's traits to its installed upgrades, same id, already built. Works for any id that is
     * no longer a trait but is an upgrade, so later moves need no new code. Public for the headless check.
     */
    public static void upgradeTo040(Portfolio p) {
        for (Property pr : p.properties()) {
            java.util.Iterator<String> it = pr.traits().iterator();
            while (it.hasNext()) {
                String id = it.next();
                if (HouseTraits.isTrait(id) || landlordsector.data.Upgrades.get(id) == null) continue;
                it.remove();
                if (!pr.has(id)) pr.upgrades().add(Installed.done(id));
            }
        }
        for (MarketListings ml : p.listings().values()) {
            for (Listing l : ml.list()) {
                if (l.traits == null) continue;
                java.util.Iterator<String> it = l.traits.iterator();
                while (it.hasNext()) {
                    String id = it.next();
                    if (HouseTraits.isTrait(id) || landlordsector.data.Upgrades.get(id) == null) continue;
                    it.remove();
                    if (l.upgrades == null) l.upgrades = new java.util.ArrayList<>();
                    if (!l.upgrades.contains(id)) l.upgrades.add(id);
                }
            }
        }
    }

    @Override
    public void beforeGameSave() {
        HomeownerScript.beforeSave();
    }

    @Override
    public void afterGameSave() {
        HomeownerScript.afterSave();
    }

    /**
     * Saves from before 0.3.0: homes and listings roll their house traits, and homes that were rented
     * get a tenant of their own (they all counted as rented then).
     */
    private static void upgradeTo030(Portfolio p, Random random) {
        for (Property pr : p.properties()) {
            com.fs.starfarer.api.campaign.econ.MarketAPI m = pr.market();
            if (pr.traits == null) {
                Climate c = climate(pr.climateId);
                pr.traits = HouseTraits.roll(Tenants.conditions(m), c.id, c == Climate.STATION, pr.tier().index,
                        random);
            }
            if (pr.name == null) pr.name = landlordsector.data.Names.make(pr.tierId, pr.traits, random);
            if (!p.tenantsMigrated && pr.tenant == null && !pr.condemned && m != null) {
                pr.tenant = Tenants.create(m.getFactionId(), m, 1f, true, "advert", random);
                pr.addLog(pr.tenant.name + " was already living here.");
            }
        }
        p.tenantsMigrated = true;
        for (Map.Entry<String, MarketListings> e : p.listings().entrySet()) {
            com.fs.starfarer.api.campaign.econ.MarketAPI m = Global.getSector().getEconomy().getMarket(e.getKey());
            // Never more homes for sale than the market has room for (0.5.0: one per point of size).
            if (m != null) {
                java.util.List<Listing> list = e.getValue().list();
                while (list.size() > MarketRules.housingSlots(m)) list.remove(list.size() - 1);
            }
            for (Listing l : e.getValue().list()) {
                if (l.traits == null) {
                    Tier t = TierTable.get(l.tierId);
                    Climate c = climate(l.climateId);
                    l.traits = HouseTraits.roll(Tenants.conditions(m), c.id, c == Climate.STATION,
                            t == null ? 0 : t.index, random);
                }
                if (l.name == null) l.name = landlordsector.data.Names.make(l.tierId, l.traits, random);
            }
        }
    }

    /**
     * A picture dropped from art.json since the save was made gets a fresh one from the same tier, and a home
     * still showing the tier's placeholder gets its planet type's own picture once one exists (0.4.2).
     */
    private static void repairArtPaths() {
        Random random = new Random();
        Portfolio p = Portfolio.get();
        for (Property pr : p.properties()) {
            PlanetType type = pr.market() != null ? PlanetType.of(pr.market()) : PlanetType.fromClimate(pr.climateId);
            pr.artPath = repairedArt(pr.tierId, pr.artPath, type, random);
        }
        for (Map.Entry<String, MarketListings> e : p.listings().entrySet()) {
            com.fs.starfarer.api.campaign.econ.MarketAPI m = Global.getSector().getEconomy().getMarket(e.getKey());
            for (Listing l : e.getValue().list()) {
                PlanetType type = m != null ? PlanetType.of(m) : PlanetType.fromClimate(l.climateId);
                l.artPath = repairedArt(l.tierId, l.artPath, type, random);
            }
        }
    }

    static String repairedArt(String tierId, String path, PlanetType type, Random random) {
        if (!Art.isKnown(path) || (Art.isDefault(tierId, path) && Art.hasOwn(tierId, type))) {
            return Art.pick(tierId, type, random);
        }
        return path;
    }

    private static Climate climate(String id) {
        for (Climate c : Climate.values()) if (c.id.equals(id)) return c;
        return Climate.HOSTILE;
    }
}
