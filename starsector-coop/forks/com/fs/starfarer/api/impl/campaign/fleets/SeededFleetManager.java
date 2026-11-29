/*
 * ==========================================================================================
 * COOP FORK - DO NOT EDIT GAMEPLAY LOGIC. Targeted guest-presence fork only.
 * ------------------------------------------------------------------------------------------
 * Starsector version : 0.98.5a-RC9
 * Original source     : starfarer.api.zip!/com/fs/starfarer/api/impl/campaign/fleets/SeededFleetManager.java
 *                       (copy of the 0.98a source; checked against the RC9 starfarer.api.jar
 *                       class: the same fields, methods, calls and constants in the same order)
 * Compiled into       : mods/coop/jars/coop-forks.jar (prepended to vmparams -classpath
 *                       ahead of starfarer.api.jar so the JVM resolves this copy first).
 *
 * Why fork: the base of RemnantSeededFleetManager, which owns the Remnant patrols of every
 * destroyed, suppressed and secondary Remnant system (RemnantThemeGenerator). It spawns a system's
 * seeded fleets only while the player is within inflateRangeLY (1 LY for Remnants) of the system and
 * despawns an undamaged one once the player is more than inflateRangeLY + DESPAWN_PAD_LY away. Both
 * terms read Global.getSector().getPlayerFleet(); on the host the co-op guest is a mirror fleet,
 * never the player fleet, so a guest exploring a Remnant system on its own found it empty, and a
 * guest already fighting there saw the patrols vanish the moment the host flew off.
 *
 * The fork adds the co-op guest's presence entity - published by coop.presence.CoopPresenceRegistry -
 * as a second candidate in both distance terms: nearest player wins. Every edit is guarded on
 * presence != null; nothing is reordered and no instance field is added (this is an EveryFrameScript
 * XStream-serialised into saves, so a new field would change the save shape). With no registered
 * presence every code path below evaluates exactly as vanilla does.
 *
 * Spawn geometry: not player-relative. Every spawnFleet() implementation places the fleet in the
 * managed system (RemnantSeededFleetManager: dormant ones orbit a guarded entity, active ones patrol
 * the system), so the nearer player decides only whether the fleets exist.
 *
 * Edits (all tagged "COOP FORK" inline):
 *   - advance(...) distFromSystem          - min over {player, presence}; drives the spawn
 *   - advance(...) dist (per seeded fleet) - min over {player, presence}; despawn gate
 *
 * Version drift guard: on first use of the presence term the running game version is checked
 * against CoopPresenceRegistry.PINNED_VERSION; on a mismatch one loud warning is logged and the
 * presence term is disabled for the process, leaving stock behaviour.
 *
 * Sibling presence forks (same mechanism, same guard): RouteManager, PlayerVisibleFleetManager,
 * DisposableFleetManager, SourceBasedFleetManager, DisposableHostileActivityFleetManager,
 * DisposableThreatFleetManager.
 * ==========================================================================================
 */
package com.fs.starfarer.api.impl.campaign.fleets;

import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.CampaignEventListener.FleetDespawnReason;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.util.Misc;

public abstract class SeededFleetManager implements FleetEventListener, EveryFrameScript{

	public static float DESPAWN_PAD_LY = 1f;
	
	public static class SeededFleet {
		public long seed;
		public int points;
		public CampaignFleetAPI fleet;
	}
	
	protected List<SeededFleet> fleets = new ArrayList<SeededFleet>();
	protected float inflateRangeLY = 5f;
	protected StarSystemAPI system;
	
	public static boolean DEBUG = false;
	
	public SeededFleetManager(StarSystemAPI system, float inflateRangeLY) {
		this.system = system;
		this.inflateRangeLY = inflateRangeLY;
	}
	
	public void addSeed(long seed) {
		SeededFleet f = new SeededFleet();
		f.seed = seed;
		fleets.add(f);
	}
	
	public float getInflateRangeLY() {
		return inflateRangeLY;
	}

	public StarSystemAPI getSystem() {
		return system;
	}

	protected abstract CampaignFleetAPI spawnFleet(long seed);

	// ---- COOP FORK: guest presence ---------------------------------------------------------------

