package coop.debug;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * The expanded test run's battle with nobody at the deployment screen ({@code battle autoDeploy=true}).
 *
 * <p>No API call closes the deployment screen, and a mod cannot press its Done button. But the RC9
 * combat engine has a pre-deploy switch of its own: {@code CombatEngine.setPreDeploy(boolean)}, a
 * public method on the engine class behind {@code CombatEngineAPI}. {@code CombatState.traverse()}
 * runs every combat plugin's {@code init} ({@code CombatEngine.init()}) and only then decides how
 * the battle opens: with the switch on, it calls {@code CombatFleetManager.deployAll} for both sides
 * and never opens the deployment screen (checked with javap on the RC9 starfarer_obf.jar,
 * 2026-11-29). So the harness plugin turns the switch on from its {@code init} when the armed
 * script asks for it, and off again on its first frame. A new engine is built for every battle
 * ({@code CombatEngine.destroyInstance} at the end), so the switch could not outlive this one
 * battle even if the reset were missed.
 *
 * <p>Reached through {@link MethodHandles#publicLookup()} on the engine object's own class, the same
 * way {@link CoopTraceRead} reads engine internals: no class lookup by name and nothing the script
 * sandbox refuses. A build where the method is gone answers why, and the runner falls back to asking
 * the person to deploy.
 */
final class CoopTestAutoDeploy {

    static final String METHOD = "setPreDeploy";
    static final String READ = "isPreDeploy";

    private CoopTestAutoDeploy() {
    }

    /** Turns the engine's pre-deploy switch on or off. {@code null} when done, else why not. */
    static String set(Object engine, boolean on) {
        if (engine == null) {
            return "no combat engine";
        }
        try {
            MethodHandle setter = MethodHandles.publicLookup().findVirtual(engine.getClass(), METHOD,
                    MethodType.methodType(void.class, boolean.class));
            setter.invoke(engine, on);
            return null;
        } catch (Throwable ex) {
            return ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + ex.getMessage());
        }
    }

    /** The switch as the engine reads it, or {@code null} when it cannot be read. */
    static Boolean read(Object engine) {
        if (engine == null) {
            return null;
        }
        try {
            MethodHandle getter = MethodHandles.publicLookup().findVirtual(engine.getClass(), READ,
                    MethodType.methodType(boolean.class));
            return (boolean) getter.invoke(engine);
        } catch (Throwable ex) {
            return null;
        }
    }
}
