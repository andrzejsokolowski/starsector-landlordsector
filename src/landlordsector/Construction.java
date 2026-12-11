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
