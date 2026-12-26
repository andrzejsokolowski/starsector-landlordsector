package landlordsector;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.apache.log4j.Logger;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CommDirectoryAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.PersonImportance;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.impl.campaign.ids.Voices;
import com.fs.starfarer.api.util.Misc;

import landlordsector.data.FinderDefs;

/**
 * Tenant finders: unique people from finders.json, each waiting in one comm directory of their faction
 * until the player hires them. Hired finders work from the Manage page: a search takes some days and
 * brings back screened tenants into the player's tenant pool.
 */
public final class Finders {

    public static final String FLAG = "$lls_finder";
    public static final String POST = "lls_tenant_finder";
    private static final Logger log = Global.getLogger(Finders.class);

    private Finders() {
    }

    /** One finder in this save. */
    public static class State {
        public String id;
        public PersonAPI person;
        public String marketId;
        public boolean hired;
        public boolean searching;
        public long searchStartedAt;

        public FinderDefs.Def def() {
            return FinderDefs.get(id);
        }

        /** Days left on the current search, 0 when idle or done. */
        public float daysLeft() {
            FinderDefs.Def d = def();
            if (!searching || d == null) return 0f;
            return Math.max(0f, d.days - Global.getSector().getClock().getElapsedDaysSince(searchStartedAt));
        }
    }

    /**
     * Puts every headhunter in the comm directory of their own market (headhunters.json). One whose market
     * is not in this game (New Aurora without United Aurora Federation) does not appear. Headhunters from
     * older versions that are no longer in the file are taken away, unless the player hired them.
     */
    public static void place(Random random) {
        Map<String, State> states = Portfolio.get().finders();
        java.util.Iterator<Map.Entry<String, State>> old = states.entrySet().iterator();
        while (old.hasNext()) {
            State s = old.next().getValue();
            if (FinderDefs.get(s.id) != null) continue;
            leave(s);
            old.remove();
        }
        for (FinderDefs.Def d : FinderDefs.all()) {
            State s = states.get(d.id);
            // 2.6.0: their own painted portrait, kept up to date on every load.
            if (s != null && s.person != null) portrait(d, s.person);
            if (s != null && s.hired) continue;
            MarketAPI m = homeMarket(d);
            if (s != null && m != null && m.getId().equals(s.marketId) && s.person != null) continue;
            if (s != null) {
                leave(s);
                states.remove(d.id);
            }
            if (m == null) continue;
            State n = arrive(d, m, random);
            if (n != null) states.put(d.id, n);
        }
    }

    /** 2.6.0: the settings.json graphics category with each headhunter's painted portrait, keyed by their id. */
    public static final String PORTRAITS = "lls_headhunter_portraits";

    /**
     * 2.6.0 (the author: "generate a custom image for each unique headhunter because they are unique"): their painted
     * portrait (settings.json {@link #PORTRAITS}), else the file's "portrait", else the faction's random one stays.
     */
    static void portrait(FinderDefs.Def d, PersonAPI p) {
        String path = null;
        try {
            path = Global.getSettings().getSpriteName(PORTRAITS, d.id);
        } catch (Throwable ignored) {
            // No painted portrait for this one.
        }
        if (path == null || path.isEmpty()) path = d.portrait;
        if (path != null && !path.isEmpty()) p.setPortraitSprite(path);
    }

    /** The headhunter's market: by id first, then by name. Null when it is not in this game or not settled. */
    public static MarketAPI homeMarket(FinderDefs.Def d) {
        for (String id : d.markets) {
            MarketAPI m = Global.getSector().getEconomy().getMarket(id);
            if (usable(m)) return m;
        }
        for (MarketAPI m : Global.getSector().getEconomy().getMarketsCopy()) {
            if (!usable(m) || m.getName() == null) continue;
            for (String name : d.names) if (name.equalsIgnoreCase(m.getName())) return m;
        }
        return null;
    }

    private static boolean usable(MarketAPI m) {
        return m != null && m.isInEconomy() && !m.isPlanetConditionMarketOnly();
    }

