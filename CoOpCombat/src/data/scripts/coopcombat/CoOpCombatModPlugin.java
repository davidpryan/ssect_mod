package data.scripts.coopcombat;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.PluginPick;
import com.fs.starfarer.api.campaign.BaseCampaignEventListener;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignPlugin;
import com.fs.starfarer.api.combat.*;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import data.scripts.coopcombat.util.Settings;
import org.apache.log4j.Level;
import org.apache.log4j.Logger;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CoOpCombatModPlugin extends BaseModPlugin {
    private static final Logger log = Global.getLogger(CoOpCombatModPlugin.class);

    // ship names that match this pattern will get the coop AI.  Any ship name that contains the word 'player' followed by a digit
    private static final Pattern playerPattern = Pattern.compile(".*PLAYER\\s*(\\d).*", Pattern.CASE_INSENSITIVE);

    static{
        Level loggingLevel;
        try {
            loggingLevel = Level.toLevel(Settings.LoggingLevel, Level.INFO);
        } catch (Exception ignored){
            loggingLevel = Level.INFO;
        }
        log.setLevel(loggingLevel);
        log.info("CoOpCombatModPlugin referenced - Logging level: " + loggingLevel);
    }

    public static Logger getLogger(){
        return log;
    }

    @Override
    public PluginPick<ShipAIPlugin> pickShipAI(FleetMemberAPI member, ShipAPI ship) {
        try {
            Integer playerNumber = getPlayerIdFromShip(ship);
            if (playerNumber != null) {
                if (playerNumber > 1) {
                    log.info("Assigning coop AI to ship: '" + ship.getName() + "' Player: " + playerNumber);

                    return new PluginPick<ShipAIPlugin>(new CoOpShipAI(ship, playerNumber), CampaignPlugin.PickPriority.MOD_SPECIFIC);
                }
                log.warn("Player number " + playerNumber + " is not valid, must be 2 or larger");
            }
        } catch(Exception e){
            log.warn("Error determining Player Number, reason: " + e.getMessage());
        }
        return null;
    }

    public static Integer getPlayerIdFromShip(ShipAPI ship){
        if(ship == null){
            return null;
        }

        if(ship.getName() != null) {
            Matcher shipNameMatcher = playerPattern.matcher(ship.getName());
            if (shipNameMatcher.matches()) {
                return Integer.parseInt(shipNameMatcher.group(1));
            }
        }

        if(ship.getVariant() != null && ship.getVariant().getDisplayName() != null) {
            Matcher variantNameMatcher = playerPattern.matcher(ship.getVariant().getDisplayName());
            if (variantNameMatcher.matches()) {
                return Integer.parseInt(variantNameMatcher.group(1));
            }
        }

        return null;
    }

    @Override
    public void onGameLoad(boolean newGame) {
        // transient so on mod disabled we aren't referenced
        // register our listener that gets notified when battles complete
        Global.getSector().addTransientListener(new ReportPlayerEngagementCampaignEventListener());
        Global.getSector().addTransientScript(new ConsoleCampaignListener());
    }

    private static class ReportPlayerEngagementCampaignEventListener extends BaseCampaignEventListener{
        public ReportPlayerEngagementCampaignEventListener(){
            super(false);
        }

        @Override
        public void reportBattleOccurred(CampaignFleetAPI primaryWinner, BattleAPI battle){
            clearState();
        }

        @Override
        public void reportBattleFinished(CampaignFleetAPI primaryWinner, BattleAPI battle){
            clearState();
        }

        @Override
        public void reportPlayerEngagement(EngagementResultAPI result) {
            clearState();
        }

        private void clearState(){
            log.debug("State Cleared");
            CoOpShipAI.clearRegisteredAis();

            // log performance stats
            CoOpShipAI.logAndReset();
            CoOpEveryFrameCombatPlugin.logAndReset();
        }
    }
}
