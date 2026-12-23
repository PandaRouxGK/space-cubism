package dev.spacecubism;

import dev.cubism.cube.SeamLayout;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.portal.TeleportTransition;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * J1 proof of concept: a Sable ship lifts off the UP face of the Overworld with its thruster, climbs past the Cubism
 * exosphere, is rebuilt above the UP face of Luna, and settles on the ground under Luna's weaker Sable gravity.
 * The dimension transfer is the simplified J1 form: the template is rebuilt at the same relative position; the full
 * block/NBT carrying transfer is a J2 task.
 */
public final class VesselPoc {
	public static final Logger LOGGER = SpaceCubism.LOGGER;
	private static final double THRUST_ACCEL = 25.0;
	private static final double TICK_SECONDS = 0.05;

	public enum Phase { IDLE, ASCENDING, LANDING }

	private static Phase phase = Phase.IDLE;
	private static UUID vesselId;
	private static int logTicks;
	private static int restTicks;
	private static long startTick;

	private VesselPoc() {}

	public static void setVessel(UUID id, net.minecraft.resources.ResourceKey<Level> dimension) {
		vesselId = id;
		phase = Phase.IDLE;
		LOGGER.info("POC VESSEL_SET uuid={} dim={}", id, dimension.identifier());
	}

	public static ServerSubLevel assembleVessel(ServerLevel level, BlockPos anchor) {
		List<BlockPos> blocks = new ArrayList<>();
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				BlockPos pos = anchor.offset(dx, 0, dz);
				level.setBlockAndUpdate(pos, Blocks.IRON_BLOCK.defaultBlockState());
				blocks.add(pos);
			}
		}
		BlockPos thruster = anchor.above();
		level.setBlockAndUpdate(thruster, SpaceCubismBlocks.THRUSTER.defaultBlockState());
		blocks.add(thruster);
		BoundingBox3i bounds = new BoundingBox3i(anchor.offset(-1, 0, -1), anchor.offset(1, 1, 1));
		ServerSubLevel ship = SubLevelAssemblyHelper.assembleBlocks(level, anchor, blocks, bounds);
		if (ship == null) {
			LOGGER.error("POC ASSEMBLY_FAILED dim={} anchor={}", level.dimension().identifier(), anchor);
			return null;
		}
		Vector3d pos = ship.logicalPose().position();
		LOGGER.info("POC ASSEMBLED dim={} uuid={} blocks={} thruster={} mass={} pos=({}, {}, {})",
			level.dimension().identifier(), ship.getUniqueId(), blocks.size(), thruster.toShortString(),
			ship.getMassTracker().getMass(), pos.x, pos.y, pos.z);
		return ship;
	}

	public static int launch(CommandSourceStack source) {
		ServerLevel overworld = source.getServer().overworld();
		ServerSubLevel ship = find(overworld);
		if (ship == null) {
			source.sendFailure(Component.literal("No vessel in the Overworld"));
			return 0;
		}
		phase = Phase.ASCENDING;
		logTicks = 0;
		startTick = overworld.getGameTime();
		LOGGER.info("POC LAUNCH uuid={} pos={}", ship.getUniqueId(), ship.logicalPose().position());
		source.sendSuccess(() -> Component.literal("Launch started"), true);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		ServerSubLevel ship = find(source.getServer().overworld());
		String text = "phase=" + phase + " vessel=" + vesselId + " pos=" + (ship == null ? "none" : ship.logicalPose().position());
		LOGGER.info("POC STATUS {}", text);
		source.sendSuccess(() -> Component.literal(text), false);
		return 1;
	}

	private static ServerSubLevel find(ServerLevel level) {
		if (vesselId == null) {
			return null;
		}
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) {
			return null;
		}
		return container.getSubLevel(vesselId) instanceof ServerSubLevel ship ? ship : null;
	}

	public static void tick(ServerLevel level) {
		if (phase == Phase.IDLE) {
			return;
		}
		if (phase == Phase.ASCENDING && level.dimension() != Level.OVERWORLD) {
			return;
		}
		if (phase == Phase.LANDING && level.dimension() != SpaceCubism.LUNA) {
			return;
		}
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) {
			return;
		}
		ServerSubLevel ship = find(level);
		if (ship == null) {
			return;
		}
		RigidBodyHandle handle = RigidBodyHandle.of(ship);
		if (handle == null) {
			return;
		}
		Vector3d pos = ship.logicalPose().position();
		Vector3d velocity = handle.getLinearVelocity(new Vector3d());
		SeamLayout layout = SeamLayout.of(level);
		double exosphereY = layout == null ? 0.0 : layout.centerY + layout.gravity.exosphereRadius();
		double share = layout == null ? 1.0 : gravityShare(layout, pos);
		logTicks++;

		if (phase == Phase.ASCENDING) {
			if (pos.y >= exosphereY) {
				LOGGER.info("POC LEFT_GRAVITY dim={} y={} exosphere_y={} vy={} gravity_share={} ticks={}",
					level.dimension().identifier(), pos.y, exosphereY, velocity.y, share, logTicks);
				transfer(level, ship, container);
				return;
			}
			double mass = ship.getMassTracker().getMass();
			if (mass > 0.0) {
				handle.applyLinearImpulse(new Vector3d(0.0, mass * THRUST_ACCEL * TICK_SECONDS, 0.0));
			}
			if (logTicks % 10 == 0) {
				LOGGER.info("POC ASCEND tick={} y={} vy={} mass={} gravity_share={} exosphere_y={}",
					logTicks, pos.y, velocity.y, mass, share, exosphereY);
			}
		} else if (phase == Phase.LANDING) {
			double speed = velocity.length();
			if (speed < 0.1) {
				restTicks++;
			} else {
				restTicks = 0;
			}
			if (logTicks % 10 == 0) {
				LOGGER.info("POC DESCEND tick={} y={} vy={} speed={} rest={}", logTicks, pos.y, velocity.y, speed, restTicks);
			}
			if (restTicks >= 20) {
				LOGGER.info("POC LANDED dim={} uuid={} y={} vy={} speed={} mass={} ticks={} result=PASS",
					level.dimension().identifier(), ship.getUniqueId(), pos.y, velocity.y, speed, ship.getMassTracker().getMass(), logTicks);
				phase = Phase.IDLE;
			}
		}
	}

	/** Length of the Cubism pull at a storage position: 1 near the face, fading to 0 at the exosphere. */
	private static double gravityShare(SeamLayout layout, Vector3d pos) {
		Vec3 pull = layout.gravity.spacePull(pos.x, pos.y - layout.centerY, pos.z);
		return pull == null ? 0.0 : pull.length();
	}

	private static void transfer(ServerLevel overworld, ServerSubLevel ship, ServerSubLevelContainer container) {
		container.removeSubLevel(ship, SubLevelRemovalReason.REMOVED);
		MinecraftServer server = overworld.getServer();
		ServerLevel luna = server.getLevel(SpaceCubism.LUNA);
		if (luna == null) {
			LOGGER.error("POC TRANSFER_FAILED luna dimension missing");
			phase = Phase.IDLE;
			return;
		}
		BlockPos anchor = new BlockPos(0, 140, 0);
		ServerSubLevel arrival = assembleVessel(luna, anchor);
		if (arrival == null) {
			phase = Phase.IDLE;
			return;
		}
		vesselId = arrival.getUniqueId();
		RigidBodyHandle handle = RigidBodyHandle.of(arrival);
		if (handle != null) {
			handle.applyLinearImpulse(new Vector3d(0.0, -2.0 * arrival.getMassTracker().getMass(), 0.0));
		}
		phase = Phase.LANDING;
		logTicks = 0;
		restTicks = 0;
		LOGGER.info("POC TRANSFER from={} to={} old_uuid={} new_uuid={} anchor={} luna_gravity={}",
			overworld.dimension().identifier(), luna.dimension().identifier(), ship.getUniqueId(), arrival.getUniqueId(), anchor.toShortString(), -4.2);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.level() == overworld) {
				player.teleport(new TeleportTransition(luna, new Vec3(12.5, 150.0, 12.5), Vec3.ZERO, 225.0F, 35.0F, TeleportTransition.DO_NOTHING));
			}
		}
	}
}
