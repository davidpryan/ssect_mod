package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.AICoreAdminPlugin;
import com.fs.starfarer.api.campaign.CharacterDataAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.FactionProductionAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.AdminData;
import com.fs.starfarer.api.characters.FullName;
import com.fs.starfarer.api.characters.MutableCharacterStatsAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.impl.campaign.econ.impl.ConstructionQueue;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.loading.VariantSource;
import com.fs.starfarer.api.util.Misc;
import coop.colony.CoopAdminShare;
import coop.colony.CoopBlueprintShare;
import coop.colony.CoopColonyIncome;
import coop.colony.CoopConstructionRefunds;
import coop.colony.CoopDesignShare;
import coop.colony.CoopProductionHold;
import coop.colony.CoopProductionShare;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The game side of the Archon faction share: one small engine per {@link coop.colony.CoopFactionShare}
 * source, plus the construction-refund and month-end production adapters. Only API calls live here,
 * and every rule is in the pure classes in {@code coop.colony}.
 *
 * <p>Saved designs need the one engine object the API does not describe: {@code SavedVariantData},
 * reached as {@code SectorAPI.getAutofitVariants()}. Its public methods and its two private maps are
 * reached with {@link MethodHandles} (the script sandbox refuses {@code java.lang.reflect}); every
 * name was read from RC9's bytecode (see {@code docs/starsector-runtime-limitations.md}).
 */
final class CoopFactionShareLive {

    private CoopFactionShareLive() {
    }

    /** Person memory key holding the shared detail an administrator was first shared with. */
    static final String ADMIN_DETAIL_KEY = "$coop_sharedAdminDetail";
    /** Persistent-data key: administrators let go in this campaign, one id per line. */
    static final String DISMISSED_KEY = "coop.sharedAdmins.dismissed";
    private static final String OME_ADMIN_TIER = "$ome_adminTier";

    // ---- shared helpers --------------------------------------------------------------------------

    private static FactionAPI playerFaction() {
        SectorAPI sector = Global.getSector();
        return sector == null ? null : sector.getPlayerFaction();
    }

    /** Every player colony, as the colony-management poll counts them. */
    static List<MarketAPI> playerColonies() {
        SectorAPI sector = Global.getSector();
        if (sector == null || sector.getEconomy() == null) {
            return List.of();
        }
        List<MarketAPI> colonies = new ArrayList<>();
        for (MarketAPI market : sector.getEconomy().getMarketsCopy()) {
            if (market == null || !market.isInEconomy() || !market.isPlayerOwned()
                    || market.isPlanetConditionMarketOnly()) {
                continue;
            }
            LocationAPI location = market.getContainingLocation();
            if (location == null || location.isHyperspace()) {
                continue;
            }
            colonies.add(market);
        }
        return colonies;
    }

    private static Set<String> copy(Collection<String> ids) {
        return ids == null ? new LinkedHashSet<>() : new LinkedHashSet<>(ids);
    }

    // ---- blueprints ------------------------------------------------------------------------------

    static final class Blueprints implements CoopBlueprintShare.Engine {
        @Override
        public Set<String> known(CoopBlueprintShare.Kind kind) {
            FactionAPI pf = playerFaction();
            if (pf == null) {
                return null;
            }
            return switch (kind) {
                case SHIP -> copy(pf.getKnownShips());
                case WEAPON -> copy(pf.getKnownWeapons());
                case FIGHTER -> copy(pf.getKnownFighters());
                case HULLMOD -> copy(pf.getKnownHullMods());
                case INDUSTRY -> copy(pf.getKnownIndustries());
                case CHARACTER_HULLMOD -> {
                    CharacterDataAPI data = Global.getSector().getCharacterData();
                    yield data == null ? null : copy(data.getHullMods());
                }
            };
        }

        @Override
        public boolean learn(CoopBlueprintShare.Kind kind, String id) {
            FactionAPI pf = playerFaction();
            if (pf == null) {
                return false;
            }
            try {
                switch (kind) {
                    case SHIP -> {
                        if (Global.getSettings().getHullSpec(id) == null) {
                            return false;
                        }
                        pf.addKnownShip(id, true);
                    }
                    case WEAPON -> {
                        if (Global.getSettings().getWeaponSpec(id) == null) {
                            return false;
                        }
                        pf.addKnownWeapon(id, true);
                    }
                    case FIGHTER -> {
                        if (Global.getSettings().getFighterWingSpec(id) == null) {
                            return false;
                        }
                        pf.addKnownFighter(id, true);
                    }
                    case HULLMOD -> {
                        if (Global.getSettings().getHullModSpec(id) == null) {
                            return false;
                        }
                        pf.addKnownHullMod(id);
                    }
                    case INDUSTRY -> {
                        if (Global.getSettings().getIndustrySpec(id) == null) {
                            return false;
                        }
                        pf.addKnownIndustry(id);
                    }
                    case CHARACTER_HULLMOD -> {
                        if (Global.getSettings().getHullModSpec(id) == null) {
                            return false;
                        }
                        Global.getSector().getCharacterData().addHullMod(id);
                    }
                }
                return true;
            } catch (RuntimeException ex) {
                // The spec getters throw for an id this install does not have (a mod only the partner runs).
                CoopLog.info(CoopFactionShareLive.class, "Coop shared blueprints: " + kind + " " + id
                        + " is not in this game; skipped");
                return false;
            }
        }

