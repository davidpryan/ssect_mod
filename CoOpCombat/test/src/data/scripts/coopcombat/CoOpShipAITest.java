package data.scripts.coopcombat;

import com.fs.starfarer.api.combat.ShipAPI;
import org.junit.Assert;
import org.junit.Test;
import org.lwjgl.util.vector.Vector2f;

public class CoOpShipAITest{

    @Test
    public void TestGetLocationInFront(){
        Vector2f v = CoOpShipAI.getLocationInFront(100, new Vector2f(12f, 13f), 90);

        Assert.assertEquals(12f, v.getX(), .000001);
        Assert.assertEquals(113f, v.getY(), .000001);

        v = CoOpShipAI.getLocationInFront(100, new Vector2f(12f, 13f), 0);

        Assert.assertEquals(112f, v.getX(), .000001);
        Assert.assertEquals(13f, v.getY(), .000001);
    }

    @Test
    public void TestGetPlayerIdFromShip(){
        MockShip ship = new MockShip();
        ship.variant = new MockShipVariant();

        // test nothing
        ship.name = "ISS TestValue";
        ship.variant.displayName = "standard";
        Assert.assertEquals(null, CoOpCombatModPlugin.getPlayerIdFromShip(ship));

        // test name
        ship.name = "pLayER7";
        ship.variant.displayName = "standard";
        Assert.assertEquals(new Integer(7), CoOpCombatModPlugin.getPlayerIdFromShip(ship));

        // test variant
        ship.name = "ISS TestValue";
        ship.variant.displayName = "Player2";
        Assert.assertEquals(new Integer(2), CoOpCombatModPlugin.getPlayerIdFromShip(ship));

        // name & variant
        ship.name = "Player3";
        ship.variant.displayName = "Player2";
        Assert.assertEquals(new Integer(3), CoOpCombatModPlugin.getPlayerIdFromShip(ship));

        // test name
        ship.name = "Player 2";
        ship.variant.displayName = "standard";
        Assert.assertEquals(new Integer(2), CoOpCombatModPlugin.getPlayerIdFromShip(ship));
    }

}