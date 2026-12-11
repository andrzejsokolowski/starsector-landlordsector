package landlordsector;

import com.fs.starfarer.api.impl.campaign.econ.impl.uaf_interdimensionalConfectionary;

/**
 * 2.5.0 (the author: "it would be nice if we can override the uaf rules to make it buildable only with the crew"):
 * United Aurora Federation's Interplanetary Confectionery, buildable only while the Auroran builders work for you at
 * Trusted. Everything else is UAF's own. The mod plugin swaps the building's class to this one only while UAF is on, so
 * this is the only class that names UAF's.
 */
public class UafBakery extends uaf_interdimensionalConfectionary {

    public static final String INDUSTRY = "uaf_bakery_branch";

    @Override
    public boolean isAvailableToBuild() {
        return Builds.unlocked(INDUSTRY);
    }

    @Override
    public String getUnavailableReason() {
        return Builds.unlockReason(INDUSTRY);
    }
}
