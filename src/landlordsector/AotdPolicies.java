package landlordsector;

import data.scripts.managers.AoTDFactionManager;

/**
 * 2.4.0: AoTD Seats of Power is optional. This class is the only one that names its classes, and it is only used while
 * the mod is on ({@link Builds#colonyBuildSpeed} checks first).
 */
final class AotdPolicies {

    /** The Seats of Power policy "Rapid Industrialization": industries build 50% faster. */
    static final String RAPID = "aotd_rapid";

    private AotdPolicies() {
    }

    /** True when the player's faction has this policy on. */
    static boolean enabled(String policyId) {
        AoTDFactionManager m = AoTDFactionManager.getInstance();
        return m != null && m.doesHavePolicyEnabled(policyId);
    }
}
