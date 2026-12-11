package landlordsector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.0.0: what the save keeps about construction (Builds has the rules): your build crews, the company on each, every
 * home ordered, the building companies in the sector and the families looking for a home on your colonies.
 */
public class Construction {

    /** Build crews you have, 1 to BuildTable.maxCrews(). */
    public int crews = 1;
    /** The company on each crew, by crew index; missing or null is the local builders. */
    public List<String> crewCompany;
    /** Every home ordered and not finished, all queues together, in order. */
    public List<Order> orders;
    /** Building companies placed in the sector, by id. */
    public Map<String, Builders.State> companies;
    /** Families looking for a home, by colony market id. */
    public Map<String, Integer> families;
    /**
     * 2.2.0: homes families bought from you, by colony market id and then the building they sit next to, so they keep
     * taking up that building's housing slots. Null on older saves (homes sold before 2.2.0 take no slot).
     */
    public Map<String, Map<String, Integer>> npcSlots;
    /**
     * 2.3.0 area upgrades built, by colony market id and then the building they sit next to ("none" for the residential
     * area). Null on older saves.
     */
    public Map<String, Map<String, List<String>>> areas;
    /** 2.3.0: homes each company (builders.json id, "local") has built for you, for its loyalty level. */
    public Map<String, Integer> companyHomes;
    /** 2.3.0: rival offers for your companies, by company id: pay before the deadline or the company leaves. */
    public Map<String, Offer> offers;

    /** 2.3.0: a rival trying to hire away one of your companies. */
    public static class Offer {
        public String companyId;
        /** What keeping the company costs. */
        public float amount;
        /** When the offer came (they leave BuilderDefs.rivalDays later if you have not paid). */
        public long since;
    }
    public long nextOrderId = 1;
    /** Last month: homes sold to families and what they paid. */
    public int lastSold;
    public float lastSales;

    public List<String> crewCompany() {
        if (crewCompany == null) crewCompany = new ArrayList<>();
        while (crewCompany.size() < crews) crewCompany.add(null);
        return crewCompany;
    }

    public List<Order> orders() {
        if (orders == null) orders = new ArrayList<>();
        return orders;
    }

    public Map<String, Builders.State> companies() {
        if (companies == null) companies = new HashMap<>();
        return companies;
    }

    public Map<String, Integer> families() {
        if (families == null) families = new HashMap<>();
        return families;
    }

    public int families(String marketId) {
        Integer n = families().get(marketId);
        return n == null ? 0 : Math.max(0, n);
    }

    public Map<String, Map<String, Integer>> npcSlots() {
        if (npcSlots == null) npcSlots = new HashMap<>();
        return npcSlots;
    }

    /** The families' homes on this colony by the building they sit next to. */
    public Map<String, Integer> npcSlots(String marketId) {
        return npcSlots().computeIfAbsent(marketId, k -> new HashMap<>());
    }

    public Map<String, Map<String, List<String>>> areas() {
        if (areas == null) areas = new HashMap<>();
        return areas;
    }

    /** The area upgrades built next to this building on this colony (the raw id, not checked against the colony). */
    public List<String> areas(String marketId, String neighborId) {
        Map<String, List<String>> m = areas().get(marketId);
        List<String> l = m == null ? null : m.get(neighborId);
        return l == null ? java.util.Collections.emptyList() : l;
    }

    public void addArea(String marketId, String neighborId, String areaId) {
        List<String> l = areas().computeIfAbsent(marketId, k -> new HashMap<>()).computeIfAbsent(neighborId,
                k -> new ArrayList<>());
        if (!l.contains(areaId)) l.add(areaId);
    }

    public Map<String, Integer> companyHomes() {
        if (companyHomes == null) companyHomes = new HashMap<>();
        return companyHomes;
    }

    public int companyHomes(String companyId) {
        Integer n = companyHomes().get(companyId);
        return n == null ? 0 : n;
    }

    public Map<String, Offer> offers() {
        if (offers == null) offers = new HashMap<>();
        return offers;
    }

    /** The company on this crew: its builders.json id, "local" for the local builders. */
    public String companyOf(int crew) {
        if (crew < 0 || crew >= crews) return landlordsector.data.BuilderDefs.LOCAL;
        String id = crewCompany().get(crew);
        return id == null || landlordsector.data.BuilderDefs.get(id) == null ? landlordsector.data.BuilderDefs.LOCAL
                : id;
    }

    /** This crew's queue, first in line first. */
    public List<Order> queue(int crew) {
        List<Order> out = new ArrayList<>();
        for (Order o : orders()) if (o.crew == crew) out.add(o);
        return out;
    }

    public String newOrderId() {
        return "lls_build_" + (nextOrderId++);
    }
}