        @Override
        public Set<String> priority(CoopBlueprintShare.Kind kind) {
            FactionAPI pf = playerFaction();
            if (pf == null) {
                return null;
            }
            return switch (kind) {
                case SHIP -> copy(pf.getPriorityShips());
                case WEAPON -> copy(pf.getPriorityWeapons());
                case FIGHTER -> copy(pf.getPriorityFighters());
                case HULLMOD -> copy(pf.getPriorityHullMods());
                default -> Set.of();
            };
        }

        @Override
        public void setPriority(CoopBlueprintShare.Kind kind, String id, boolean on) {
            FactionAPI pf = playerFaction();
            if (pf == null) {
                return;
            }
            switch (kind) {
                case SHIP -> {
                    if (on) {
                        pf.addPriorityShip(id);
                    } else {
                        pf.removePriorityShip(id);
                    }
                }
                case WEAPON -> {
                    if (on) {
                        pf.addPriorityWeapon(id);
                    } else {
                        pf.removePriorityWeapon(id);
                    }
                }
                case FIGHTER -> {
                    if (on) {
                        pf.addPriorityFighter(id);
                    } else {
                        pf.removePriorityFighter(id);
                    }
                }
                case HULLMOD -> {
                    if (on) {
                        pf.addPriorityHullMod(id);
                    } else {
                        pf.removePriorityHullMod(id);
                    }
                }
                default -> {
                }
            }
        }

        @Override
        public boolean autoEnable(CoopBlueprintShare.Kind kind) {
            FactionAPI pf = playerFaction();
            if (pf == null) {
                return false;
            }
            return switch (kind) {
                case SHIP -> pf.isAutoEnableKnownShips();
                case WEAPON -> pf.isAutoEnableKnownWeapons();
                case FIGHTER -> pf.isAutoEnableKnownFighters();
                case HULLMOD -> pf.isAutoEnableKnownHullmods();
                default -> false;
            };
        }

        @Override
        public void setAutoEnable(CoopBlueprintShare.Kind kind, boolean on) {
            FactionAPI pf = playerFaction();
            if (pf == null) {
                return;
            }
            switch (kind) {
                case SHIP -> pf.setAutoEnableKnownShips(on);
                case WEAPON -> pf.setAutoEnableKnownWeapons(on);
                case FIGHTER -> pf.setAutoEnableKnownFighters(on);
                case HULLMOD -> pf.setAutoEnableKnownHullmods(on);
                default -> {
                }
            }
        }
    }

    // ---- saved designs ---------------------------------------------------------------------------

    static final class Designs implements CoopDesignShare.Engine {
        private Handles handles;
        private Object handlesFor;
        private boolean warned;
        /** variant id to the detail it was first captured or rebuilt with, so both games read one text. */
        private final Map<String, Cached> details = new HashMap<>();
        /** Per hull, the stock slots the engine seeds it with; fixed for a session. */
        private final Map<String, List<CoopDesignShare.Slot>> defaults = new HashMap<>();

        private record Cached(Object spec, String detail) {
        }

        @Override
        public Map<String, List<CoopDesignShare.Slot>> designs() {
            Object svd = savedVariants();
            Handles h = handles(svd);
            if (h == null) {
                return null;
            }
            try {
                Map<?, ?> visible = (Map<?, ?>) h.visible.invoke(svd);
                Map<String, List<CoopDesignShare.Slot>> out = new LinkedHashMap<>();
                if (visible == null) {
                    return out;
                }
                for (Map.Entry<?, ?> entry : visible.entrySet()) {
                    if (!(entry.getKey() instanceof String hull) || entry.getValue() == null) {
                        continue;
                    }
                    List<?> list = (List<?>) h.arrayVariants.invoke(entry.getValue());
                    List<CoopDesignShare.Slot> slots = new ArrayList<>(CoopDesignShare.SLOTS);
                    for (int i = 0; i < CoopDesignShare.SLOTS; i++) {
                        slots.add(slotOf(h, list != null && i < list.size() ? list.get(i) : null));
                    }
                    out.put(hull, slots);
                }
                return out;
            } catch (Throwable ex) {
                warnOnce("could not read the saved designs", ex);
                return null;
            }
        }

