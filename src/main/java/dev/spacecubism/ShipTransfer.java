package dev.spacecubism;

import org.joml.Quaterniond;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Unit;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.List;

/**
 * Real Sable sub-level transfer between dimensions: serializes the whole sub-level (blocks, block entities with
 * their NBT, pose and velocity) through Sable's own serializer, removes it from the source level, then reloads the
 * same UUID and plot data in the target level with {@link SubLevelSerializer#fullyLoad}. No block or NBT is lost
 * or duplicated.
 */
public final class ShipTransfer {
	private ShipTransfer() {}

	public static SubLevelData detach(ServerLevel level, ServerSubLevel ship) {
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) {
			return null;
		}
		SubLevelData data = SubLevelSerializer.toData(ship, List.of());
		container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED);
		return data;
	}

	/** Loads the serialized sub-level in the target level, at rest, at the given world position. */
	public static ServerSubLevel attach(ServerLevel level, SubLevelData data, Vec3 position) {
		return attach(level, data, position, new Vector3d());
	}

	/**
	 * Loads the serialized sub-level in the target level at the given world position with the given linear velocity
	 * (m/s, world frame). The velocity is preserved across the dimension change.
	 */
	public static ServerSubLevel attach(ServerLevel level, SubLevelData data, Vec3 position, Vector3d velocity) {
		ServerSubLevel ship = SubLevelSerializer.fullyLoad(level, data);
		if (ship == null) {
			return null;
		}
		SubLevelPhysicsSystem physics = SubLevelContainer.getContainer(level).physicsSystem();
		RigidBodyHandle handle = RigidBodyHandle.of(ship);
		if (handle != null) {
			Vector3d linear = handle.getLinearVelocity(new Vector3d());
			Vector3d angular = handle.getAngularVelocity(new Vector3d());
			physics.getPipeline().addLinearAndAngularVelocity(ship, linear.negate(), angular.negate());
		}
		Pose3d pose = ship.logicalPose();
		pose.position().set(position.x, position.y, position.z);
		pose.orientation().set(new Quaterniond());
		physics.getPipeline().teleport(ship, pose.position(), pose.orientation());
		if (handle != null && velocity.lengthSquared() > 0.0) {
			handle.addLinearAndAngularVelocity(velocity, new Vector3d());
		}
		ship.updateLastPose();
		ship.updateBoundingBox();
		ship.forceUpdateGlobalBounds();
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container != null) {
			container.addForceLoadTicket(ship, SubLevelLoadingTicketType.COMMAND_FORCED, Unit.INSTANCE);
		}
		return ship;
	}

	/** Re-places a sub-level at rest at a new position in the same level. */
	public static void place(ServerLevel level, ServerSubLevel ship, Vec3 position) {
		place(level, ship, position, new Vector3d());
	}

	/** Moves a sub-level to a new position in the same level, keeping the given linear velocity (world frame). */
	public static void place(ServerLevel level, ServerSubLevel ship, Vec3 position, Vector3d velocity) {
		SubLevelPhysicsSystem physics = SubLevelContainer.getContainer(level).physicsSystem();
		RigidBodyHandle handle = RigidBodyHandle.of(ship);
		if (handle != null) {
			Vector3d linear = handle.getLinearVelocity(new Vector3d());
			Vector3d angular = handle.getAngularVelocity(new Vector3d());
			physics.getPipeline().addLinearAndAngularVelocity(ship, linear.negate(), angular.negate());
		}
		Pose3d pose = ship.logicalPose();
		pose.position().set(position.x, position.y, position.z);
		pose.orientation().set(new Quaterniond());
		physics.getPipeline().teleport(ship, pose.position(), pose.orientation());
		if (handle != null && velocity.lengthSquared() > 0.0) {
			handle.addLinearAndAngularVelocity(velocity, new Vector3d());
		}
		ship.updateLastPose();
		ship.updateBoundingBox();
		ship.forceUpdateGlobalBounds();
	}

	public static ThrusterBlockEntity findThruster(ServerSubLevel ship) {
		for (var actor : ship.getPlot().getBlockEntityActors()) {
			if (actor instanceof ThrusterBlockEntity thruster) {
				return thruster;
			}
		}
		return null;
	}
}