	/**
	 * COOP FORK. The co-op guest's presence entity (its mirror fleet on the host), or null.
	 *
	 * <p>Returns null - and therefore leaves every caller at exact vanilla behaviour - when there is no
	 * co-op session, when the guest mirror does not exist yet, when coop.jar never registered anything,
	 * when coop-forks.jar is on the classpath without the mod (registry stays at its null default), and
	 * when the running game is not the pinned Starsector build.
	 */
	protected static SectorEntityToken coopPresence() {
		return coop.presence.CoopPresenceRegistry.getForFork("SeededFleetManager");
	}

	// ---- end COOP FORK block ---------------------------------------------------------------------

	public void advance(float amount) {
		CampaignFleetAPI player = Global.getSector().getPlayerFleet();
		
		float distFromSystem = Misc.getDistanceLY(player.getLocationInHyperspace(), system.getLocation());
		// COOP FORK: resolved once per pass; null outside a co-op session, which leaves both distance
		// tests below at their vanilla single-player values.
		SectorEntityToken coopPresence = coopPresence();
		// COOP FORK (edit 1): the system's seeded fleets appear for whichever player is nearer, so a
		// guest flying into a Remnant system alone meets the same patrols the host would.
		if (coopPresence != null) {
			float coopDistFromSystem = Misc.getDistanceLY(coopPresence.getLocationInHyperspace(), system.getLocation());
			if (coopDistFromSystem < distFromSystem) distFromSystem = coopDistFromSystem;
		}
		if (distFromSystem < inflateRangeLY) {
			float index = 0f;
			for (SeededFleet curr : fleets) {
				float threshold = inflateRangeLY * (0.9f + 0.1f / fleets.size() * (index + 1f));
				if (distFromSystem < threshold) {
					if (curr.fleet == null) {
						curr.fleet = spawnFleet(curr.seed);
						if (curr.fleet != null) {
							if (DEBUG) {
								System.out.println("Created " + curr.fleet.getName() + " (seed: " + curr.seed + ")");
								//System.out.println("  Portrait: " + curr.fleet.getCommander().getPortraitSprite());
							}
							curr.fleet.addEventListener(this);
							curr.points = curr.fleet.getFleetPoints();
						}
					}
				}
				index++;
			}
		}
		
		for (SeededFleet curr : fleets) {
			if (curr.fleet != null) {
				float dist = Misc.getDistanceLY(player.getLocationInHyperspace(), curr.fleet.getLocationInHyperspace());
				// COOP FORK (edit 2): a seeded fleet is only far away if it is far from BOTH players, so one
				// is never despawned out from under the guest because the host left.
				if (coopPresence != null) {
					float coopDist = Misc.getDistanceLY(coopPresence.getLocationInHyperspace(), curr.fleet.getLocationInHyperspace());
					if (coopDist < dist) dist = coopDist;
				}
				if (dist > inflateRangeLY + DESPAWN_PAD_LY && curr.points == curr.fleet.getFleetPoints()) {
					if (DEBUG) System.out.println("Despawned " + curr.fleet.getName() + " (seed: " + curr.seed + ")");
					curr.fleet.despawn(FleetDespawnReason.PLAYER_FAR_AWAY, null);
					curr.fleet = null;
					curr.points = 0;
				}
			}
		}
	}

	
	
	public boolean isDone() {
		return fleets.isEmpty();
	}

	public boolean runWhilePaused() {
		//return false;
		return Global.getSettings().isDevMode();
	}

	
	public void reportFleetDespawnedToListener(CampaignFleetAPI fleet, FleetDespawnReason reason, Object param) {
		if (reason == FleetDespawnReason.PLAYER_FAR_AWAY) return;
		
		for (SeededFleet curr : fleets) {
			if (curr.fleet != null && curr.fleet == fleet) {
				fleets.remove(curr);
				if (DEBUG) System.out.println("Removed " + curr.fleet.getName() + " (seed: " + curr.seed + "), remaiing: " + fleets.size());
				break;
			}
		}
	}
	
	public void reportBattleOccurred(CampaignFleetAPI fleet, CampaignFleetAPI primaryWinner, BattleAPI battle) {
		
	}
}




