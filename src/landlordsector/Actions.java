package landlordsector;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.util.Misc;

/** What the buy screen and the Manage page can do. Each returns a line to show the player. */
public final class Actions {

    private Actions() {
    }

    public static float credits() {
        return Global.getSector().getPlayerFleet().getCargo().getCredits().get();
    }

    /** 1.8.0: pays for a kid's lessons, the Academy or extra classes. */
    public static void spend(float amount) {
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(amount);
    }

    /** Null when the player may buy here, or the reason they may not. */
    public static String cannotBuy(MarketAPI market, Listing listing) {
        if (!MarketRules.isEligible(market)) return "Nobody here sells homes.";
        if (MarketRules.hostile(market)) return "Nobody here will sell to you.";
        int cap = Settings.maxProperties();
        // 2.0.0: homes you built and put up for sale don't count.
        if (cap > 0 && Portfolio.get().keptCount() >= cap) {
            return "You already own " + cap + " properties, the most your settings allow.";
        }
        int slots = MarketRules.housingSlots(market);
        if (Portfolio.get().countAt(market.getId()) >= slots) {
            return "This market has room for " + slots + (slots == 1 ? " home" : " homes") + ", and you own them all.";
        }
        if (listing != null && credits() < MarketRules.buyPrice(market, listing)) return "Not enough credits.";
        return null;
    }

    /** 1.14.0: null when the player may buy this home with a mortgage (the down payment is enough), or why not. */
    public static String cannotMortgage(MarketAPI market, Listing listing) {
        String no = cannotBuy(market, null);
        if (no != null) return no;
        if (listing != null && credits() < Mortgage.down(MarketRules.buyPrice(market, listing))) {
            return "Not enough credits for the down payment.";
        }
        return null;
    }

    public static String buy(MarketAPI market, Listing listing) {
        return buy(market, listing, 0);
    }

    /** Buys a home: with cash ({@code loanCycles} 0) or with a mortgage of that many cycles (1.14.0). */
    public static String buy(MarketAPI market, Listing listing, int loanCycles) {
        boolean loan = loanCycles > 0;
        String no = loan ? cannotMortgage(market, listing) : cannotBuy(market, listing);
        if (no != null) return no;
        MarketListings ml = MarketRules.listings(market);
        if (!ml.list().remove(listing)) return "That home is no longer for sale.";
        float price = MarketRules.buyPrice(market, listing);
        float now = loan ? Mortgage.down(price) : price;
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(now);
        Property p = own(market, listing, price);
        if (loan) Mortgage.start(p, price, loanCycles);
        Global.getSoundPlayer().playUISound("ui_upgrade_industry", 1f, 1f);
        if (loan) {
            return "Bought: " + p.displayName() + " with a mortgage. You paid " + Misc.getDGSCredits(now) + " now and "
                    + Misc.getDGSCredits(p.loanPayment) + " a month for " + loanCycles + " cycles.";
        }
        return "Bought: " + p.displayName() + " for " + Misc.getDGSCredits(price) + ".";
    }

    /** 1.14.0: pays off the rest of the mortgage at once (no penalty). */
    public static String payOff(Property p) {
        if (!Mortgage.has(p)) return "There is no mortgage on this home.";
        float left = p.loanLeft;
        if (credits() < left) return "Not enough credits to pay off the mortgage (" + Misc.getDGSCredits(left) + ").";
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(left);
        Mortgage.clear(p);
        p.addLog("You paid off the mortgage: " + Misc.getDGSCredits(left) + ". The home is all yours.", true,
                "paid off");
        Global.getSoundPlayer().playUISound("ui_upgrade_industry", 1f, 1f);
        return "Paid off the mortgage on " + p.displayName() + " for " + Misc.getDGSCredits(left) + ".";
    }

    /**
     * 1.14.0: the bank takes the home after too many missed payments. Furniture goes back to your storage, the
     * family and questions go; the caller removes the home from the portfolio. Returns the line for the player.
     */
    public static String repossess(Property p) {
        for (Installed i : p.upgrades()) if (i.furniture) Portfolio.get().addFurniture(i.id, 1);
        Family.release(p);
        Choices.cancel(p);
        Mortgage.clear(p);
        return "The bank took " + p.displayName() + ": " + TierTable.economy().mortgageMissLimit
                + " mortgage payments missed in a row. What you paid for it is gone.";
    }

