package coop.campaign;

import coop.campaign.CoopStoryOutcomes.Change;
import coop.campaign.CoopStoryOutcomes.Family;
import coop.campaign.CoopStoryOutcomes.Scope;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The #81 allow-list and the wire form of a story change. */
class CoopStoryOutcomesTest {

    @Test
    void theIssuesNamedOutcomesAreShared() {
        // Kanta's favour, the Persean League membership, House Hannan.
        assertTrue(CoopStoryOutcomes.allowed(Scope.PLAYER, "$kantaProtection"));
        assertTrue(CoopStoryOutcomes.allowed(Scope.PLAYER, "$everHadKantaProtection"));
        assertTrue(CoopStoryOutcomes.allowed(Scope.PLAYER, "$isLeagueMember"));
        assertTrue(CoopStoryOutcomes.allowed(Scope.PLAYER, "$payingHouseHannan"));
        assertTrue(CoopStoryOutcomes.allowed(Scope.PLAYER, "$agreedToPayHouseHannanAgain"));
        assertTrue(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$didKantasDenIntro"));
        assertTrue(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$gaveHamatsuToKanta"));
    }

    @Test
    void storyMissionKeysAreSharedThroughTheirFamily() {
        assertEquals("sdtu", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$sdtu_completed").id());
        assertEquals("sdtu", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$sdtuHintedRaoInvolvement").id());
        assertEquals("sdtu", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$gotHyderTrust").id());
        assertEquals("pk", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$gavePKtoDiktat").id());
        assertEquals("gaATG", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$gaATG_foundZal").id());
        assertEquals("bffi", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$bornanewBadBoy").id());
        assertEquals("lke", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$lkeLiedToVirens").id());
        assertTrue(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$lpp_completed"));
        assertTrue(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$gaFC_madeSiyavongAngry"));
    }

    @Test
    void gaIntroAndGaIntro2AreDifferentMissions() {
        assertEquals("gaIntro2", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$gaIntro2found").id());
        assertEquals("gaIntro2", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$gaIntro2_completed").id());
        assertEquals("gaIntro", CoopStoryOutcomes.familyOf(Scope.GLOBAL, "$gaIntro_x").id());
    }

    @Test
    void aRunningMissionsOwnStateIsNeverShared() {
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$sdtu_ref"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$sdtu_inProgress"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$pk_stage"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$gaIntro2_ref"));
    }

    @Test
    void everythingElseStaysOnItsOwnGame() {
        // The character's personal record.
        assertFalse(CoopStoryOutcomes.allowed(Scope.PLAYER, "$metKanta"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.PLAYER, "$metReynardHannan"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.PLAYER, "$luddicAttitudeFaithful"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.PLAYER, "$ethosCynical"));
        // Families are sector memory only: a mission's prefix in character memory is personal.
        assertFalse(CoopStoryOutcomes.allowed(Scope.PLAYER, "$bffi_saidHardened"));
        // Other channels own these.
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$canScanGates"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$gatesActive"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.PLAYER, "$fcm_faction"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$coopIsGuest"));
        // Malformed.
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "sdtu_completed"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, "$"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.GLOBAL, null));
        assertFalse(CoopStoryOutcomes.allowed(null, "$kantaProtection"));
    }

    @Test
    void marketAndPersonMemoryShareOnlyStoryFamilyKeys() {
        assertTrue(CoopStoryOutcomes.allowed(Scope.MARKET, "chicomoztoc:$affk_bombardedColony"));
        assertTrue(CoopStoryOutcomes.allowed(Scope.PERSON, "kanta:$gaATG_talkToKanta"));
        assertEquals("affk", CoopStoryOutcomes.familyOf(Scope.MARKET, "chicomoztoc:$affk_completed").id());
        // Never a running mission's own state, never a non-story key, never a malformed key.
        assertFalse(CoopStoryOutcomes.allowed(Scope.MARKET, "chicomoztoc:$affk_ref"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.MARKET, "chicomoztoc:$affk_inProgress"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.MARKET, "chicomoztoc:$tradeDisrupted"));
        assertFalse(CoopStoryOutcomes.allowed(Scope.MARKET, "$affk_completed"), "no holder");
        assertFalse(CoopStoryOutcomes.allowed(Scope.MARKET, ":$affk_completed"), "empty holder");
        assertFalse(CoopStoryOutcomes.allowed(Scope.PERSON, "kanta:$didKantasDenIntro"),
                "a sector-only key in a person's memory is not that outcome");
        assertNull(CoopStoryOutcomes.familyOf(Scope.PLAYER, "$affk_completed"));
    }

    @Test
    void aHeldKeyRoundTripsThroughItsEntityIdWithAColonInItsHolder() {
        String key = CoopStoryOutcomes.heldKey("market:odd_id", "$pk_completed");
        assertEquals("market:odd_id", CoopStoryOutcomes.holderId(key));
        assertEquals("$pk_completed", CoopStoryOutcomes.memoryKey(key));
        CoopStoryOutcomes.Ref ref = CoopStoryOutcomes.parseEntityId(CoopStoryOutcomes.entityId(Scope.MARKET, key));
        assertEquals(Scope.MARKET, ref.scope());
        assertEquals(key, ref.key());
        CoopStoryOutcomes.Change change = CoopStoryOutcomes.Change.decode(
                CoopStoryOutcomes.entityId(Scope.PERSON, "baird:$gaKA_x"), "-|b:true|0");
        assertEquals(Scope.PERSON, change.scope());
    }

    @Test
    void everyListedKeyIsAllowedAndNoKeyBelongsToTwoMissions() {
        for (String key : CoopStoryOutcomes.GLOBAL_KEYS) {
            assertTrue(CoopStoryOutcomes.allowed(Scope.GLOBAL, key), key);
            assertNull(CoopStoryOutcomes.familyOf(Scope.GLOBAL, key),
                    key + " is a single outcome and also in a family");
        }
        for (String key : CoopStoryOutcomes.PLAYER_KEYS) {
            assertTrue(CoopStoryOutcomes.allowed(Scope.PLAYER, key), key);
        }
        Set<String> ids = new HashSet<>();
        for (Family family : CoopStoryOutcomes.FAMILIES) {
            assertTrue(ids.add(family.id()), "duplicate family " + family.id());
            assertTrue(family.refKey().endsWith("_ref"), family.id());
            for (String extra : family.extraKeys()) {
                assertEquals(family, CoopStoryOutcomes.familyOf(Scope.GLOBAL, extra),
                        extra + " is claimed by an earlier family");
            }
            for (Family other : CoopStoryOutcomes.FAMILIES) {
                if (other != family) {
                    assertFalse(other.covers(family.refKey()),
                            other.id() + " covers " + family.id() + "'s reference");
                }
            }
        }
    }

    @Test
    void entityIdsRoundTrip() {
        String id = CoopStoryOutcomes.entityId(Scope.PLAYER, "$kantaProtection");
        assertEquals("coop:story:p:$kantaProtection", id);
        CoopStoryOutcomes.Ref ref = CoopStoryOutcomes.parseEntityId(id);
        assertEquals(Scope.PLAYER, ref.scope());
        assertEquals("$kantaProtection", ref.key());
        assertNull(CoopStoryOutcomes.parseEntityId("coop:commission"));
        assertNull(CoopStoryOutcomes.parseEntityId("coop:story:x:$a"));
        assertNull(CoopStoryOutcomes.parseEntityId("coop:story:g:"));
    }

    @Test
    void onlyPlainValuesHaveAWireForm() {
        assertEquals("b:true", CoopStoryOutcomes.encodeValue(true));
        assertEquals("i:3", CoopStoryOutcomes.encodeValue(3));
        assertEquals("f:1.5", CoopStoryOutcomes.encodeValue(1.5f));
        assertEquals("s:Jeff", CoopStoryOutcomes.encodeValue("Jeff"));
        assertEquals(CoopStoryOutcomes.ABSENT, CoopStoryOutcomes.encodeValue(null));
        assertNull(CoopStoryOutcomes.encodeValue(new Object()), "a mission or entity reference");
        assertEquals(Boolean.TRUE, CoopStoryOutcomes.decodeValue("b:true"));
        assertEquals(3, CoopStoryOutcomes.decodeValue("i:3"));
        assertEquals(4L, CoopStoryOutcomes.decodeValue("l:4"));
        assertEquals(1.5f, CoopStoryOutcomes.decodeValue("f:1.5"));
        assertEquals("a|b", CoopStoryOutcomes.decodeValue("s:a|b"));
        assertNull(CoopStoryOutcomes.decodeValue(CoopStoryOutcomes.ABSENT));
        assertThrows(IllegalArgumentException.class, () -> CoopStoryOutcomes.decodeValue("x:1"));
    }

    @Test
    void aChangeRoundTripsThroughItsPayloadEvenWithBarsInAString() {
        Change change = new Change(Scope.GLOBAL, "$jethroName", "s:Je|ff", "s:Jethro\nII", 0f);
        Change back = Change.decode(change.entityId(), change.payload());
        assertEquals(change, back);
        Change expiring = new Change(Scope.PLAYER, "$patherAgreement", "-", "b:true", 365f);
        assertEquals(365f, Change.decode(expiring.entityId(), expiring.payload()).expireDays());
    }

    @Test
    void aMalformedPayloadDecodesToNothing() {
        String id = CoopStoryOutcomes.entityId(Scope.GLOBAL, "$didKantasDenIntro");
        assertNull(Change.decode(id, "b:true"));
        assertNull(Change.decode(id, "-|q:1|0"));
        assertNull(Change.decode(id, "-|b:true|soon"));
        assertNull(Change.decode("market_jangala", "-|b:true|0"));
        assertNotNull(Change.decode(id, "-|b:true|0"));
    }
}
