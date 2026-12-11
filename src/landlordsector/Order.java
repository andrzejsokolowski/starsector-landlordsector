package landlordsector;

import java.util.ArrayList;
import java.util.List;

/** 2.0.0: one home ordered from a build crew. Saved in the portfolio's construction. */
public class Order {

    public String id;
    /** The crew (0 is the first) whose queue it is in. */
    public int crew;
    public String marketId;
    /** The colony's name when ordered, shown if the colony is gone. */
    public String marketName;
    public String tierId;
    /** The building it goes next to, or "none" for a residential area. */
    public String neighbor;
    /** construction.json finish and sale price ids. */
    public String finish;
    public String salePrice;
    /** The company that builds it (builders.json id, "local" for the local builders). */
    public String companyId;
    /** Upgrades built with the home, and furniture taken from your storage for it. */
    public List<String> upgrades;
    public List<String> furniture;
    /** Credits paid for it, all told, and the part of that for the upgrades. */
    public float cost;
    public float upgradeCost;
    /**
     * The share of the full value its upgrades add (RuleHooks.renovationPaid when ordered: Rule Book's cheap
     * renovations), null for all of it.
     */
    public Float upgradePaid;
    /** Days of work it needs, and days of work done so far. */
    public float work;
    public float done;
    public long orderedAt;

    public List<String> upgrades() {
        if (upgrades == null) upgrades = new ArrayList<>();
        return upgrades;
    }

    public List<String> furniture() {
        if (furniture == null) furniture = new ArrayList<>();
        return furniture;
    }

    public boolean started() {
        return done > 0f;
    }

    public Tier tier() {
        Tier t = TierTable.get(tierId);
        return t != null ? t : TierTable.all().get(0);
    }
}