    /**
     * Makes the listing the player's home and logs it, without taking money or checking anything (1.6.0: split
     * out of {@link #buy} for the console's lls_givehome).
     */
    public static Property own(MarketAPI market, Listing listing, float price) {
        Portfolio portfolio = Portfolio.get();
        Property p = new Property();
        p.id = listing.id;
        p.marketId = market.getId();
        p.marketName = market.getName();
        p.tierId = listing.tierId;
        p.climateId = listing.climateId;
        p.artPath = listing.artPath;
        p.basePrice = listing.basePrice;
        p.condition = listing.condition();
        p.boughtWorn = p.condition < 0.995f;
        p.paidPrice = price;
        p.costsCounted = true;
        p.boughtAt = Global.getSector().getClock().getTimestamp();
        p.traits = listing.traits != null ? new java.util.ArrayList<>(listing.traits) : new java.util.ArrayList<>();
        p.name = listing.name;
        p.neighbor = listing.neighbor;
        if (listing.upgrades != null) for (String id : listing.upgrades) p.upgrades().add(Installed.done(id));
        p.advertising = true;
        p.addLog("Bought for " + Misc.getDGSCredits(price) + ". Advertising for tenants.");
        portfolio.properties().add(p);
        Feats.scan();
        // 1.4.0 (Andrzej): owning a home opens the market's storage, free.
        if (!market.isPlayerOwned() && FreeStorage.unlock(market)) {
            p.addLog("The storage here is open to you now, free of charge.", true, "storage");
        }
        return p;
    }

    public static String repair(Property p) {
        if (p.market() == null) return "The colony is gone. There is nothing left to repair.";
        float cost = p.repairCost();
        if (cost <= 0f) return "It needs no repairs.";
        if (credits() < cost) return "Not enough credits for the repairs (" + Misc.getDGSCredits(cost) + ").";
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(cost);
        p.spentRepairs += cost;
        boolean wasCondemned = p.condemned;
        p.condition = 1f;
        p.condemned = false;
        // 0.5.0: repairs also clean off marks (Graffiti, Dirty).
        p.traits().removeIf(id -> {
            landlordsector.data.HouseTraits.Def d = landlordsector.data.HouseTraits.get(id);
            return d != null && d.mark;
        });
        Global.getSoundPlayer().playUISound("ui_upgrade_industry", 1f, 1f);
        return (wasCondemned ? "Rebuilt: " : "Repaired: ") + p.displayName() + " for " + Misc.getDGSCredits(cost)
                + ".";
    }

    /** Null when the property can be sold now, or the reason it cannot. */
    public static String cannotSell(Property p) {
        if (p.playerHome && (p.partner() != null || !p.children().isEmpty())) return "Your family lives here.";
        MarketAPI m = p.market();
        if (m != null && MarketRules.hostile(m)) return "No broker there will deal with you while you are hostile.";
        // 2.0.0: on your colonies homes sell to the colony's families, never to a broker.
        if (Builds.canBuildOn(m)) return "On your colonies, homes sell to the colony's families. Put it up for sale.";
        return null;
    }

    public static String sell(Property p) {
        return sell(p, false);
    }

    /**
     * Sells a home. Sold empty, its furniture goes back into your cargo; sold furnished, the buyer pays for the
     * furniture too (0.4.0).
     */
    public static String sell(Property p, boolean furnished) {
        String no = cannotSell(p);
        if (no != null) return no;
        return sellFor(p, furnished, p.saleValue(furnished), null);
    }

