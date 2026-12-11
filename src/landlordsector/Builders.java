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
 * company can work one of your build crews.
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

    /** The companies you can put on a crew: the local builders first, then the ones you hired. */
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

    /** "Waits on Sindria", "Works for you", or "Not in this sector". */
    public static String where(BuilderDefs.Def d) {
        if (d.isLocal() || isHired(d.id)) return "Works for you";
        State s = byFlag(d.id);
        MarketAPI m = s != null ? Global.getSector().getEconomy().getMarket(s.marketId) : null;
        if (m == null) return "Not in this sector";
        return "Hire on " + m.getName() + " for " + Misc.getDGSCredits(d.hire);
    }
}