        @Override
        public List<CoopDesignShare.Slot> defaults(String baseHullId) {
            List<CoopDesignShare.Slot> cached = defaults.get(baseHullId);
            if (cached != null || defaults.containsKey(baseHullId)) {
                return cached;
            }
            Object svd = savedVariants();
            Handles h = handles(svd);
            List<CoopDesignShare.Slot> slots = null;
            if (h != null) {
                try {
                    // SavedVariantData.getVisible seeds a new hull with its first four stock goal
                    // variants in this order (RC9 bytecode), so that is what "untouched" looks like.
                    List<?> stock = (List<?>) h.stockGoals.invoke(baseHullId);
                    slots = new ArrayList<>(CoopDesignShare.SLOTS);
                    for (int i = 0; i < CoopDesignShare.SLOTS; i++) {
                        Object spec = stock != null && i < stock.size() ? stock.get(i) : null;
                        slots.add(spec instanceof ShipVariantAPI variant && variant.getHullVariantId() != null
                                ? CoopDesignShare.Slot.stock(variant.getHullVariantId()) : CoopDesignShare.Slot.EMPTY);
                    }
                } catch (Throwable ex) {
                    warnOnce("could not read the stock designs for " + baseHullId, ex);
                    slots = null;
                }
            }
            defaults.put(baseHullId, slots);
            return slots;
        }

        @Override
        public boolean setDesigns(String baseHullId, List<CoopDesignShare.Slot> slots) {
            Object svd = savedVariants();
            Handles h = handles(svd);
            if (h == null) {
                return false;
            }
            try {
                @SuppressWarnings("unchecked")
                List<Object> list = (List<Object>) h.arrayVariants.invoke(h.getVisible.invoke(svd, baseHullId));
                @SuppressWarnings("unchecked")
                Map<String, Object> variantMap = (Map<String, Object>) h.variantMap.invoke(svd);
                while (list.size() < CoopDesignShare.SLOTS) {
                    list.add(null);
                }
                // Build every new slot before touching any, so a design this game cannot rebuild
                // (a hull or weapon from a mod only the partner runs) leaves the hull as it was.
                Object[] built = new Object[CoopDesignShare.SLOTS];
                boolean[] change = new boolean[CoopDesignShare.SLOTS];
                Map<String, Object> newSpecs = new LinkedHashMap<>();
                for (int i = 0; i < CoopDesignShare.SLOTS; i++) {
                    CoopDesignShare.Slot want = i < slots.size() ? slots.get(i) : CoopDesignShare.Slot.EMPTY;
                    CoopDesignShare.Slot have = slotOf(h, list.get(i));
                    if (have.kind() == want.kind() && have.variantId().equals(want.variantId())) {
                        continue; // a saved design never changes under its id: the same id is the same design
                    }
                    change[i] = true;
                    switch (want.kind()) {
                        case EMPTY -> built[i] = null;
                        case STOCK -> {
                            if (!Global.getSettings().doesVariantExist(want.variantId())) {
                                CoopLog.warn(CoopFactionShareLive.class, "Coop shared designs: stock variant "
                                        + want.variantId() + " is not in this game; " + baseHullId + " left as it was");
                                return false;
                            }
                            built[i] = h.newStock.invoke(want.variantId());
                        }
                        case CUSTOM -> {
                            ShipVariantAPI variant = CoopCampaignReplicator.rebuildWreckVariant(
                                    CoopShipDetail.decode(want.detail()));
                            variant.setHullVariantId(want.variantId());
                            variant.setSource(VariantSource.REFIT);
                            built[i] = h.newCustom.invoke(variant);
                            newSpecs.put(want.variantId(), variant);
                            details.put(want.variantId(), new Cached(variant, want.detail()));
                        }
                    }
                }
                Set<String> dropped = new HashSet<>();
                for (int i = 0; i < CoopDesignShare.SLOTS; i++) {
                    if (!change[i]) {
                        continue;
                    }
                    CoopDesignShare.Slot have = slotOf(h, list.get(i));
                    if (have.kind() == CoopDesignShare.SlotKind.CUSTOM) {
                        dropped.add(have.variantId());
                    }
                    list.set(i, built[i]);
                }
                variantMap.putAll(newSpecs);
                for (String id : dropped) {
                    if (!referenced(h, svd, baseHullId, list, id)) {
                        variantMap.remove(id);
                        details.remove(id);
                    }
                }
                return true;
            } catch (Throwable ex) {
                warnOnce("could not write the saved designs for " + baseHullId, ex);
                return false;
            }
        }

        private CoopDesignShare.Slot slotOf(Handles h, Object resolver) {
            if (resolver == null) {
                return CoopDesignShare.Slot.EMPTY;
            }
            try {
                String stock = (String) h.stockId.invoke(resolver);
                if (stock != null) {
                    return CoopDesignShare.Slot.stock(stock);
                }
                Object spec = h.customVariant.invoke(resolver);
                if (spec instanceof ShipVariantAPI variant && variant.getHullVariantId() != null) {
                    String id = variant.getHullVariantId();
                    Cached cached = details.get(id);
                    if (cached == null || cached.spec() != spec) {
                        cached = new Cached(spec, CoopCampaignReplicator.captureWreckVariant(variant).encode());
                        details.put(id, cached);
                    }
                    return CoopDesignShare.Slot.custom(id, cached.detail());
                }
            } catch (Throwable ex) {
                warnOnce("could not read one saved design", ex);
            }
            return CoopDesignShare.Slot.EMPTY;
        }