    /**
     * Sells a home for this price (1.12.0: a neighbor's offer pays more). {@code said} replaces the "Sold:" line when
     * given.
     */
    public static String sellFor(Property p, boolean furnished, float pay, String said) {
        int back = 0;
        if (!furnished) {
            for (Installed i : p.upgrades()) {
                if (!i.furniture) continue;
                Portfolio.get().addFurniture(i.id, 1);
                back++;
            }
        }
        Family.release(p);
        Choices.cancel(p);
        Portfolio.get().properties().remove(p);
        // 1.15.0: a worn home, repaired and sold for more than it cost.
        if (p.boughtWorn && p.condition >= 0.995f && pay > p.paidPrice) Feats.mark("flip");
        // 1.14.0: the sale pays off the rest of the mortgage first.
        float loan = Mortgage.has(p) ? p.loanLeft : 0f;
        Mortgage.clear(p);
        Global.getSector().getPlayerFleet().getCargo().getCredits().add(pay - loan);
        try {
            Global.getSoundPlayer().playUISound("ui_cargo_special_tech_drop", 1f, 1f);
        } catch (Throwable ignored) {
        }
        String head = said != null ? said + " " + Misc.getDGSCredits(pay) + "." : "Sold: " + p.displayName() + " for "
                + Misc.getDGSCredits(pay) + ".";
        if (loan > 0f) head += " " + Misc.getDGSCredits(loan) + " of it paid off the mortgage.";
        if (said != null) Notify.line(head, true, null);
        return head
                + (back > 0 ? " " + back + (back == 1 ? " piece of furniture is" : " pieces of furniture are")
                        + " back in your furniture storage." : "");
    }

    // ---- Upgrades (0.4.0; 0.5.0: furniture storage, instant upgrades, no upgrade slots) ----

    /** How many pieces of this furniture are in the player's cargo (right-click them to store them). */
    public static int inCargo(landlordsector.data.Upgrades.Def d) {
        com.fs.starfarer.api.campaign.CargoAPI cargo = Global.getSector().getPlayerFleet().getCargo();
        return Math.round(cargo.getQuantity(com.fs.starfarer.api.campaign.CargoAPI.CargoItemType.SPECIAL,
                new com.fs.starfarer.api.campaign.SpecialItemData(d.itemId(), null)));
    }

    /** Pieces of furniture of any kind in the player's cargo. */
    public static int furnitureInCargo() {
        int n = 0;
        for (landlordsector.data.Upgrades.Def d : landlordsector.data.Upgrades.of(
                landlordsector.data.Upgrades.Kind.FURNITURE)) {
            n += inCargo(d);
        }
        return n;
    }

    /** Moves one piece of furniture from the cargo into the furniture storage (the item's right-click). */
    public static String store(String upgradeId) {
        landlordsector.data.Upgrades.Def d = landlordsector.data.Upgrades.get(upgradeId);
        if (d == null || !d.furniture()) return "That is not furniture.";
        Portfolio.get().addFurniture(d.id, 1);
        return d.name + " is in your furniture storage. Place it from the Real estate tab of the Manage screen.";
    }

    /** Null when this furniture can go into this home now, or the reason it cannot. */
    public static String cannotPlace(Property p, landlordsector.data.Upgrades.Def d) {
        if (p.market() == null) return "The colony is gone.";
        if (!landlordsector.data.Upgrades.fits(d, p)) {
            return "It does not fit " + PropertyStats.article(p.tier().name.toLowerCase()) + ".";
        }
        if (p.hasFurniture(d.id)) return "There is already one in this home.";
        if (p.furnitureCount() >= p.tier().slots) return "All furniture slots are full.";
        if (Portfolio.get().furnitureCount(d.id) <= 0) return "You have none in storage.";
        return null;
    }

    /** Takes one piece of furniture out of the storage and puts it into the home. */
    public static String place(Property p, landlordsector.data.Upgrades.Def d) {
        String no = cannotPlace(p, d);
        if (no != null) return no;
        Portfolio.get().addFurniture(d.id, -1);
        p.upgrades().add(new Installed(d.id, true, 0f));
        p.addLog("Placed: " + d.name + ".", true, "Placed: " + d.name + ".");
        Global.getSoundPlayer().playUISound("ui_cargo_special_industrial_drop", 1f, 1f);
        return "Placed: " + d.name + " in " + p.displayName() + ".";
    }

