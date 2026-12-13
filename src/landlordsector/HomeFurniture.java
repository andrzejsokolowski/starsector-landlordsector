package landlordsector;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;

import landlordsector.data.Upgrades;
import landlordsector.ui.Canvas;
import landlordsector.ui.Tips;
import oddiszcommons.furniture.Furniture;

/**
 * 2.9.0 (the LLS ticket "Shared furniture with From Zero (Landlordsector side of FZ-48)"): the furniture storage is the
 * one OddiszCommons keeps for every mod ({@link Furniture}, sector persistent data {@code oddisz_furniture}), so a piece
 * goes into a home or From Zero's captain's cabin from the same storage. The pieces stay this mod's: the {@code lls_}
 * items, their icons and rows in {@code data/config/oddisz_commons/furniture.csv}, and {@link FurnitureSources}.
 *
 * <p>Here a piece is named by its upgrade id ({@code sofa}); the shared storage counts items ({@code lls_sofa}). The old
 * {@code Portfolio.furniture} map is no longer read.
 */
public final class HomeFurniture {

    /** The key of the "In a home" place in the item tooltips. */
    public static final String PLACE_KEY = "landlordsector_home";

    private HomeFurniture() {
    }

    /** Called once from onApplicationLoad: every piece's item tooltip says what it does in a home. */
    public static void register() {
        Furniture.addPlace(PLACE_KEY, HomeFurniture::describe);
    }

    /** The "In a home" lines of a piece's item tooltip (what the item tooltip showed before 2.9.0). */
    static boolean describe(String itemId, TooltipMakerAPI tooltip, float pad) {
        Upgrades.Def d = Upgrades.byItem(itemId);
        if (d == null) return false;
        List<String[]> lines = Tips.upgrade(d);
        tooltip.addPara("In a home:", Misc.getHighlightColor(), pad);
        for (String[] line : lines) tooltip.addPara("   " + line[0], Canvas.colorOf(line[1]), 2f);
        return true;
    }

    /** The shared storage's item id of a piece: {@code lls_<id>}, or another mod's item (2.10.0). */
    public static String itemOf(String upgradeId) {
        Upgrades.Def d = Upgrades.get(upgradeId);
        return d != null ? d.itemId() : Upgrades.ITEM_PREFIX + upgradeId;
    }

    /** How many of this piece (an upgrade id) are in the storage. */
    public static int stored(String upgradeId) {
        return upgradeId == null ? 0 : Furniture.stored(itemOf(upgradeId));
    }

    /** Puts pieces (an upgrade id) into the storage. */
    public static void store(String upgradeId, int count) {
        if (upgradeId != null) Furniture.store(itemOf(upgradeId), count);
    }

    /** Takes one piece (an upgrade id) out of the storage. False when there is none. */
    public static boolean take(String upgradeId) {
        return upgradeId != null && Furniture.take(itemOf(upgradeId));
    }

    /**
     * The home furniture in the storage, by upgrade id, in the shared list's order. Pieces that do nothing in a home
     * are left out (2.10.0: other mods' pieces count when upgrades.json gives them home effects).
     */
    public static Map<String, Integer> storage() {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> e : Furniture.storage().entrySet()) {
            Upgrades.Def d = Upgrades.byItem(e.getKey());
            if (d != null && e.getValue() != null && e.getValue() > 0) out.put(d.id, e.getValue());
        }
        return out;
    }
}