    private static State arrive(FinderDefs.Def d, MarketAPI m, Random random) {
        try {
            FactionAPI faction = m.getFaction();
            if (faction == null) return null;
            PersonAPI p = faction.createRandomPerson(random);
            if (p == null) return null;
            FullName.Gender g = "male".equals(d.gender) ? FullName.Gender.MALE
                    : ("female".equals(d.gender) ? FullName.Gender.FEMALE : p.getGender());
            if (g != p.getGender() && g != FullName.Gender.ANY) {
                PersonAPI q = faction.createRandomPerson(g, random);
                if (q != null) p = q;
            }
            p.setName(new FullName(d.first, d.last, p.getGender()));
            portrait(d, p);
            p.setRankId(POST);
            p.setPostId(POST);
            p.setVoice(Voices.BUSINESS);
            p.setImportance(PersonImportance.HIGH);
            p.getMemoryWithoutUpdate().set(FLAG, d.id);
            p.getMemoryWithoutUpdate().set("$lls_isFinder", true);
            p.getMemoryWithoutUpdate().set("$lls_finderPitch", d.pitch);
            p.getMemoryWithoutUpdate().set("$lls_finderFee", Misc.getDGSCredits(d.hire));
            p.setMarket(m);
            m.addPerson(p);
            CommDirectoryAPI dir = m.getCommDirectory();
            if (dir != null) dir.addPerson(p);
            State s = new State();
            s.id = d.id;
            s.person = p;
            s.marketId = m.getId();
            return s;
        } catch (Throwable t) {
            log.warn("Landlordsector: headhunter " + d.id + " could not be placed on " + m.getId(), t);
            return null;
        }
    }

    private static void leave(State s) {
        MarketAPI m = Global.getSector().getEconomy().getMarket(s.marketId);
        if (m == null || s.person == null) return;
        try {
            CommDirectoryAPI dir = m.getCommDirectory();
            if (dir != null) dir.removePerson(s.person);
            m.removePerson(s.person);
        } catch (Throwable t) {
            log.warn("Landlordsector: headhunter " + s.id + " could not be removed", t);
        }
    }

    public static State byFlag(String finderId) {
        return finderId == null ? null : Portfolio.get().finders().get(finderId);
    }

    public static List<State> hired() {
        List<State> out = new ArrayList<>();
        for (FinderDefs.Def d : FinderDefs.all()) {
            State s = Portfolio.get().finders().get(d.id);
            if (s != null && s.hired) out.add(s);
        }
        return out;
    }

    /** Null when hired, or the reason not. */
    public static String hire(State s) {
        FinderDefs.Def d = s == null ? null : s.def();
        if (d == null) return "Nobody to hire.";
        if (s.hired) return d.name() + " already works for you.";
        if (Actions.credits() < d.hire) return "Not enough credits.";
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(d.hire);
        s.hired = true;
        leave(s);
        return null;
    }

    /** Null when the search started, or the reason not. */
    public static String startSearch(State s) {
        FinderDefs.Def d = s == null ? null : s.def();
        if (d == null || !s.hired) return "That headhunter does not work for you.";
        if (s.searching) return d.name() + " is already searching.";
        if (Actions.credits() < d.search) return "Not enough credits for the search.";
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(d.search);
        s.searching = true;
        s.searchStartedAt = Global.getSector().getClock().getTimestamp();
        return null;
    }

    /** Finished searches put their tenants in the pool. Called once a day. */
    public static void deliver(Random random) {
        for (State s : hired()) {
            FinderDefs.Def d = s.def();
            if (!s.searching || d == null || s.daysLeft() > 0f) continue;
            s.searching = false;
            for (int i = 0; i < d.tenants; i++) {
                Tenant t = Tenants.create(d.profile, null, d.best ? 0f : d.badTraits, true, d.id, random,
                        d.wealthShift, d.traitBoost);
                if (d.best) best(t);
                Portfolio.get().tenantPool().add(t);
            }
            // 1.15.0: the headhunters you have used (an achievement).
            if (!Portfolio.get().headhuntersUsed().contains(d.id)) Portfolio.get().headhuntersUsed().add(d.id);
            Feats.atLeast("headhunters", Portfolio.get().headhuntersUsed().size());
            String found = d.name() + " found " + d.tenants + (d.tenants == 1 ? " tenant" : " tenants");
            Notify.news(found + ". They wait in your tenant pool on the Landlordsector tab.", found, true);
        }
    }

    /**
     * 2.7.0 (the author: Sephira's "always going to be the best guys", Byzantium "should always find the best guy for a
     * big estate"): the top wealth and no bad traits, unless Rule Book asks for bad traits only.
     */
    static void best(Tenant t) {
        t.wealth = TenantRules.MAX_WEALTH;
        if (RuleHooks.onlyBadTraits() || t.traits == null) return;
        t.traits.removeIf(id -> {
            landlordsector.data.TenantTraits.Def d = landlordsector.data.TenantTraits.get(id);
            return d != null && Boolean.FALSE.equals(d.good);
        });
    }
}
