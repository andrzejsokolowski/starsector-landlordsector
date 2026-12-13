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

import landlordsector.data.BuilderDefs;

/**
 * 2.0.0 building companies (the author: "hire companies across the sector to fill out your build queues ... They would
 * work kinda like headhunters"): one person each, in the comm directory of their own market until hired. A hired
 * company works for you (2.7.0: all you hired at once).
 */
public final class Builders {

    public static final String FLAG = "$lls_builder";
    public static final String POST = "lls_builder";
    private static final Logger log = Global.getLogger(Builders.class);

    private Builders() {
    }

    /** One company in this save. */
    public static class State {
        public String id;
        public PersonAPI person;
        public String marketId;
        public boolean hired;

        public BuilderDefs.Def def() {
            return BuilderDefs.get(id);
        }
    }

    /** Puts every company not yet hired in its market's comm directory; companies no longer in the file leave. */
    public static void place(Random random) {
        Map<String, State> states = Portfolio.get().construction().companies();
        java.util.Iterator<Map.Entry<String, State>> old = states.entrySet().iterator();
        while (old.hasNext()) {
            State s = old.next().getValue();
            BuilderDefs.Def d = BuilderDefs.get(s.id);
            if (d != null && !d.isLocal()) continue;
            leave(s);
            old.remove();
        }
        for (BuilderDefs.Def d : BuilderDefs.all()) {
            State s = states.get(d.id);
            if (s != null && s.hired) continue;
            // 2.5.0: a company hired through another mod's person (Sephira's Berrec) has no person of its own.
            if (d.via != null) continue;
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

    /** The company's market: by id first, then by name. Null when it is not in this game. */
    public static MarketAPI homeMarket(BuilderDefs.Def d) {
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

    private static State arrive(BuilderDefs.Def d, MarketAPI m, Random random) {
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
            p.setRankId(POST);
            p.setPostId(POST);
            p.setVoice(Voices.BUSINESS);
            p.setImportance(PersonImportance.HIGH);
            p.getMemoryWithoutUpdate().set(FLAG, d.id);
            p.getMemoryWithoutUpdate().set("$lls_isBuilder", true);
            p.getMemoryWithoutUpdate().set("$lls_builderName", d.name);
            p.getMemoryWithoutUpdate().set("$lls_builderPitch", d.pitch);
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
            log.warn("Landlordsector: building company " + d.id + " could not be placed on " + m.getId(), t);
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
            log.warn("Landlordsector: building company " + s.id + " could not be removed", t);
        }
    }

    public static State byFlag(String id) {
        return id == null ? null : Portfolio.get().construction().companies().get(id);
    }

    /** True for the local builders and for every company you hired. */
    public static boolean isHired(String id) {
        BuilderDefs.Def d = BuilderDefs.get(id);
        if (d == null) return false;
        if (d.isLocal()) return true;
        State s = byFlag(id);
        return s != null && s.hired;
    }

    /** The companies that work for you: the local builders first, then the ones you hired. */
    public static List<BuilderDefs.Def> pool() {
        List<BuilderDefs.Def> out = new ArrayList<>();
        out.add(BuilderDefs.local());
        for (BuilderDefs.Def d : BuilderDefs.all()) if (isHired(d.id)) out.add(d);
        return out;
    }

    /** Null when hired, or the reason not. */
    public static String hire(State s) {
        BuilderDefs.Def d = s == null ? null : s.def();
        if (d == null || d.isLocal()) return "Nobody to hire.";
        if (s.hired) return d.name + " already works for you.";
        if (Actions.credits() < d.hire) return "Not enough credits.";
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(d.hire);
        s.hired = true;
        leave(s);
        return null;
    }

    /**
     * 2.7.0, for the console (lls_company): this company works for you for free, without a visit. Null when done, or
     * why not.
     */
    public static String hireFree(BuilderDefs.Def d) {
        if (d == null || d.isLocal()) return "The local builders always work for you.";
        if (isHired(d.id)) return d.name + " already works for you.";
        if (homeMarket(d) == null) return d.name + ": their world is not in this game.";
        Map<String, State> states = Portfolio.get().construction().companies();
        State s = states.get(d.id);
        if (s == null) {
            s = new State();
            s.id = d.id;
            states.put(d.id, s);
        }
        s.hired = true;
        leave(s);
        return null;
    }

    /** "Waits on Sindria", "Works for you", or "Not in this sector". */
    public static String where(BuilderDefs.Def d) {
        if (d.isLocal() || isHired(d.id)) return "Works for you";
        if (d.via != null) {
            PersonAPI p = viaPerson(d);
            MarketAPI m = homeMarket(d);
            if (p == null || m == null) return "Not in this sector";
            return "Ask " + p.getNameString() + " on " + m.getName() + " (relationship " + Math.round(d.minRel * 100f)
                    + "+)";
        }
        State s = byFlag(d.id);
        MarketAPI m = s != null ? Global.getSector().getEconomy().getMarket(s.marketId) : null;
        if (m == null) return "Not in this sector";
        return "Hire on " + m.getName() + " for " + Misc.getDGSCredits(d.hire);
    }

    /**
     * 2.6.0 (the author: "Halcyon Habitats can be in light blue, Sindrian Housing Directorate can be on purple ..."):
     * the company's name color, its home world's faction color; the plain highlight for the local builders or when
     * the world is not in this game.
     */
    public static java.awt.Color color(BuilderDefs.Def d) {
        try {
            MarketAPI m = d == null || d.isLocal() ? null : homeMarket(d);
            if (m != null && m.getFaction() != null) return m.getFaction().getBaseUIColor();
        } catch (Throwable ignored) {
            // A stand-in market: the plain color.
        }
        return Misc.getHighlightColor();
    }

    // ---- 2.5.0: companies hired through another mod's person ----

    /** The person you ask to hire this company (Sephira Conclave's Berrec Lamarre), or null. */
    public static PersonAPI viaPerson(BuilderDefs.Def d) {
        if (d == null || d.via == null) return null;
        try {
            return Global.getSector().getImportantPeople().getPerson(d.via);
        } catch (Throwable t) {
            return null;
        }
    }

    /** Null when this company can be hired through this person now, or why not. */
    public static String cannotHireVia(BuilderDefs.Def d, PersonAPI person) {
        if (d == null || d.via == null || person == null || !d.via.equals(person.getId())) return "Nobody to hire.";
        if (isHired(d.id)) return d.name + " already works for you.";
        float rel = person.getRelToPlayer() != null ? person.getRelToPlayer().getRel() : 0f;
        if (rel < d.minRel - 0.0001f) {
            return person.getNameString() + " needs to trust you more first (relationship " + Math.round(d.minRel * 100f)
                    + ", now " + Math.round(rel * 100f) + ").";
        }
        if (Actions.credits() < d.hire) return "Not enough credits.";
        return null;
    }

    /** Hires a company through its person: pays and keeps its state as hired. Null when hired, or why not. */
    public static String hireVia(BuilderDefs.Def d, PersonAPI person) {
        String no = cannotHireVia(d, person);
        if (no != null) return no;
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(d.hire);
        State s = new State();
        s.id = d.id;
        MarketAPI m = homeMarket(d);
        s.marketId = m != null ? m.getId() : null;
        s.hired = true;
        Portfolio.get().construction().companies().put(d.id, s);
        return null;
    }
}
