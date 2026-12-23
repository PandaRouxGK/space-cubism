package dev.spacecubism;

import dev.cubism.cube.SeamLayout;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Map;

/**
 * Real Cubism gravity for Sable sub-levels on the Space Cubism planets.
 * <p>
 * The planet dimensions have no base gravity in Sable anymore. Instead, on every physics tick, each sub-level gets
 * Cubism's own pull (direction and share, 1 near the face and fading to 0 past the exosphere) times the planet's
 * surface gravity. The pull weakens with distance from the cube: the ship gets lighter as it climbs.
 */
public final class PlanetGravity {
	/** Surface gravity of each planet dimension, in m/s^2. */
	private static final Map<ResourceKey<Level>, Double> PLANET_GRAVITY = Map.of(
		SpaceCubism.LUNA, 4.2,
		SpaceCubism.MARS, 6.3,
		SpaceCubism.VENUS, 8.9
	);

	private PlanetGravity() {}

	public static double baseGravity(ResourceKey<Level> dimension) {
		return PLANET_GRAVITY.getOrDefault(dimension, 0.0);
	}

	/** Length of the Cubism pull, 1 at the face and 0 past the exosphere. */
	public static double share(SeamLayout layout, Vector3dc pos) {
		Vec3 pull = layout.gravity.spacePull(pos.x(), pos.y() - layout.centerY, pos.z());
		return pull == null ? 0.0 : pull.length();
	}

	public static void prePhysicsTick(SubLevelPhysicsSystem system, double timeStep) {
		ServerLevel level = system.getLevel();
		Double base = PLANET_GRAVITY.get(level.dimension());
		if (base == null) {
			return;
		}
		SeamLayout layout = SeamLayout.of(level);
		if (layout == null) {
			return;
		}
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) {
			return;
		}
		for (ServerSubLevel ship : container.getAllSubLevels()) {
			if (ship.isRemoved()) {
				continue;
			}
			Vector3d pos = ship.logicalPose().position();
			Vec3 pull = layout.gravity.spacePull(pos.x(), pos.y() - layout.centerY, pos.z());
			if (pull == null) {
				continue;
			}
			double share = pull.length();
			if (share < 1.0e-6) {
				continue;
			}
			double mass = ship.getMassTracker().getMass();
			Vector3dc com = ship.getMassTracker().getCenterOfMass();
			if (mass <= 0.0 || com == null) {
				continue;
			}
			Vector3d impulse = new Vector3d(pull.x, pull.y, pull.z).mul(base * mass * timeStep);
			ship.getOrCreateQueuedForceGroup(ForceGroups.GRAVITY.get()).applyAndRecordPointForce(com, impulse);
		}
	}
}
