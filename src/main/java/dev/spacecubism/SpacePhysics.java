package dev.spacecubism;

import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Sable physics of the solar system, applied to every sub-level:
 * <ul>
 *   <li>{@code space_cubism:space}: Newtonian attraction of all orbiting planets (mass and distance, summed),
 *   applied at the center of mass through the GRAVITY force group. Vacuum: no drag, no artificial brake, a
 *   sub-level keeps its velocity.</li>
 *   <li>planet dimensions: aerodynamic drag proportional to Sable's air pressure
 *   ({@code -0.5 * rho * Cd * A * v * |v|}), null in vacuum. Cubism gravity for these planets is in
 *   {@link PlanetGravity}.</li>
 * </ul>
 */
public final class SpacePhysics {
	/** Air density at Sable pressure 1.0, in kg/m^3 (Earth sea level). */
	public static final double RHO_AT_PRESSURE_1 = 1.225;
	public static final double DRAG_COEFFICIENT = 0.8;
	/** Reference cross-section of a ship, in m^2. */
	public static final double REFERENCE_AREA = 9.0;

	private SpacePhysics() {}

	public static double pressureAt(ServerLevel level, Vector3dc pos) {
		if (level.dimension().equals(SpaceCubism.SPACE)) {
			return 0.0;
		}
		double pressure = DimensionPhysicsData.getAirPressure(level, pos);
		return pressure < 1.0e-4 ? 0.0 : pressure;
	}

	public static void prePhysicsTick(SubLevelPhysicsSystem system, double timeStep) {
		ServerLevel level = system.getLevel();
		ResourceKey<Level> dimension = level.dimension();
		boolean space = dimension.equals(SpaceCubism.SPACE);
		boolean planet = PlanetGravity.baseGravity(dimension) > 0.0;
		if (!space && !planet) {
			return;
		}
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) {
			return;
		}
		double gameTime = level.getGameTime();
		for (ServerSubLevel ship : container.getAllSubLevels()) {
			if (ship.isRemoved()) {
				continue;
			}
			double mass = ship.getMassTracker().getMass();
			Vector3dc com = ship.getMassTracker().getCenterOfMass();
			if (mass <= 0.0 || com == null) {
				continue;
			}
			Vector3d pos = ship.logicalPose().position();
			if (space) {
				Vector3d accel = SolarSystemData.accelerationAt(pos, gameTime);
				if (accel.lengthSquared() < 1.0e-20) {
					continue;
				}
				Vector3d impulse = accel.mul(mass * timeStep, new Vector3d());
				ship.getOrCreateQueuedForceGroup(ForceGroups.GRAVITY.get()).applyAndRecordPointForce(com, impulse);
			} else {
				double pressure = pressureAt(level, pos);
				if (pressure <= 0.0) {
					continue;
				}
				RigidBodyHandle handle = RigidBodyHandle.of(ship);
				if (handle == null) {
					continue;
				}
				Vector3d velocity = handle.getLinearVelocity(new Vector3d());
				double speed = velocity.length();
				if (speed < 1.0e-4) {
					continue;
				}
				// F = -0.5 * rho * Cd * A * v * |v|
				double rho = RHO_AT_PRESSURE_1 * pressure;
				double forceScale = 0.5 * rho * DRAG_COEFFICIENT * REFERENCE_AREA * speed * timeStep;
				Vector3d force = velocity.mul(-forceScale, new Vector3d());
				ship.getOrCreateQueuedForceGroup(ForceGroups.DRAG.get()).applyAndRecordPointForce(com, force);
			}
		}
	}
}