        /** Whether a saved design is still held by a slot or by this player's recently-removed list. */
        private boolean referenced(Handles h, Object svd, String hull, List<Object> visible, String id) throws Throwable {
            for (Object resolver : visible) {
                if (resolver != null && id.equals(customId(h, resolver))) {
                    return true;
                }
            }
            Map<?, ?> recent = (Map<?, ?>) h.recent.invoke(svd);
            Object set = recent == null ? null : recent.get(hull);
            List<?> list = set == null ? null : (List<?>) h.setVariants.invoke(set);
            if (list != null) {
                for (Object resolver : list) {
                    if (resolver != null && id.equals(customId(h, resolver))) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static String customId(Handles h, Object resolver) throws Throwable {
            Object spec = h.customVariant.invoke(resolver);
            return spec instanceof ShipVariantAPI variant ? variant.getHullVariantId() : null;
        }

        private static Object savedVariants() {
            SectorAPI sector = Global.getSector();
            return sector == null ? null : sector.getAutofitVariants();
        }

        private Handles handles(Object svd) {
            if (svd == null) {
                return null;
            }
            if (handles != null && handlesFor == svd.getClass()) {
                return handles;
            }
            try {
                handles = Handles.resolve(svd.getClass());
                handlesFor = svd.getClass();
                return handles;
            } catch (Throwable ex) {
                warnOnce("this game's saved-design store is not the one this build knows ("
                        + svd.getClass().getName() + "); saved designs are not shared", ex);
                return null;
            }
        }

        private void warnOnce(String what, Throwable ex) {
            if (!warned) {
                warned = true;
                CoopLog.warn(CoopFactionShareLive.class, "Coop shared designs: " + what, ex);
            }
        }

        /**
         * Bridge: saves a copy of {@code variant} into the first empty design slot of its hull, through
         * the engine's own {@code addToVisible} (the call the refit screen's save makes). Returns
         * "hull|slot|id", or null when the hull has no empty slot.
         */
        String saveDesign(ShipVariantAPI variant) throws Throwable {
            Object svd = savedVariants();
            Handles h = handles(svd);
            if (h == null || variant == null || variant.getHullSpec() == null) {
                return null;
            }
            Map<String, List<CoopDesignShare.Slot>> before = designs();
            String hull = variant.getHullSpec().getBaseHullId() == null || variant.getHullSpec().getBaseHullId().isEmpty()
                    ? variant.getHullSpec().getHullId() : variant.getHullSpec().getBaseHullId();
            List<?> list = (List<?>) h.arrayVariants.invoke(h.getVisible.invoke(svd, hull));
            int slot = -1;
            for (int i = 0; i < CoopDesignShare.SLOTS; i++) {
                if (i >= list.size() || list.get(i) == null) {
                    slot = i;
                    break;
                }
            }
            if (slot < 0) {
                return null;
            }
            h.addToVisible.invoke(svd, slot, variant);
            Map<String, List<CoopDesignShare.Slot>> after = designs();
            List<CoopDesignShare.Slot> now = after == null ? null : after.get(hull);
            List<CoopDesignShare.Slot> was = before == null ? null : before.get(hull);
            if (now == null) {
                return null;
            }
            CoopDesignShare.Slot made = now.get(slot);
            boolean fresh = was == null || !made.variantId().equals(was.get(slot).variantId());
            return fresh && made.kind() == CoopDesignShare.SlotKind.CUSTOM ? hull + "|" + slot + "|" + made.variantId() : null;
        }

        /** Bridge: removes a saved design through the engine's own {@code removeFromVisible}. */
        boolean removeDesign(String variantId) throws Throwable {
            Object svd = savedVariants();
            Handles h = handles(svd);
            Map<String, List<CoopDesignShare.Slot>> all = designs();
            if (h == null || all == null) {
                return false;
            }
            for (Map.Entry<String, List<CoopDesignShare.Slot>> hull : all.entrySet()) {
                for (int i = 0; i < hull.getValue().size(); i++) {
                    if (hull.getValue().get(i).kind() == CoopDesignShare.SlotKind.CUSTOM
                            && hull.getValue().get(i).variantId().equals(variantId)) {
                        List<?> list = (List<?>) h.arrayVariants.invoke(h.getVisible.invoke(svd, hull.getKey()));
                        h.removeFromVisible.invoke(svd, i, h.customVariant.invoke(list.get(i)));
                        return true;
                    }
                }
            }
            return false;
        }

        /** Session edge. */
        void clearCache() {
            details.clear();
            defaults.clear();
        }
    }

    /** Method handles into {@code SavedVariantData} and its inner classes (names from RC9's bytecode). */
    private static final class Handles {
        final MethodHandle visible;
        final MethodHandle recent;
        final MethodHandle getVisible;
        final MethodHandle variantMap;
        final MethodHandle arrayVariants;
        final MethodHandle setVariants;
        final MethodHandle stockId;
        final MethodHandle customVariant;
        final MethodHandle newStock;
        final MethodHandle newCustom;
        final MethodHandle stockGoals;
        final MethodHandle addToVisible;
        final MethodHandle removeFromVisible;

        private Handles(MethodHandle visible, MethodHandle recent, MethodHandle getVisible,
                        MethodHandle variantMap, MethodHandle arrayVariants, MethodHandle setVariants,
                        MethodHandle stockId, MethodHandle customVariant, MethodHandle newStock,
                        MethodHandle newCustom, MethodHandle stockGoals, MethodHandle addToVisible,
                        MethodHandle removeFromVisible) {
            this.visible = visible;
            this.recent = recent;
            this.getVisible = getVisible;
            this.variantMap = variantMap;
            this.arrayVariants = arrayVariants;
            this.setVariants = setVariants;
            this.stockId = stockId;
            this.customVariant = customVariant;
            this.newStock = newStock;
            this.newCustom = newCustom;
            this.stockGoals = stockGoals;
            this.addToVisible = addToVisible;
            this.removeFromVisible = removeFromVisible;
        }

        static Handles resolve(Class<?> svd) throws Throwable {
            ClassLoader loader = svd.getClassLoader();
            Class<?> array = Class.forName(svd.getName() + "$VariantArray", false, loader);
            Class<?> set = Class.forName(svd.getName() + "$VariantSet", false, loader);
            Class<?> resolver = Class.forName(svd.getName() + "$VariantResolver", false, loader);
            Class<?> spec = Class.forName("com.fs.starfarer.loading.specs.HullVariantSpec", false, loader);
            MethodHandles.Lookup pub = MethodHandles.publicLookup();
            MethodHandles.Lookup priv = MethodHandles.privateLookupIn(svd, MethodHandles.lookup());
            return new Handles(
                    priv.findGetter(svd, "visible", Map.class).asType(MethodType.methodType(Object.class, Object.class)),
                    priv.findGetter(svd, "recent", Map.class).asType(MethodType.methodType(Object.class, Object.class)),
                    pub.findVirtual(svd, "getVisible", MethodType.methodType(array, String.class))
                            .asType(MethodType.methodType(Object.class, Object.class, String.class)),
                    pub.findVirtual(svd, "getVariantMap", MethodType.methodType(Map.class))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    pub.findVirtual(array, "getVariants", MethodType.methodType(List.class))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    pub.findVirtual(set, "getVariants", MethodType.methodType(List.class))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    pub.findGetter(resolver, "variantIdIfStock", String.class)
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    pub.findGetter(resolver, "variant", spec)
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    pub.findConstructor(resolver, MethodType.methodType(void.class, String.class))
                            .asType(MethodType.methodType(Object.class, String.class)),
                    pub.findConstructor(resolver, MethodType.methodType(void.class, spec))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    pub.findStatic(svd, "getStockGoalVariants", MethodType.methodType(List.class, String.class))
                            .asType(MethodType.methodType(Object.class, String.class)),
                    pub.findVirtual(svd, "addToVisible", MethodType.methodType(void.class, int.class, spec))
                            .asType(MethodType.methodType(void.class, Object.class, int.class, Object.class)),
                    pub.findVirtual(svd, "removeFromVisible", MethodType.methodType(void.class, int.class, spec))
                            .asType(MethodType.methodType(void.class, Object.class, int.class, Object.class)));
        }
    }

    // ---- custom production -----------------------------------------------------------------------

    static final class Production implements CoopProductionShare.Engine, CoopProductionHold.Engine {
        private CoopProductionHold hold;

        void setHold(CoopProductionHold hold) {
            this.hold = hold;
        }

        private static FactionProductionAPI production() {
            FactionAPI pf = playerFaction();
            return pf == null ? null : pf.getProduction();
        }

        @Override
        public CoopProductionShare.Book book() {
            FactionProductionAPI prod = production();
            if (prod == null) {
                return null;
            }
            MarketAPI point = hold != null && hold.held() != null ? hold.held() : prod.getGatheringPoint();
            List<CoopProductionShare.Order> orders = new ArrayList<>();
            for (FactionProductionAPI.ItemInProductionAPI item : prod.getCurrent()) {
                if (item == null || item.getType() == null || item.getSpecId() == null) {
                    continue;
                }
                orders.add(new CoopProductionShare.Order(item.getType().name(), item.getSpecId(), item.getQuantity()));
            }
            return new CoopProductionShare.Book(point == null ? "" : point.getId(), orders);
        }

        @Override
        public boolean setBook(CoopProductionShare.Book book) {
            FactionProductionAPI prod = production();
            if (prod == null) {
                return false;
            }
            MarketAPI point = null;
            if (!book.gatheringPointId().isEmpty()) {
                point = Global.getSector().getEconomy().getMarket(book.gatheringPointId());
                if (point == null || !point.isPlayerOwned()) {
                    CoopLog.warn(CoopFactionShareLive.class, "Coop shared production: delivery point "
                            + book.gatheringPointId() + " is not a colony here yet; holding the order book");
                    return false;
                }
            }
            if (hold == null || hold.held() == null) {
                prod.setGatheringPoint(point);
            }
            // clear() parks every line with build progress in the engine's interrupted list and
            // addItem takes it back from there, so re-adding in the partner's order keeps progress.
            prod.clear();
            for (CoopProductionShare.Order order : book.orders()) {
                FactionProductionAPI.ProductionItemType type;
                try {
                    type = FactionProductionAPI.ProductionItemType.valueOf(order.type());
                } catch (IllegalArgumentException ex) {
                    continue;
                }
                if (!specExists(type, order.specId())) {
                    CoopLog.info(CoopFactionShareLive.class, "Coop shared production: " + type + " "
                            + order.specId() + " is not in this game; that line is left out");
                    continue;
                }
                prod.addItem(type, order.specId(), order.quantity());
            }
            return true;
        }

        private static boolean specExists(FactionProductionAPI.ProductionItemType type, String id) {
            try {
                return switch (type) {
                    case SHIP -> Global.getSettings().getHullSpec(id) != null;
                    case WEAPON -> Global.getSettings().getWeaponSpec(id) != null;
                    case FIGHTER -> Global.getSettings().getFighterWingSpec(id) != null;
                };
            } catch (RuntimeException ex) {
                return false;
            }
        }

        @Override
        public MarketAPI gatheringPoint() {
            FactionProductionAPI prod = production();
            return prod == null ? null : prod.getGatheringPoint();
        }

        @Override
        public void setGatheringPoint(MarketAPI market) {
            FactionProductionAPI prod = production();
            if (prod != null) {
                prod.setGatheringPoint(market);
            }
        }

        @Override
        public int lastIterIndex() {
            return (int) Global.getSettings().getFloat("economyIterPerMonth") - 1;
        }
    }

    // ---- administrators --------------------------------------------------------------------------

    static final class Admins implements CoopAdminShare.Engine {
        private MethodHandle adminField;
        private boolean adminFieldTried;

        private static CharacterDataAPI data() {
            SectorAPI sector = Global.getSector();
            return sector == null ? null : sector.getCharacterData();
        }

        @Override
        public Map<String, String> roster() {
            CharacterDataAPI data = data();
            if (data == null || data.getAdmins() == null) {
                return null;
            }
            Map<String, String> out = new LinkedHashMap<>();
            for (AdminData admin : data.getAdmins()) {
                PersonAPI person = admin == null ? null : admin.getPerson();
                if (person == null || person.getId() == null || person.getId().isEmpty() || person.isAICore()) {
                    continue;
                }
                String detail = sharedDetail(person);
                if (detail != null) {
                    out.put(person.getId(), detail);
                }
            }
            return out;
        }

        /**
         * The detail an administrator was first shared with, kept in their memory so both games read
         * the same text for the same person (a rebuilt person's re-capture could order skills
         * differently, and two texts for one id would never settle).
         */
        private static String sharedDetail(PersonAPI person) {
            MemoryAPI memory = person.getMemoryWithoutUpdate();
            if (memory != null && memory.contains(ADMIN_DETAIL_KEY)) {
                Object stored = memory.get(ADMIN_DETAIL_KEY);
                if (stored instanceof String text && !text.isEmpty()) {
                    return text;
                }
            }
            CoopPersonDetail detail = capture(person);
            if (detail == null) {
                return null;
            }
            String encoded = detail.encode();
            if (memory != null) {
                memory.set(ADMIN_DETAIL_KEY, encoded);
            }
            return encoded;
        }

        private static CoopPersonDetail capture(PersonAPI person) {
            try {
                FullName name = person.getName();
                MemoryAPI memory = person.getMemoryWithoutUpdate();
                int tier = memory != null && memory.contains(OME_ADMIN_TIER) ? memory.getInt(OME_ADMIN_TIER) : 0;
                Map<String, Float> skills = new LinkedHashMap<>();
                if (person.getStats() != null && person.getStats().getSkillsCopy() != null) {
                    for (MutableCharacterStatsAPI.SkillLevelAPI skill : person.getStats().getSkillsCopy()) {
                        if (skill != null && skill.getSkill() != null && skill.getSkill().getId() != null
                                && skill.getLevel() > 0f) {
                            skills.put(skill.getSkill().getId(), skill.getLevel());
                        }
                    }
                }
                return new CoopPersonDetail(person.getId(),
                        name == null ? "" : name.getFirst(),
                        name == null ? "" : name.getLast(),
                        person.getGender() == null ? FullName.Gender.ANY.name() : person.getGender().name(),
                        person.getPortraitSprite(),
                        person.getPersonalityAPI() == null ? "" : person.getPersonalityAPI().getId(),
                        person.getRankId(),
                        person.getPostId(),
                        person.getFaction() == null ? "" : person.getFaction().getId(),
                        person.getStats() == null ? 0 : person.getStats().getLevel(),
                        person.getStats() == null ? 0L : person.getStats().getXP(),
                        CoopPersonDetail.Role.ADMIN,
                        0, 0, tier, 0f, skills);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopFactionShareLive.class, "Coop shared administrators: could not read "
                        + person.getId(), ex);
                return null;
            }
        }

        @Override
        public boolean hire(String personId, String detail) {
            CharacterDataAPI data = data();
            if (data == null) {
                return false;
            }
            CoopPersonDetail decoded;
            try {
                decoded = CoopPersonDetail.decode(detail);
            } catch (RuntimeException ex) {
                CoopLog.warn(CoopFactionShareLive.class, "Coop shared administrators: bad detail for " + personId, ex);
                return true; // nothing to retry: the text will not improve
            }
            PersonAPI person = CoopCampaignReplicator.buildPerson(decoded);
            if (person == null) {
                return false;
            }
            if (person.getMemoryWithoutUpdate() != null) {
                person.getMemoryWithoutUpdate().set(ADMIN_DETAIL_KEY, detail);
            }
            data.addAdmin(person);
            CoopLog.info(CoopFactionShareLive.class, "Coop shared administrators: hired " + personId
                    + " (hired by the partner)");
            return true;
        }

        @Override
        public boolean dismiss(String personId) {
            CharacterDataAPI data = data();
            if (data == null) {
                return false;
            }
            for (AdminData admin : new ArrayList<>(data.getAdmins())) {
                PersonAPI person = admin == null ? null : admin.getPerson();
                if (person == null || !personId.equals(person.getId())) {
                    continue;
                }
                for (MarketAPI market : playerColonies()) {
                    PersonAPI governor = governorOf(market);
                    if (governor != null && personId.equals(governor.getId())) {
                        market.setAdmin(null);
                        market.getAdmin(); // vanilla's own fallback: the player governs
                    }
                }
                data.removeAdmin(person);
                CoopLog.info(CoopFactionShareLive.class, "Coop shared administrators: let go " + personId
                        + " (let go by the partner)");
            }
            return true;
        }

        @Override
        public Set<String> dismissed() {
            SectorAPI sector = Global.getSector();
            Object stored = sector == null || sector.getPersistentData() == null
                    ? null : sector.getPersistentData().get(DISMISSED_KEY);
            Set<String> out = new LinkedHashSet<>();
            if (stored instanceof String text) {
                for (String id : text.split("\n")) {
                    if (!id.isEmpty()) {
                        out.add(id);
                    }
                }
            }
            return out;
        }

        @Override
        public void markDismissed(String personId) {
            SectorAPI sector = Global.getSector();
            if (sector == null || sector.getPersistentData() == null || personId == null || personId.isEmpty()) {
                return;
            }
            Set<String> ids = dismissed();
            if (ids.add(personId)) {
                sector.getPersistentData().put(DISMISSED_KEY, String.join("\n", ids));
            }
        }

        @Override
        public Map<String, String> governors() {
            CharacterDataAPI data = data();
            if (data == null) {
                return null;
            }
            Set<String> rostered = new HashSet<>();
            for (AdminData admin : data.getAdmins()) {
                if (admin != null && admin.getPerson() != null && admin.getPerson().getId() != null) {
                    rostered.add(admin.getPerson().getId());
                }
            }
            Map<String, String> out = new LinkedHashMap<>();
            for (MarketAPI market : playerColonies()) {
                out.put(market.getId(), token(governorOf(market), rostered));
            }
            return out;
        }

        private static String token(PersonAPI governor, Set<String> rostered) {
            SectorAPI sector = Global.getSector();
            if (governor == null || governor.isDefault() || governor.isPlayer()
                    || (sector != null && governor == sector.getPlayerPerson())) {
                return CoopAdminShare.SELF;
            }
            if (governor.isAICore() && governor.getAICoreId() != null) {
                return CoopAdminShare.CORE_PREFIX + governor.getAICoreId();
            }
            if (governor.getId() != null && rostered.contains(governor.getId())) {
                return CoopAdminShare.PERSON_PREFIX + governor.getId();
            }
            return "?:" + governor.getId();
        }

        @Override
        public boolean setGovernors(Map<String, String> wanted) {
            CharacterDataAPI data = data();
            if (data == null) {
                return false;
            }
            Map<String, PersonAPI> roster = new HashMap<>();
            for (AdminData admin : data.getAdmins()) {
                if (admin != null && admin.getPerson() != null && admin.getPerson().getId() != null) {
                    roster.put(admin.getPerson().getId(), admin.getPerson());
                }
            }
            boolean ok = true;
            for (Map.Entry<String, String> entry : wanted.entrySet()) {
                MarketAPI market = Global.getSector().getEconomy().getMarket(entry.getKey());
                if (market == null || !market.isPlayerOwned()) {
                    continue;
                }
                String current = token(governorOf(market), roster.keySet());
                if (current.startsWith("?:")) {
                    continue; // someone this game cannot describe governs it here: left alone
                }
                String token = entry.getValue();
                if (CoopAdminShare.SELF.equals(token)) {
                    market.setAdmin(null);
                    market.getAdmin(); // vanilla's own fallback: the player governs
                } else if (token.startsWith(CoopAdminShare.PERSON_PREFIX)) {
                    PersonAPI person = roster.get(token.substring(CoopAdminShare.PERSON_PREFIX.length()));
                    if (person == null) {
                        ok = false; // not hired here yet; the roster section is on its way
                        continue;
                    }
                    market.setAdmin(person);
                } else if (token.startsWith(CoopAdminShare.CORE_PREFIX)) {
                    String core = token.substring(CoopAdminShare.CORE_PREFIX.length());
                    AICoreAdminPlugin plugin = Misc.getAICoreAdminPlugin(core);
                    PersonAPI person = plugin == null ? null : plugin.createPerson(core, Factions.PLAYER, 0L);
                    if (person == null) {
                        ok = false;
                        continue;
                    }
                    market.setAdmin(person);
                }
            }
            relinkAdmins(data);
            return ok;
        }

        /**
         * {@code Market.setAdmin} clears the previous governor's {@code AdminData} market but never sets
         * the new one's (RC9 bytecode); the assignment screen reads that back-pointer, so it is rebuilt
         * from the markets after every change.
         */
        private void relinkAdmins(CharacterDataAPI data) {
            Map<String, MarketAPI> governs = new HashMap<>();
            for (MarketAPI market : playerColonies()) {
                PersonAPI governor = governorOf(market);
                if (governor != null && governor.getId() != null) {
                    governs.put(governor.getId(), market);
                }
            }
            for (AdminData admin : data.getAdmins()) {
                if (admin != null && admin.getPerson() != null) {
                    admin.setMarket(governs.get(admin.getPerson().getId()));
                }
            }
        }

        /**
         * The market's governor without {@code Market.getAdmin()}'s side effect (it creates a default
         * person when there is none): the private {@code admin} field, falling back to the getter.
         */
        private PersonAPI governorOf(MarketAPI market) {
            if (!adminFieldTried) {
                adminFieldTried = true;
                try {
                    Class<?> marketClass = market.getClass();
                    Class<?> personClass = Class.forName("com.fs.starfarer.rpg.Person", false,
                            marketClass.getClassLoader());
                    adminField = MethodHandles.privateLookupIn(marketClass, MethodHandles.lookup())
                            .findGetter(marketClass, "admin", personClass)
                            .asType(MethodType.methodType(Object.class, Object.class));
                } catch (Throwable ex) {
                    CoopLog.info(CoopFactionShareLive.class, "Coop shared administrators: reading governors"
                            + " through getAdmin() (" + ex + ")");
                    adminField = null;
                }
            }
            if (adminField != null) {
                try {
                    Object admin = adminField.invoke(market);
                    return admin instanceof PersonAPI person ? person : null;
                } catch (Throwable ex) {
                    adminField = null;
                }
            }
            return market.getAdmin();
        }
    }

    // ---- construction refunds --------------------------------------------------------------------

    static final class Refunds implements CoopConstructionRefunds.Engine {
        @Override
        public Map<String, List<CoopConstructionRefunds.Item>> queues() {
            Map<String, List<CoopConstructionRefunds.Item>> out = new LinkedHashMap<>();
            for (MarketAPI market : playerColonies()) {
                ConstructionQueue queue = market.getConstructionQueue();
                List<CoopConstructionRefunds.Item> items = new ArrayList<>();
                if (queue != null && queue.getItems() != null) {
                    for (ConstructionQueue.ConstructionQueueItem item : queue.getItems()) {
                        if (item != null && item.id != null) {
                            items.add(new CoopConstructionRefunds.Item(item.id, item.cost));
                        }
                    }
                }
                out.put(market.getId(), items);
            }
            return out;
        }

        @Override
        public boolean hasIndustry(String marketId, String industryId) {
            MarketAPI market = Global.getSector().getEconomy().getMarket(marketId);
            return market == null || market.hasIndustry(industryId);
        }

        @Override
        public long deduct(long amount) {
            return CoopColonyIncome.deductFromLocalPlayer(amount);
        }
    }
}
