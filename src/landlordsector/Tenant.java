package landlordsector;

import java.util.ArrayList;
import java.util.List;

import landlordsector.data.TenantTraits;

/** A tenant, an applicant or a tenant waiting in the player's pool. Saved in the portfolio. */
public class Tenant {

    public String id;
    public String name;
    public String portrait;
    /** 1.3.0: "F" or "M" from the person the game made for them, null on older saves (then "they"). */
    public String gender;
    /** The faction the tenant comes from. */
    public String factionId;
    public List<String> traits = new ArrayList<>();
    /** Traits shown before screening (the first ones). Screened tenants show all. */
    public int shown = 1;
    public boolean screened;
    /** 1 to 5: sets the highest rent they pay without grumbling. */
    public int wealth = 3;
    /** Goes up and down with events, back toward 0 by a point a day. */
    public float mood;
    /** When they moved in, applied or joined the pool. */
    public long since;
    /** "advert" or the finder's id. */
    public String source;

    // ---- 1.2.0 family. New fields load as 0, false or null from older saves. ----

    /** 0: a tenant. 1: the player's partner, living with them. 2: the player's wife or husband. */
    public int partner;
    /** The partner's own person (a former officer or administrator), in the market's comm directory. */
    public com.fs.starfarer.api.characters.PersonAPI person;
    /** When the player last docked at the partner's market. */
    public long lastVisit;
    /** When the player last tried for a child with them. */
    public long lastTry;
    /** When a child was conceived, 0 when none is on the way. */
    public long conceivedAt;
    /** True once the player was told a child is on the way. */
    public boolean toldPregnant;
    public long marriedAt;
    /** Days the player was away before their last visit, for the greeting. */
    public float lastGap;
    /** Children living in the home, counted each day (kids' upgrades count for them). */
    public int kidsAtHome;

    /**
     * 1.8.0 (LLS-29, Andrzej: "I have no idea who "Olivia Denkel" is but I know what "Pirate tenant asshole" means"):
     * the real name while a nickname is set. The nickname is in {@link #name}, so it shows everywhere the name did.
     */
    public String realName;

    // ---- 2.12.0: a lower rent you agreed to (the author, 2026-12-25: "Afterwards you can just raise it again, and
    // they're still happy") ----

    /** How long a tenant counts on the lower rent you agreed to. */
    public static final float PROMISE_DAYS = 180f;
    /** Happiness it costs while the rent is above that. */
    public static final float BROKEN_PROMISE = 25f;
    /** The rent you agreed to when the tenant asked for less, or null; see {@link #promisedRent()}. */
    public RentSetting promised;
    public long promisedAt;

    public void promise(RentSetting rent) {
        promised = rent;
        promisedAt = com.fs.starfarer.api.Global.getSector().getClock().getTimestamp();
    }

    /** Days the tenant still counts on the lower rent, 0 without one. */
    public int promiseDaysLeft() {
        if (promised == null) return 0;
        float gone = com.fs.starfarer.api.Global.getSector().getClock().getElapsedDaysSince(promisedAt);
        return Math.max(0, (int) Math.ceil(PROMISE_DAYS - gone));
    }

    /** The rent the tenant still counts on, or null. */
    public RentSetting promisedRent() {
        return promiseDaysLeft() > 0 ? promised : null;
    }

    /** True when this rent is above what you agreed to. Lowering it again makes up for it. */
    public boolean brokenPromise(RentSetting rent) {
        RentSetting p = promisedRent();
        return p != null && rent != null && rent.ordinal() > p.ordinal();
    }

    // ---- Leases (1.12.0 to 2.11.0), removed in 2.12.0. Unused: kept so older saves load. ----
    public long leaseEnd;
    public int leaseMonths;
    public RentSetting leaseRent;
    public RentSetting leaseSigned;
    public long breachAt;
    public boolean openEnded;

    public boolean hasNickname() {
        return realName != null;
    }

    /** Sets a nickname, or clears it with an empty one (the real name comes back). */
    public void setNickname(String nick) {
        String n = nick == null ? "" : nick.trim();
        if (n.isEmpty()) {
            if (realName != null) name = realName;
            realName = null;
            return;
        }
        if (realName == null) realName = name;
        name = n;
    }

    public List<String> traits() {
        if (traits == null) traits = new ArrayList<>();
        return traits;
    }

    public boolean isPartner() {
        return partner > 0;
    }

    public boolean isSpouse() {
        return partner >= 2;
    }

    public boolean isShown(int index) {
        return screened || index < shown;
    }

    public boolean hasTrait(String id) {
        return traits().contains(id);
    }

    public boolean loyal() {
        for (String id : traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d != null && d.loyal) return true;
        }
        return false;
    }

    /** The trait multipliers for one event, multiplied together. */
    public float eventMult(String eventId) {
        float m = 1f;
        for (String id : traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d == null) continue;
            Float f = d.events.get(eventId);
            if (f != null) m *= f;
        }
        return m;
    }

    public float wearMult() {
        float m = 1f;
        for (String id : traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d != null) m *= d.wear;
        }
        return m;
    }

    /** How many tiers bigger (+) or smaller (-) than their wealth fits this tenant wants their home. */
    public int homeShift() {
        int n = 0;
        for (String id : traits()) {
            landlordsector.data.TenantTraits.Def d = landlordsector.data.TenantTraits.get(id);
            if (d != null) n += d.homeShift;
        }
        return n;
    }

    /** True when a trait marks them a criminal: security makes them unhappy instead of happy. */
    public boolean criminal() {
        for (String id : traits()) {
            landlordsector.data.TenantTraits.Def d = landlordsector.data.TenantTraits.get(id);
            if (d != null && d.criminal) return true;
        }
        return false;
    }

    /** True when the tenant has this trait. */
    public boolean has(String traitId) {
        return traits().contains(traitId);
    }

    /** "Matteo" from "Matteo Zaniah". */
    public String firstName() {
        if (name == null || name.trim().isEmpty()) return "They";
        if (hasNickname()) return name.trim();
        return name.trim().split("\s+")[0];
    }

    /**
     * 0.4.0: what one home level costs this tenant compared with others (Loves heat: 0 for heat). Traits add up:
     * each trait's multiplier minus 1 is added to 1, never below 0, so every trait's share can be shown on its own.
     */
    public float levelMult(String levelId) {
        float m = 1f;
        for (String id : traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d == null) continue;
            Float f = d.levels.get(levelId);
            if (f != null) m += f - 1f;
        }
        return Math.max(0f, m);
    }

    /** 0.4.0: multiplies every health cost (Hardy halves them). Adds up like {@link #levelMult}. */
    public float healthCost() {
        float m = 1f;
        for (String id : traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d != null) m += d.healthCost - 1f;
        }
        return Math.max(0f, m);
    }

    /** 0.4.0: true when the tenant has kids (Family with kids, or 1.2.0: the player's own kids at home). */
    public boolean hasKids() {
        if (kidsAtHome > 0) return true;
        for (String id : traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d != null && d.kids) return true;
        }
        return false;
    }

    public float traitHappiness() {
        float h = 0f;
        for (String id : traits()) {
            TenantTraits.Def d = TenantTraits.get(id);
            if (d != null) h += d.happiness;
        }
        return h;
    }
}
