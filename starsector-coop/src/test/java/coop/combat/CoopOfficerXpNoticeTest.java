package coop.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Issue #82: the owner's one feed line for officer XP earned in the partner's battle. */
class CoopOfficerXpNoticeTest {

    @Test
    void oneOfficerIsOneLineOnceTheGrantsStopComing() {
        CoopOfficerXpNotice notice = new CoopOfficerXpNotice();
        notice.add("Jane Doe", "ISS Kite", 1200L, 1000L);
        assertEquals("", notice.take("Sam", 1000L + CoopOfficerXpNotice.QUIET_MILLIS - 1), "more may still come");
        assertEquals("Coop: Jane Doe (ISS Kite) gained 1,200 XP fighting alongside Sam.",
                notice.take("Sam", 1000L + CoopOfficerXpNotice.QUIET_MILLIS));
        assertEquals("", notice.take("Sam", 99_999L), "said once");
    }

    @Test
    void manyOfficersAreOneLineWithATotal() {
        CoopOfficerXpNotice notice = new CoopOfficerXpNotice();
        notice.add("Jane Doe", "ISS Kite", 1200L, 0L);
        notice.add("Bob Ray", "ISS Wolf", 800L, 10L);
        notice.add("Ann Lee", "ISS Hound", 500L, 20L);
        notice.add("Kim Orr", "ISS Lasher", 2600L, 30L);
        notice.add("Jane Doe", "ISS Kite", 0L, 40L);
        assertEquals("Coop: 4 of your officers gained 5,100 XP fighting alongside Sam (Jane Doe (ISS Kite) 1,200,"
                        + " Bob Ray (ISS Wolf) 800, Ann Lee (ISS Hound) 500 and 1 more).",
                notice.take("Sam", 30L + CoopOfficerXpNotice.QUIET_MILLIS));
    }

    @Test
    void nothingWithoutXpAndAPlainNameWhenThePartnerIsUnknown() {
        CoopOfficerXpNotice notice = new CoopOfficerXpNotice();
        notice.add("Jane Doe", "ISS Kite", 0L, 0L);
        assertEquals("", notice.take("Sam", 10_000L));
        notice.add("", "", 50L, 0L);
        assertEquals("Coop: an officer gained 50 XP fighting alongside your partner.", notice.take(" ", 10_000L));
    }
}
