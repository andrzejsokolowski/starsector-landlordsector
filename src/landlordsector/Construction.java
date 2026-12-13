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

    /**
     * 2.0.0 to 2.6.0 build crews and the company on each. Unused since 2.7.0 (the author: "you should be able to hire
     * every single building company at once and choose from them freely when building a home"); kept so older saves
     * load. Every hired company now works its own queue ({@link #queue(Order)}).
     */
    public int crews = 1;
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
    /**
     * 2.3.0 rival offers, removed in 2.4.0 (the author: "Once a group is your contractor, they never leave"). Unused; the
     * field and class stay only so a 2.3.0 save that has one still loads.
     */
    public Map<String, Offer> offers;

    /** 2.3.0 rival offer (unused since 2.4.0, kept for loading). */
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

    /** A company id that is in builders.json, else "local" (a removed mod's company counts as the local builders). */
    public static String company(String companyId) {
        return companyId == null || landlordsector.data.BuilderDefs.get(companyId) == null
                ? landlordsector.data.BuilderDefs.LOCAL : companyId;
    }

    /**
     * 2.7.0: the queue an order waits in. Each hired company builds one thing at a time anywhere; the local builders
     * build one thing at a time on each colony.
     */
    public static String queueKey(String companyId, String marketId) {
        String id = company(companyId);
        return landlordsector.data.BuilderDefs.LOCAL.equals(id) ? id + "@" + marketId : id;
    }

    /** The queue of this company (on this colony, for the local builders), first in line first. */
    public List<Order> queue(String companyId, String marketId) {
        return queueOf(queueKey(companyId, marketId));
    }

    /** The queue this order is in. */
    public List<Order> queue(Order o) {
        return queueOf(queueKey(o.companyId, o.marketId));
    }

    private List<Order> queueOf(String key) {
        List<Order> out = new ArrayList<>();
        for (Order o : orders()) if (key.equals(queueKey(o.companyId, o.marketId))) out.add(o);
        return out;
    }

    /** Every queue with something in it, in order of their first order. */
    public List<List<Order>> queues() {
        java.util.LinkedHashMap<String, List<Order>> map = new java.util.LinkedHashMap<>();
        for (Order o : orders()) map.computeIfAbsent(queueKey(o.companyId, o.marketId), k -> new ArrayList<>()).add(o);
        return new ArrayList<>(map.values());
    }

    public String newOrderId() {
        return "lls_build_" + (nextOrderId++);
    }
}