    /** Takes a piece of furniture out of the home and back into the storage. */
    public static String takeBack(Property p, Installed i) {
        if (i == null || !i.furniture || !p.upgrades().remove(i)) return "That furniture is not there.";
        Portfolio.get().addFurniture(i.id, 1);
        p.addLog("Took back: " + i.name() + ".");
        Global.getSoundPlayer().playUISound("ui_cargo_special_industrial_pickup", 1f, 1f);
        return "Took back: " + i.name() + ".";
    }

    public static float renovationCost(Property p, landlordsector.data.Upgrades.Def d) {
        return landlordsector.data.Upgrades.renovationCost(d, p.valueBeforeUpgrades(false)) * RuleHooks.renovationMult();
    }

    /** Null when this upgrade can be built in this home now, or the reason it cannot. */
    public static String cannotBuild(Property p, landlordsector.data.Upgrades.Def d) {
        if (p.market() == null) return "The colony is gone.";
        if (p.condemned) return "Repair the home first.";
        if (p.has(d.id)) return "Already there.";
        if (!landlordsector.data.Upgrades.fits(d, p)) {
            return "Not for this home.";
        }
        if (PropertyStats.noUse(d, p.market(), p.features(false))) return "It would do nothing in this home.";
        String clash = landlordsector.data.Upgrades.clash(d, p.renovationIds());
        if (clash != null) {
            landlordsector.data.Upgrades.Def c = landlordsector.data.Upgrades.get(clash);
            return "Does not go with " + (c != null ? c.name : clash) + ".";
        }
        if (credits() < renovationCost(p, d)) return "Not enough credits.";
        return null;
    }

    /** Builds an upgrade at once (Andrzej, 0.5.0: "performed immediately, not after X days"). */
    public static String build(Property p, landlordsector.data.Upgrades.Def d) {
        String no = cannotBuild(p, d);
        if (no != null) return no;
        float cost = renovationCost(p, d);
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(cost);
        p.spentUpgrades += cost;
        if (!d.fixes.isEmpty()) p.traits().removeAll(d.fixes);
        if (!d.oneTime) p.upgrades().add(Installed.bought(d.id));
        p.addLog("Built: " + d.name + " for " + Misc.getDGSCredits(cost) + ".", true, "Built: " + d.name);
        Global.getSoundPlayer().playUISound("ui_upgrade_industry", 1f, 1f);
        return "Built: " + d.name + " at " + p.displayName() + " for " + Misc.getDGSCredits(cost) + ".";
    }

    /** Removes an upgrade from the home. */
    public static String remove(Property p, Installed i) {
        if (i == null || i.furniture || !p.upgrades().remove(i)) return "That upgrade is not there.";
        p.addLog("Removed: " + i.name() + ".");
        return "Removed: " + i.name() + ".";
    }

    /** Sets the rent you ask. 1.12.0: a raise waits for the next lease; returns a note for the player, or null. */
    public static String setRent(Property p, RentSetting s) {
        return Leases.setRent(p, s);
    }

    /** 1.12.0: the lease length new tenants sign here: none, 6, 12 or 24 months. */
    public static String cycleLease(Property p) {
        int next = Leases.nextTerm(p.leaseTerm());
        Leases.setTerm(p, next);
        return null;
    }

    // ---- Tenants ----

    /** A month's rent at Normal for this home, as if rented (1.12.3: rent pays no tariff). */
    public static float normalRent(Property p) {
        MarketAPI m = p.market();
        if (m == null) return 0f;
        return Pricing.rent(p.fullValue(), p.tier().rentShare, 1f, 1f, Settings.rentMult());
    }

    public static void toggleAdvertising(Property p) {
        if (p.playerHome) return;
        p.advertising = !p.advertising;
        p.addLog(p.advertising ? "Started advertising for tenants." : "Stopped advertising.");
    }

    public static void toggleScreening(Property p) {
        toggleService(p, landlordsector.data.Services.SCREENING);
    }

    /** Monthly price of a service on this home (0.6.0): a share of the Normal rent, at least the service's minimum. */
    public static float servicePrice(Property p, landlordsector.data.Services.Def d) {
        return landlordsector.data.Services.monthly(d, normalRent(p));
    }

