package coop.seed;

import coop.net.CoopNetStartupConfig;

/**
 * Issue #138: a joining player gets the host's sector seed without typing it.
 *
 * <p>The guest builds its sector at New Game, before it has talked to the host, so the seed cannot
 * arrive in time for the first New Game. What can happen is this: the host puts the seed it was
 * started with ({@code coop.newGameSeed}) on its {@code SEED_LOCK_REQUEST}. When the guest's sector
 * came from a different seed, the guest writes the host's seed into its own
 * {@code saves/common/coop_options.json.data}, and the refusal tells the player to restart the game
 * and start a New Game. That New Game then builds the host's sector.
 *
 * <p>A restart, not just a second New Game in the same process: the forked shared
 * {@code Misc.random} is seeded once at application load ({@code CoopModPlugin.publishSeedForTheForks}),
 * so a second New Game in the same run would not reproduce the host's sector.
 *
 * <p>The seed is adopted only when it is the one the host's own sector was built from (the host's
 * configured seed equals its sector's seed string). A host that loaded an older campaign has a
 * configured seed for its <em>next</em> new game, not for the sector it is playing; a guest who
 * started a New Game against it needs that campaign's save instead, and gets the existing advice.
 */
public final class CoopSeedHandover {

    /** The optional {@code SEED_LOCK_REQUEST} field holding the seed the host was started with. */
    public static final String REQUEST_FIELD = "hostNewGameSeed";

    /** The line the guest adds to its seed-lock refusal when it has taken the host's seed. */
    public static final String REASON_PREFIX = "seedAdopted:";

    private CoopSeedHandover() {
    }

    /**
     * The seed the guest should take for its next New Game, or {@code ""} for none.
     *
     * @param hostSectorSeed the seed string of the host's loaded sector
     * @param hostConfiguredSeed the host's {@code coop.newGameSeed} as sent on the request
     * @param guestSectorSeed the seed string of the guest's loaded sector
     * @param hostCampaignNew whether the host minted its campaign id for this session (a campaign
     *        that has never had a session). A host campaign that already has one admits only a guest
     *        loading that campaign's save, so a New Game on the host's seed would be refused anyway.
     */
    public static String seedToAdopt(String hostSectorSeed, String hostConfiguredSeed, String guestSectorSeed,
                                     boolean hostCampaignNew) {
        if (!hostCampaignNew) {
            return "";
        }
        String configured = trim(hostConfiguredSeed);
        if (configured.isEmpty() || CoopNetStartupConfig.validateNewGameSeed(configured) != null) {
            return "";
        }
        if (!configured.equals(trim(hostSectorSeed))) {
            return "";
        }
        if (configured.equals(trim(guestSectorSeed))) {
            return "";
        }
        return configured;
    }

    /** The reason line for an adopted seed: {@code seedAdopted: MN-...}. */
    public static String reasonLine(String seed) {
        return REASON_PREFIX + " " + trim(seed);
    }

    /** The adopted seed named by a refusal's reason text, or {@code ""} when it names none. */
    public static String adoptedSeedIn(String reason) {
        if (reason == null) {
            return "";
        }
        for (String line : reason.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith(REASON_PREFIX)) {
                String seed = trimmed.substring(REASON_PREFIX.length()).trim();
                return CoopNetStartupConfig.validateNewGameSeed(seed) == null ? seed : "";
            }
        }
        return "";
    }

    /**
     * What the seed-mismatch dialog says once the guest has taken the host's seed: the one step left
     * is a restart and a New Game on the guest's side. {@code host} picks the wording for the host's
     * copy of the dialog.
     */
    public static String advice(boolean host, String seed) {
        String s = trim(seed);
        if (host) {
            return "The guest's sector was built from a different seed, so their game has taken yours ("
                    + s + ") for its next New Game. Keep your game running: they quit Starsector, start it"
                    + " again and start a New Game, and then join you.";
        }
        return "Your sector was built from a different seed than the host's. This game has taken the"
                + " host's seed (" + s + ") for its next New Game. Quit Starsector, start it again and"
                + " start a New Game; it will build the host's sector and join it. If you set a seed with"
                + " coop-mac.sh or coop-win.bat, that one still wins: run coop-mac.sh seed " + s
                + " (or coop-win.bat seed " + s + ") first.";
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
