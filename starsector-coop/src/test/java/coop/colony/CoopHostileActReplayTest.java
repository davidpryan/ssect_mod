package coop.colony;

import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.ColonyPlayerHostileActListener;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopHostileActReplayTest {

    private static CoopRaidOutcomeSync.Outcome outcome(CoopRaidOutcomeSync.Kind kind, String... industries) {
        List<CoopRaidOutcomeSync.IndustryState> states = new ArrayList<>();
        for (String id : industries) {
            states.add(new CoopRaidOutcomeSync.IndustryState(id, 30f, "", "", ""));
        }
        return new CoopRaidOutcomeSync.Outcome("guest-player:1", kind, "market_eochu", "guest-player",
                6, 2, "raid", false, false, false, states, List.of());
    }

    private static Industry industry(String id) {
        return (Industry) Proxy.newProxyInstance(Industry.class.getClassLoader(), new Class<?>[]{Industry.class},
                (p, m, a) -> switch (m.getName()) {
                    case "getId" -> id;
                    case "toString" -> "industry " + id;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> null;
                });
    }

    private static MarketAPI market(Map<String, Industry> industries) {
        return (MarketAPI) Proxy.newProxyInstance(MarketAPI.class.getClassLoader(), new Class<?>[]{MarketAPI.class},
                (p, m, a) -> switch (m.getName()) {
                    case "getIndustry" -> industries.get((String) a[0]);
                    case "getId" -> "market_eochu";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> null;
                });
    }

    /** Records every call; throws first when asked to. */
    private static final class Recording implements ColonyPlayerHostileActListener {
        final List<String> calls = new ArrayList<>();
        final List<MarketCMD.TempData> data = new ArrayList<>();
        final List<Industry> industries = new ArrayList<>();
        boolean dialogSeen;
        boolean fail;

        @Override
        public void reportRaidForValuablesFinishedBeforeCargoShown(InteractionDialogAPI dialog, MarketAPI market,
                                                                   MarketCMD.TempData actionData, CargoAPI cargo) {
            calls.add("valuables");
        }

        @Override
        public void reportRaidToDisruptFinished(InteractionDialogAPI dialog, MarketAPI market,
                                                MarketCMD.TempData actionData, Industry industry) {
            if (fail) {
                throw new IllegalStateException("boom");
            }
            dialogSeen |= dialog != null;
            calls.add("disrupt");
            data.add(actionData);
            industries.add(industry);
        }

        @Override
        public void reportTacticalBombardmentFinished(InteractionDialogAPI dialog, MarketAPI market,
                                                      MarketCMD.TempData actionData) {
            calls.add("tactical");
            data.add(actionData);
        }

        @Override
        public void reportSaturationBombardmentFinished(InteractionDialogAPI dialog, MarketAPI market,
                                                        MarketCMD.TempData actionData) {
            calls.add("saturation");
            data.add(actionData);
        }
    }

    @Test
    void aDisruptRaidIsOneCallPerIndustryAndABombardmentIsOne() {
        assertEquals(2, CoopHostileActReplay.callsFor(
                outcome(CoopRaidOutcomeSync.Kind.RAID_DISRUPT, "heavyindustry", "spaceport")).size());
        List<CoopHostileActReplay.Call> tactical = CoopHostileActReplay.callsFor(
                outcome(CoopRaidOutcomeSync.Kind.BOMBARD_TACTICAL, "heavyindustry", "spaceport"));
        assertEquals(1, tactical.size());
        assertNull(tactical.get(0).industryId());
        assertEquals(1, CoopHostileActReplay.callsFor(outcome(CoopRaidOutcomeSync.Kind.BOMBARD_SATURATION)).size());
        assertTrue(CoopHostileActReplay.callsFor(outcome(CoopRaidOutcomeSync.Kind.RAID_VALUABLES, "x")).isEmpty(),
                "no listener on the list reads a raid for valuables");
        assertTrue(CoopHostileActReplay.callsFor(null).isEmpty());
    }

    @Test
    void onlyTheCheckedVanillaListenersAreTold() {
        assertTrue(CoopHostileActReplay.tells(
                "com.fs.starfarer.api.impl.campaign.intel.events.TriTachyonHostileActivityFactor"));
        assertTrue(CoopHostileActReplay.tells(
                "com.fs.starfarer.api.impl.campaign.intel.events.PerseanLeagueHostileActivityFactor"));
        assertTrue(CoopHostileActReplay.tells(
                "com.fs.starfarer.api.impl.campaign.intel.events.LuddicChurchHostileActivityFactor"));
        assertTrue(CoopHostileActReplay.tells("com.fs.starfarer.api.impl.campaign.plog.PlaythroughLog"));
        assertFalse(CoopHostileActReplay.tells("coop.colony.CoopRaidOutcomeSync$HostileActCapture"),
                "the mod's own capture would echo the act back");
        assertFalse(CoopHostileActReplay.tells("com.fs.starfarer.api.impl.campaign.missions.BaseDisruptIndustry"),
                "missions are the shared-missions path's");
        assertFalse(CoopHostileActReplay.tells(null));
    }

    @Test
    void theListNamesRealRc9HostileActListeners() throws Exception {
        for (String name : CoopHostileActReplay.TOLD) {
            Class<?> type = Class.forName(name, false, getClass().getClassLoader());
            assertTrue(ColonyPlayerHostileActListener.class.isAssignableFrom(type), name);
        }
    }

    @Test
    void theReplayCallsEachToldListenerWithTheIndustryAndTheActType() {
        Industry heavy = industry("heavyindustry");
        MarketAPI market = market(Map.of("heavyindustry", heavy));
        Recording told = new Recording();

        int calls = CoopHostileActReplay.replay(
                outcome(CoopRaidOutcomeSync.Kind.RAID_DISRUPT, "heavyindustry", "gone"), market,
                List.of(told), name -> name.equals(Recording.class.getName()));
        assertEquals(1, calls, "the industry the host does not have is skipped");
        assertEquals(List.of("disrupt"), told.calls);
        assertSame(heavy, told.industries.get(0));
        assertSame(heavy, told.data.get(0).target);
        assertEquals(MarketCMD.RaidType.DISRUPT, told.data.get(0).raidType);
        assertFalse(told.dialogSeen, "there is no dialog on the host");

        Recording bomb = new Recording();
        CoopHostileActReplay.replay(outcome(CoopRaidOutcomeSync.Kind.BOMBARD_TACTICAL), market,
                List.of(bomb), name -> true);
        assertEquals(List.of("tactical"), bomb.calls);
        assertEquals(MarketCMD.BombardType.TACTICAL, bomb.data.get(0).bombardType);
    }

    @Test
    void aListenerThatIsNotToldOrThrowsDoesNotStopTheRest() {
        MarketAPI market = market(Map.of("heavyindustry", industry("heavyindustry")));
        Recording failing = new Recording();
        failing.fail = true;
        Recording after = new Recording();

        int calls = CoopHostileActReplay.replay(outcome(CoopRaidOutcomeSync.Kind.RAID_DISRUPT, "heavyindustry"),
                market, java.util.Arrays.asList(null, failing, after), name -> true);

        assertEquals(1, calls);
        assertEquals(List.of("disrupt"), after.calls);

        Recording notTold = new Recording();
        assertEquals(0, CoopHostileActReplay.replay(outcome(CoopRaidOutcomeSync.Kind.BOMBARD_SATURATION),
                market, List.of(notTold), name -> false));
        assertTrue(notTold.calls.isEmpty());
    }
}