    /** Hires or cancels a service (0.6.0). Paid at the end of each month while hired. */
    public static String toggleService(Property p, String id) {
        landlordsector.data.Services.Def d = landlordsector.data.Services.get(id);
        if (d == null) return "No such service.";
        if (p.hasService(id)) {
            p.services().remove(id);
            if (landlordsector.data.Services.SCREENING.equals(id)) p.screeningService = false;
            p.addLog("Cancelled: " + d.name + ".");
            return "Cancelled: " + d.name + " at " + p.displayName() + ".";
        }
        if (!landlordsector.data.Services.fits(d, p.tier().index, p.onStation())) return "Not for this home.";
        p.services().add(id);
        p.addLog("Hired: " + d.name + ".", true, "Hired: " + d.name);
        return "Hired: " + d.name + " at " + p.displayName() + ", " + Misc.getDGSCredits(servicePrice(p, d))
                + " a month.";
    }

    public static String screen(Property p, Tenant a) {
        if (a.screened) return a.name + " is already screened.";
        float fee = TenantRules.screeningFee(normalRent(p));
        if (credits() < fee) return "Not enough credits to screen " + a.name + " (" + Misc.getDGSCredits(fee) + ").";
        Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(fee);
        p.spentTenants += fee;
        a.screened = true;
        return "Screened " + a.name + " for " + Misc.getDGSCredits(fee) + ".";
    }

    /** Why this tenant would not move into this home at its rent setting, or null when they would. */
    public static String refusal(Property p, Tenant t) {
        int tier = p.tier().index;
        if (!TenantRules.wouldLiveIn(tier, t.wealth, t.homeShift(), p.setting())) return "Too rich for a home this cheap";
        if (!TenantRules.canAfford(tier, p.setting(), t.wealth)) {
            return "Can't pay for it at " + p.setting().label + " rent";
        }
        return null;
    }

    /** Moves an applicant or a pool tenant into an empty home. */
    public static String moveIn(Property p, Tenant t) {
        String no = moveIn(p, t, true);
        return no != null ? no : t.name + " moved into " + p.displayName() + ".";
    }

    /** Moves the tenant in; null when they moved in, else why not. 1.7.0: the tenant manager moves in quietly. */
    public static String moveIn(Property p, Tenant t, boolean sound) {
        if (p.tenant != null) return p.displayName() + " already has a tenant.";
        if (p.playerHome) return "You live in " + p.displayName() + ".";
        String no = refusal(p, t);
        if (no != null) return t.name + " won't move into " + p.displayName() + ": " + no.toLowerCase() + ".";
        if (p.condemned) return p.displayName() + " is condemned. Repair it first.";
        p.applicants().remove(t);
        Portfolio.get().tenantPool().remove(t);
        t.since = Global.getSector().getClock().getTimestamp();
        t.mood = 0f;
        p.tenant = t;
        p.advertising = false;
        p.applicants().clear();
        // 1.12.0: they sign the home's lease at the rent you ask.
        Leases.start(p, t);
        p.addLog(t.name + " moved in.", true, t.name + " moved in.");
        if (sound) Global.getSoundPlayer().playUISound("ui_upgrade_industry", 1f, 1f);
        return null;
    }

    public static String reject(Property p, Tenant a) {
        p.applicants().remove(a);
        return "Turned " + a.name + " away.";
    }

    public static String evict(Property p) {
        if (p.tenant == null) return "Nobody lives there.";
        if (p.tenant.isPartner()) return "Talk to " + p.tenant.name + " instead.";
        // 1.12.0: breaking a lease costs you, unless the tenant broke it first.
        float fee = Leases.evictFee(p);
        if (fee > 0f && credits() < fee) {
            return "Not enough credits to break the lease (" + Misc.getDGSCredits(fee) + ").";
        }
        if (fee > 0f) Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(fee);
        if (fee > 0f) p.spentTenants += fee;
        String name = p.tenant.name;
        p.tenant = null;
        Choices.cancel(p);
        String paid = fee > 0f ? " You paid " + Misc.getDGSCredits(fee) + " for breaking the lease." : "";
        p.addLog("Evicted " + name + "." + paid, false, "Evicted " + name + ".");
        return "Evicted " + name + " from " + p.displayName() + "." + paid;
    }
}
