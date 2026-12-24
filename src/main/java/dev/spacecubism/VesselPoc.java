package dev.spacecubism;

import dev.cubism.cube.SeamLayout;
import dev.ryanhcode.sable.api.physics.force.ForceGroups;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelData;
import dev.ryanhcode.sable.sublevel.storage.serialization.SubLevelSerializer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * J2 flight controller: a Sable ship lifts off a planet face with its own thruster BlockEntity (fuel consumed,
 * force through the PROPULSION queued group), leaves Cubism's gravity, is transferred for real (blocks + NBT
 * carried by Sable's serializer) into {@code space_cubism:space}, travels the logical distance with a computed
 * speed/acceleration profile, is transferred for real above the target planet and lands under the Cubism gravity
 * of that planet.
 */
public final class VesselPoc {
	public static final Logger LOGGER = SpaceCubism.LOGGER;
	private static final double TICK_SECONDS = 0.05;
	private static final double SPACE_Y = 100.5;
	/** Arrival when the simulated ship gets this close (blocks) to the planet orbital position. */
	private static final double CAPTURE_RADIUS = 500.0;
	private static final double MAX_SUBSTEP = 0.25;
	private static final double MAX_STEP_DISTANCE = 20.0;

	private static double targetRadius(ResourceKey<Level> dim) {
		return SolarSystemData.body(dim).map(SolarSystemData.Body::orbitalRadius).orElse(50_000.0);
	}

	public enum Phase { IDLE, ASCENDING, TRANSIT, LANDING }

	private static Phase phase = Phase.IDLE;
	private static UUID vesselId;
	private static ResourceKey<Level> launchDim;
	private static ResourceKey<Level> targetDim;
	private static ServerLevel activeLevel;
	private static UUID spinId;
	private static UUID latestShipId;
	private static double spinRadPerSec;
	private static double warpFactor = 100.0;
	/** Real travel is the rule: time acceleration is off by default. */
	private static boolean useAccel = false;
	private static double distance;
	private static double progress;
	// Simulated flight state in the space frame (position in blocks, velocity in blocks/s).
	private static final Vector3d simPos = new Vector3d();
	private static final Vector3d simVel = new Vector3d();
	private static double simGameTime;
	private static boolean arrived;
	private static double restTicks;
	private static int logTicks;
	private static long startTick;
	private static boolean restored;
	private static final List<ServerPlayer> flightPlayers = new ArrayList<>();

	private VesselPoc() {}

	public static void setVessel(UUID id, ResourceKey<Level> dimension) {
		vesselId = id;
		phase = Phase.IDLE;
		activeLevel = null;
		flightPlayers.clear();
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
		latestShipId = ship.getUniqueId();
		Vector3d pos = ship.logicalPose().position();
		ThrusterBlockEntity thrusterBe = ShipTransfer.findThruster(ship);
		LOGGER.info("POC ASSEMBLED dim={} uuid={} blocks={} thruster={} be={} fuel={} mass={} pos=({}, {}, {})",
			level.dimension().identifier(), ship.getUniqueId(), blocks.size(), thruster.toShortString(),
			thrusterBe != null, thrusterBe == null ? -1.0 : thrusterBe.getFuel(),
			ship.getMassTracker().getMass(), pos.x, pos.y, pos.z);
		return ship;
	}

	public static int launch(CommandSourceStack source, ResourceKey<Level> target) {
		ServerPlayer player;
		try {
			player = source.getPlayerOrException();
		} catch (Exception e) {
			source.sendFailure(Component.literal("A player is needed to launch"));
			return 0;
		}
		ServerLevel level = player.level();
		ServerSubLevel ship = findShip(level);
		if (ship == null) {
			ship = findAnyShip(level);
		}
		if (ship == null) {
			source.sendFailure(Component.literal("No vessel in " + level.dimension().identifier()));
			return 0;
		}
		ThrusterBlockEntity thruster = ShipTransfer.findThruster(ship);
		if (thruster == null) {
			source.sendFailure(Component.literal("Vessel has no thruster block entity"));
			return 0;
		}
		if (thruster.getFuel() <= 0.0) {
			source.sendFailure(Component.literal("Thruster has no fuel"));
			return 0;
		}
		if (SolarSystemData.body(target).isEmpty()) {
			source.sendFailure(Component.literal("Unknown target " + target.identifier()));
			return 0;
		}
		distance = targetRadius(target);
		vesselId = ship.getUniqueId();
		// Set the ship upright and at rest at its current position before ignition.
		Vector3d here = ship.logicalPose().position();
		ShipTransfer.place(level, ship, new Vec3(here.x, here.y, here.z));
		launchDim = level.dimension();
		targetDim = target;
		activeLevel = level;
		phase = Phase.ASCENDING;
		logTicks = 0;
		restTicks = 0;
		startTick = level.getGameTime();
		flightPlayers.clear();
		thruster.setActive(true);
		QuestManager.onObjective(player, "launch");
		distance = targetRadius(target);
		LOGGER.info("POC LAUNCH uuid={} from={} target={} pos={} fuel={} active={} accel={} warp={}",
			ship.getUniqueId(), launchDim.identifier(), target.identifier(), ship.logicalPose().position(),
			thruster.getFuel(), thruster.isActive(), useAccel, warpFactor);
		String message = String.format(Locale.ROOT,
			"Launch started: uuid=%s target=%s orbital_radius=%.0f thrust=%.0f accel=%s warp=%.0fx fuel=%.1f",
			ship.getUniqueId(), target.identifier(), distance, ThrusterBlockEntity.THRUST_ACCEL, useAccel, warpFactor, thruster.getFuel());
		source.sendSuccess(() -> Component.literal(message), true);
		return 1;
	}

	public static int setWarp(CommandSourceStack source, double factor) {
		warpFactor = Math.clamp(factor, 1.0, 100000.0);
		LOGGER.info("POC WARP factor={}", factor);
		source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Time warp factor set to %.1fx (use /spacecubism accel on)", factor)), true);
		return 1;
	}

	public static int setAccel(CommandSourceStack source, boolean on) {
		useAccel = on;
		LOGGER.info("POC ACCEL on={} warp={}", on, warpFactor);
		source.sendSuccess(() -> Component.literal("Time acceleration " + (on ? "ON (" + warpFactor + "x)" : "OFF (real time)")), true);
		return 1;
	}

	public static int orbits(CommandSourceStack source) {
		long gameTime = source.getServer().overworld().getGameTime();
		StringBuilder sb = new StringBuilder();
		for (SolarSystemData.Body body : SolarSystemData.bodies()) {
			Vector3d p = body.position(gameTime);
			double deg = Math.toDegrees(body.currentAngle(gameTime)) % 360.0;
			String line = String.format(Locale.ROOT, "%s: angle=%.1fdeg pos=(%.1f, %.1f, %.1f) T=%.0fs r=%.0f M=%.3gkg",
				body.dimension().identifier(), deg, p.x, p.y, p.z, body.periodSeconds(), body.orbitalRadius(), body.massKg());
			sb.append(line).append(" | ");
			LOGGER.info("POC ORBIT {}", line);
		}
		source.sendSuccess(() -> Component.literal(sb.toString()), false);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		String text = String.format(Locale.ROOT,
			"phase=%s vessel=%s launch=%s target=%s distance=%.0f speed=%.2f pos=(%.1f, %.1f, %.1f) vel=(%.2f, %.2f, %.2f) warp=%.0fx accel=%s",
			phase, vesselId, launchDim == null ? "-" : launchDim.identifier(), targetDim == null ? "-" : targetDim.identifier(),
			distance, simVel.length(), simPos.x, simPos.y, simPos.z, simVel.x, simVel.y, simVel.z, warpFactor, useAccel);
		LOGGER.info("POC STATUS {}", text);
		source.sendSuccess(() -> Component.literal(text), false);
		return 1;
	}

	private static ServerSubLevel findLatestShip(ServerLevel level) {
		if (latestShipId == null) return null;
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) return null;
		for (ServerSubLevel ship : container.getAllSubLevels()) {
			if (ship.getUniqueId().equals(latestShipId) && !ship.isRemoved()) return ship;
		}
		return null;
	}

	private static ServerSubLevel findNearestShip(ServerLevel level, Vec3 pos) {
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) return null;
		ServerSubLevel best = null;
		double bestDist = Double.MAX_VALUE;
		for (ServerSubLevel ship : container.getAllSubLevels()) {
			if (ship.isRemoved() || ShipTransfer.findThruster(ship) == null) continue;
			Vector3dc p = ship.logicalPose().position();
			double d = p.distanceSquared(pos.x, pos.y, pos.z);
			if (d < bestDist) { bestDist = d; best = ship; }
		}
		return best;
	}

	public static int setSpin(CommandSourceStack source, double degPerSec) {
		if (!(source.getEntity() instanceof ServerPlayer player)) {
			source.sendFailure(Component.literal("A player is needed"));
			return 0;
		}
		ServerLevel level = player.level();
		ServerSubLevel ship = findLatestShip(level);
		if (ship == null || ship.isRemoved()) {
			ship = findNearestShip(level, player.position());
		}
		if (ship == null) {
			source.sendFailure(Component.literal("No Sable sub-level in " + level.dimension().identifier()));
			return 0;
		}
		spinId = ship.getUniqueId();
		spinRadPerSec = Math.toRadians(degPerSec);
		vesselId = spinId;
		LOGGER.info("POC SPIN_SET player={} dim={} uuid={} deg_per_sec={}", player.getGameProfile().name(), level.dimension().identifier(), spinId, degPerSec);
		source.sendSuccess(() -> Component.literal("Spin " + degPerSec + " deg/s on " + spinId), true);
		return 1;
	}

	private static void tickSpin(ServerLevel level) {
		if (spinId == null || spinRadPerSec == 0.0) return;
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) return;
		if (!(container.getSubLevel(spinId) instanceof ServerSubLevel ship) || ship.isRemoved()) return;
		RigidBodyHandle handle = RigidBodyHandle.of(ship);
		if (handle == null) return;
		Vector3d w = handle.getAngularVelocity(new Vector3d());
		if (w.lengthSquared() > 4.0) return;
		double mass = ship.getMassTracker().getMass();
		double err = spinRadPerSec - w.x;
		if (Math.abs(err) > 0.01) {
			double limit = Math.max(0.5, mass * 0.2);
			double impulse = Math.max(-limit, Math.min(limit, err * mass * 0.05));
			handle.applyAngularImpulse(new Vector3d(impulse, 0.0, 0.0));
		}
		if (level.getGameTime() % 20 == 0) {
			Vector3d up = ship.logicalPose().orientation().transform(new Vector3d(0.0, 1.0, 0.0));
			Vector3d now = handle.getAngularVelocity(new Vector3d());
			LOGGER.info("POC SPIN uuid={} up=({}, {}, {}) omega=({}, {}, {}) target_omega_x={}", spinId, fmt(up.x), fmt(up.y), fmt(up.z), fmt(now.x), fmt(now.y), fmt(now.z), fmt(spinRadPerSec));
		}
	}

	public static int board(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();
		ServerLevel level = player.level();
		ServerSubLevel ship = findLatestShip(level);
		if (ship == null || ship.isRemoved()) {
			ship = findNearestShip(level, player.position());
		}
		if (ship == null) {
			source.sendFailure(Component.literal("No Sable sub-level in " + level.dimension().identifier()));
			return 0;
		}
		Vector3dc pos = ship.logicalPose().position();
		player.teleport(new TeleportTransition(level, new Vec3(pos.x() + 1.0, pos.y() + 2.2, pos.z()), Vec3.ZERO, 0.0F, 30.0F, TeleportTransition.DO_NOTHING));
		LOGGER.info("POC BOARD player={} uuid={} pos=({}, {}, {})", player.getGameProfile().name(), ship.getUniqueId(), pos.x(), pos.y(), pos.z());
		final ServerSubLevel boardedShip = ship;
		source.sendSuccess(() -> Component.literal("Boarded " + boardedShip.getUniqueId()), true);
		return 1;
	}

	private static ServerSubLevel findShip(ServerLevel level) {
		if (vesselId == null) {
			return null;
		}
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) {
			return null;
		}
		return container.getSubLevel(vesselId) instanceof ServerSubLevel ship ? ship : null;
	}

	private static ServerSubLevel findAnyShip(ServerLevel level) {
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) {
			return null;
		}
		for (ServerSubLevel ship : container.getAllSubLevels()) {
			if (ShipTransfer.findThruster(ship) != null) {
				vesselId = ship.getUniqueId();
				return ship;
			}
		}
		return null;
	}

	public static void tick(ServerLevel level) {
		tickSpin(level);
		if (!restored) {
			restored = true;
			restoreTransit();
		}
		if (phase == Phase.IDLE) {
			return;
		}
		if (phase == Phase.ASCENDING && level != activeLevel) {
			return;
		}
		if (phase == Phase.TRANSIT && level.dimension() != SpaceCubism.SPACE) {
			return;
		}
		if (phase == Phase.LANDING && level.dimension() != targetDim) {
			return;
		}
		ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
		if (container == null) {
			return;
		}
		ServerSubLevel ship = findShip(level);
		if (ship == null) {
			return;
		}
		RigidBodyHandle handle = RigidBodyHandle.of(ship);
		if (handle == null) {
			return;
		}
		switch (phase) {
			case ASCENDING -> tickAscending(level, ship, handle);
			case TRANSIT -> tickTransit(level, ship);
			case LANDING -> tickLanding(level, ship, handle);
			default -> {}
		}
	}

	private static void tickAscending(ServerLevel level, ServerSubLevel ship, RigidBodyHandle handle) {
		Vector3d pos = ship.logicalPose().position();
		Vector3d velocity = handle.getLinearVelocity(new Vector3d());
		SeamLayout layout = SeamLayout.of(level);
		double exosphereY = layout == null ? 0.0 : layout.centerY + layout.gravity.exosphereRadius();
		double share = layout == null ? 1.0 : PlanetGravity.share(layout, pos);
		ThrusterBlockEntity thruster = ShipTransfer.findThruster(ship);
		logTicks++;
		boolean logNow = logTicks % 10 == 0;
		if (logNow) {
			LOGGER.info("POC ASCEND tick={} y={} vy={} mass={} gravity_share={} exosphere_y={} thruster_active={} fuel={}",
				logTicks, fmt(pos.y), fmt(velocity.y), ship.getMassTracker().getMass(), fmt(share), fmt(exosphereY),
				thruster != null && thruster.isActive(), thruster == null ? -1.0 : fmt(thruster.getFuel()));
		}
		if (pos.y >= exosphereY) {
			LOGGER.info("POC LEFT_GRAVITY dim={} y={} exosphere_y={} vy={} gravity_share={} ticks={} fuel={}",
				level.dimension().identifier(), fmt(pos.y), fmt(exosphereY), fmt(velocity.y), fmt(share), logTicks,
				thruster == null ? -1.0 : fmt(thruster.getFuel()));
			transferToSpace(level, ship);
		}
	}

	private static void transferToSpace(ServerLevel source, ServerSubLevel ship) {
		MinecraftServer server = source.getServer();
		ServerLevel space = server.getLevel(SpaceCubism.SPACE);
		if (space == null) {
			LOGGER.error("POC TRANSFER_FAILED space dimension missing");
			phase = Phase.IDLE;
			return;
		}
		ThrusterBlockEntity sourceThruster = ShipTransfer.findThruster(ship);
		double fuelBefore = sourceThruster == null ? -1.0 : sourceThruster.getFuel();
		LOGGER.info("POC GATE from={} to=space_cubism:space preferred={} used=SHIP_TRANSFER_FALLBACK", source.dimension().identifier(), PlanetGate.preferredPath());
		RigidBodyHandle sourceHandle = RigidBodyHandle.of(ship);
		Vector3d launchVelocity = sourceHandle == null ? new Vector3d(0.0, 5.0, 0.0)
			: sourceHandle.getLinearVelocity(new Vector3d());
		SubLevelData data = ShipTransfer.detach(source, ship);
		distance = targetRadius(targetDim);
		progress = 0.0;
		arrived = false;
		double now = space.getGameTime();
		simGameTime = now;
		// Leave the planet from its current orbital position (home Overworld = origin of the space frame),
		// keeping the ship's measured velocity relative to the planet.
		Vector3d startPos = SolarSystemData.body(source.dimension())
			.map(b -> b.position(now)).orElseGet(() -> new Vector3d(0.5, 0.0, 0.5));
		startPos.setComponent(1, SPACE_Y);
		simPos.set(startPos);
		// Velocity conservation: keep the measured launch speed; in the space frame (orbital plane XZ) it is
		// directed toward the target planet (trans-planet injection), so the ship does not leave the plane.
		double launchSpeed = launchVelocity.length();
		Vector3d aim = SolarSystemData.body(targetDim).map(b -> b.position(now).sub(new Vector3d(0.5, 0.0, 0.5), new Vector3d()))
			.orElse(new Vector3d(1.0, 0.0, 0.0));
		aim.y = 0.0;
		if (aim.lengthSquared() < 1.0e-9) {
			aim.set(1.0, 0.0, 0.0);
		}
		aim.normalize(launchSpeed);
		simVel.set(aim);
		CompoundTag persisted = persistTag(data, fuelBefore);
		writeTransitFile(server, data.uuid(), persisted);
		ServerSubLevel arrival = ShipTransfer.attach(space, data, new Vec3(simPos.x, simPos.y, simPos.z), simVel);
		if (arrival == null) {
			LOGGER.error("POC TRANSFER_FAILED to=space_cubism:space");
			phase = Phase.IDLE;
			return;
		}
		ThrusterBlockEntity thruster = ShipTransfer.findThruster(arrival);
		double fuelAfter = thruster == null ? -1.0 : thruster.getFuel();
		boolean sameUuid = arrival.getUniqueId().equals(vesselId);
		LOGGER.info("POC TRANSFER_REAL from={} to=space_cubism:space uuid={} same_uuid={} mass={} fuel_before={} fuel_after={} active_before_transfer={} velocity_before=({}, {}, {}) velocity_after=({}, {}, {})",
			source.dimension().identifier(), arrival.getUniqueId(), sameUuid, arrival.getMassTracker().getMass(),
			fmt(fuelBefore), fmt(fuelAfter), thruster != null && thruster.isActive(),
			fmt(launchVelocity.x), fmt(launchVelocity.y), fmt(launchVelocity.z),
			fmt(simVel.x), fmt(simVel.y), fmt(simVel.z));
		if (thruster != null) {
			thruster.setActive(false);
		}
		LOGGER.info("POC THRUSTER_OFF_IN_SPACE fuel={} active={} target={} radius={} vacuum_drag=0 warp={}x accel_time={}",
			fmt(fuelAfter), thruster != null && thruster.isActive(), targetDim.identifier(), fmt(distance),
			fmt(warpFactor), useAccel);
		activeLevel = space;
		phase = Phase.TRANSIT;
		startTick = (long) now;
		logTicks = 0;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.level() == source) {
				player.teleport(new TeleportTransition(space, new Vec3(12.5, SPACE_Y + 5.0, 12.5), Vec3.ZERO, 0.0F, 30.0F, TeleportTransition.DO_NOTHING));
				flightPlayers.add(player);
			}
		}
	}

	/** Simulated physics step: thrust from the thruster fuel/accel, Newtonian planet gravity, no drag in vacuum. */
	private static void tickTransit(ServerLevel space, ServerSubLevel ship) {
		ThrusterBlockEntity thruster = ShipTransfer.findThruster(ship);
		double fuel = thruster == null ? 0.0 : thruster.getFuel();
		double timeScale = useAccel ? warpFactor : 1.0;
		double remaining = TICK_SECONDS * timeScale;
		SolarSystemData.Body body = SolarSystemData.body(targetDim).orElse(null);
		if (body == null) {
			LOGGER.error("POC TRANSIT_FAILED no target body {}", targetDim);
			phase = Phase.IDLE;
			return;
		}
		arrived = false;
		double lastThrust = 0.0;
		double lastGravity = 0.0;
		while (remaining > 1.0e-9 && !arrived) {
			// Adaptive substep: never move more than MAX_STEP_DISTANCE per step, so fast ships cannot skip the planet.
			double h = Math.min(MAX_SUBSTEP, remaining);
			h = Math.min(h, MAX_STEP_DISTANCE / Math.max(50.0, simVel.length()));
			Vector3d targetPos = body.position(simGameTime);
			Vector3d toTarget = targetPos.sub(simPos, new Vector3d());
			double dist = toTarget.length();
			if (dist <= CAPTURE_RADIUS) {
				arrived = true;
				break;
			}
			Vector3d dir = toTarget.div(dist, new Vector3d());
			double accel = ThrusterBlockEntity.THRUST_ACCEL;
			Vector3d thrust = new Vector3d();
			double throttle = 0.0;
			// First second in space: coast with the thruster off to show that vacuum has no friction.
			boolean canBurn = fuel > 0.0 && thruster != null && logTicks >= 20;
			if (canBurn) {
				// Guidance: match the planet's orbital velocity plus a closing speed that reaches zero at capture radius.
				double closeSpeed = Math.sqrt(2.0 * accel * Math.max(0.0, dist - CAPTURE_RADIUS));
				Vector3d desiredVel = body.velocity(simGameTime).add(dir.mul(closeSpeed, new Vector3d()));
				Vector3d dv = desiredVel.sub(simVel, new Vector3d());
				double dvLen = dv.length();
				if (dvLen > 0.05) {
					double magnitude = Math.min(accel, dvLen / h);
					thrust.set(dv).normalize(magnitude);
					throttle = Math.min(1.0, dvLen / (accel * h));
				}
				if (throttle > 0.0) {
					fuel = Math.max(0.0, fuel - ThrusterBlockEntity.FUEL_PER_SECOND * h * throttle);
				}
			}
			lastThrust = throttle > 0.0 ? ThrusterBlockEntity.THRUST_ACCEL * throttle : 0.0;
			Vector3d gravity = SolarSystemData.accelerationAt(simPos, simGameTime);
			lastGravity = gravity.length();
			Vector3d acceleration = gravity.add(thrust);
			simVel.fma(h, acceleration);
			simPos.fma(h, simVel);
			simGameTime += h * 20.0;
			remaining -= h;
			if (new Vector3d(simPos).distance(body.position(simGameTime)) <= CAPTURE_RADIUS) {
				arrived = true;
			}
		}
		if (thruster != null) {
			thruster.setFuel(fuel);
			double targetDist = new Vector3d(simPos).distance(body.position(simGameTime));
			boolean burning = fuel > 0.0 && lastThrust > 0.0 && !arrived;
			thruster.setActive(burning);
		}
		logTicks++;
		// Move the physical sub-level only once per second (or on arrival): at high warp, teleporting every tick
		// would force Sable's chunk tickets to load thousands of chunks along the path and exhaust the heap.
		if (logTicks % 20 == 0 || arrived) {
			ShipTransfer.place(space, ship, new Vec3(simPos.x, simPos.y, simPos.z), simVel);
			double targetDist = new Vector3d(simPos).distance(body.position(simGameTime));
			progress = targetDist;
			double elapsedReal = (space.getGameTime() - startTick) / 20.0;
			LOGGER.info("POC FLIGHT pos=({}, {}, {}) vel=({}, {}, {}) speed={} target_dist={} thrust={} gravity={} fuel={} elapsed_real={}s warp={}x",
				fmt(simPos.x), fmt(simPos.y), fmt(simPos.z), fmt(simVel.x), fmt(simVel.y), fmt(simVel.z),
				fmt(simVel.length()), fmt(targetDist), fmt(lastThrust), fmt(lastGravity), fmt(fuel), fmt(elapsedReal), fmt(useAccel ? warpFactor : 1.0));
		}
		if (arrived) {
			arriveAtTarget(space, ship, thruster);
		}
	}

	private static void arriveAtTarget(ServerLevel space, ServerSubLevel ship, ThrusterBlockEntity thruster) {
		MinecraftServer server = space.getServer();
		ServerLevel target = server.getLevel(targetDim);
		if (target == null) {
			LOGGER.error("POC ARRIVAL_FAILED target missing {}", targetDim);
			phase = Phase.IDLE;
			return;
		}
		SolarSystemData.Body body = SolarSystemData.body(targetDim).orElseThrow();
		Vector3d planet = body.position(simGameTime);
		Vector3d rel = planet.sub(simPos, new Vector3d());
		Vector3d inwardDir = rel.lengthSquared() > 1.0e-9 ? rel.normalize() : new Vector3d(0, 1, 0);
		// Planet frame: remove the planet orbital velocity (the planet dimension travels with the planet).
		Vector3d relativeVel = simVel.sub(body.velocity(simGameTime), new Vector3d());
		double inward = relativeVel.dot(inwardDir);
		// Velocity conservation: inward radial speed becomes downward vertical speed, tangential speed stays horizontal.
		Vector3d mapped = new Vector3d(relativeVel.x - inwardDir.x * inward, -inward, relativeVel.z - inwardDir.z * inward);
		double velocityBefore = relativeVel.length();
		double fuelBefore = thruster == null ? -1.0 : thruster.getFuel();
		SubLevelData data = ShipTransfer.detach(space, ship);
		deleteTransitFile(server, data.uuid());
		Vec3 arrivalPos = new Vec3(0.5, 150.5, 0.5);
		ServerSubLevel arrival = ShipTransfer.attach(target, data, arrivalPos, mapped);
		if (arrival == null) {
			LOGGER.error("POC ARRIVAL_FAILED dim={}", targetDim.identifier());
			phase = Phase.IDLE;
			return;
		}
		ThrusterBlockEntity thrusterAfter = ShipTransfer.findThruster(arrival);
		double fuelAfter = thrusterAfter == null ? -1.0 : thrusterAfter.getFuel();
		if (thrusterAfter != null) {
			thrusterAfter.setActive(false);
		}
		RigidBodyHandle arrivalHandle = RigidBodyHandle.of(arrival);
		Vector3d actualVelocity = arrivalHandle == null ? new Vector3d() : arrivalHandle.getLinearVelocity(new Vector3d());
		LOGGER.info("POC TRANSFER_REAL from=space_cubism:space to={} uuid={} same_uuid={} mass={} fuel_before={} fuel_after={} pos=({}, {}, {}) velocity_before=({}, {}, {}) velocity_mapped=({}, {}, {}) velocity_after=({}, {}, {}) speed_before={} speed_after={} same_speed={}",
			targetDim.identifier(), arrival.getUniqueId(), arrival.getUniqueId().equals(vesselId),
			arrival.getMassTracker().getMass(), fmt(fuelBefore), fmt(fuelAfter),
			fmt(arrivalPos.x), fmt(arrivalPos.y), fmt(arrivalPos.z),
			fmt(relativeVel.x), fmt(relativeVel.y), fmt(relativeVel.z), fmt(mapped.x), fmt(mapped.y), fmt(mapped.z),
			fmt(actualVelocity.x), fmt(actualVelocity.y), fmt(actualVelocity.z),
			fmt(velocityBefore), fmt(actualVelocity.length()),
			Math.abs(velocityBefore - mapped.length()) < 1.0e-3);
		LOGGER.info("POC VELOCITY_CONSERVED dim={} before={} mapped={} same_magnitude={}", targetDim.identifier(),
			fmt(velocityBefore), fmt(mapped.length()), Math.abs(velocityBefore - mapped.length()) < 1.0e-3);
		activeLevel = target;
		phase = Phase.LANDING;
		logTicks = 0;
		restTicks = 0;
		for (ServerPlayer player : flightPlayers) {
			if (player.level() == space) {
				player.teleport(new TeleportTransition(target, arrivalPos.add(10.0, 5.0, 10.0), Vec3.ZERO, 0.0F, 30.0F, TeleportTransition.DO_NOTHING));
			}
		}
	}

	/** Final retro-burn in the last blocks before contact: the ship brakes with its own thruster fuel. */
	public static void landingPhysicsTick(dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem system, double timeStep) {
		if (phase != Phase.LANDING) return;
		ServerLevel level = system.getLevel();
		if (level.dimension() != targetDim) return;
		ServerSubLevel ship = findShip(level);
		if (ship == null) return;
		RigidBodyHandle handle = RigidBodyHandle.of(ship);
		if (handle == null) return;
		ThrusterBlockEntity thruster = ShipTransfer.findThruster(ship);
		if (thruster == null || thruster.getFuel() <= 0.0) return;
		SeamLayout layout = SeamLayout.of(level);
		if (layout == null) return;
		Vector3d pos = ship.logicalPose().position();
		Vec3 pull = layout.gravity.spacePull(pos.x, pos.y - layout.centerY, pos.z);
		if (pull == null || pull.lengthSqr() < 1.0e-6) return;
		double share = pull.length();
		if (share < 0.5) return;
		Vector3d up = new Vector3d(-pull.x, -pull.y, -pull.z).normalize();
		double surfaceY = layout.centerY + layout.radius;
		double altitude = pos.y + ship.getMassTracker().getCenterOfMass().y() - surfaceY;
		Vector3d velocity = handle.getLinearVelocity(new Vector3d());
		double downward = -velocity.dot(up);
		if (altitude > 30.0 || downward <= 0.05) return;
		double mass = ship.getMassTracker().getMass();
		Vector3dc com = ship.getMassTracker().getCenterOfMass();
		if (mass <= 0.0 || com == null) return;
		double burn = Math.min(ThrusterBlockEntity.THRUST_ACCEL, 2.0 + downward * 4.0);
		double available = thruster.getFuel() / ThrusterBlockEntity.FUEL_PER_SECOND;
		double dt = Math.min(timeStep, available);
		if (dt <= 0.0) return;
		Vector3d impulse = up.mul(mass * burn * dt);
		ship.getOrCreateQueuedForceGroup(ForceGroups.PROPULSION.get()).applyAndRecordPointForce(com, impulse);
		thruster.setFuel(Math.max(0.0, thruster.getFuel() - ThrusterBlockEntity.FUEL_PER_SECOND * dt));
		thruster.setActive(true);
		if (logTicks % 5 == 0) {
			LOGGER.info("POC LANDING_BURN burn={} altitude={} downward={} mass={} fuel={}", fmt(burn), fmt(altitude), fmt(downward), fmt(mass), fmt(thruster.getFuel()));
		}
	}

	private static void tickLanding(ServerLevel level, ServerSubLevel ship, RigidBodyHandle handle) {
		Vector3d pos = ship.logicalPose().position();
		Vector3d velocity = handle.getLinearVelocity(new Vector3d());
		double speed = velocity.length();
		if (speed < 0.1) {
			restTicks++;
		} else {
			restTicks = 0;
		}
		logTicks++;
		SeamLayout layout = SeamLayout.of(level);
		double share = layout == null ? 1.0 : PlanetGravity.share(layout, pos);
		if (logTicks % 10 == 0) {
			LOGGER.info("POC DESCEND tick={} y={} vy={} speed={} rest={} gravity_share={} g={} pressure={}",
				logTicks, fmt(pos.y), fmt(velocity.y), fmt(speed), fmt(restTicks), fmt(share),
				fmt(PlanetGravity.baseGravity(level.dimension()) * share), fmt(SpacePhysics.pressureAt(level, pos)));
		}
		if (restTicks >= 20) {
			ThrusterBlockEntity thruster = ShipTransfer.findThruster(ship);
			for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
				if (p.level() == level) {
					QuestManager.onObjective(p, "land");
				}
			}
			LOGGER.info("POC LANDED dim={} uuid={} same_uuid={} y={} vy={} speed={} mass={} fuel={} ticks={} result=PASS",
				level.dimension().identifier(), ship.getUniqueId(), ship.getUniqueId().equals(vesselId),
				fmt(pos.y), fmt(velocity.y), fmt(speed), ship.getMassTracker().getMass(),
				thruster == null ? -1.0 : fmt(thruster.getFuel()), logTicks);
			phase = Phase.IDLE;
			flightPlayers.clear();
		}
	}

	// --- Transit persistence ---

	private static Path transitDir(MinecraftServer server) {
		return server.getWorldPath(LevelResource.ROOT).resolve("space_cubism_transit");
	}

	private static CompoundTag persistTag(SubLevelData data, double fuelBefore) {
		CompoundTag tag = data.fullTag().copy();
		CompoundTag meta = new CompoundTag();
		meta.putString("target", targetDim.identifier().toString());
		meta.putDouble("distance", distance);
		meta.putDouble("progress", progress);
		meta.putDouble("sim_px", simPos.x);
		meta.putDouble("sim_py", simPos.y);
		meta.putDouble("sim_pz", simPos.z);
		meta.putDouble("sim_vx", simVel.x);
		meta.putDouble("sim_vy", simVel.y);
		meta.putDouble("sim_vz", simVel.z);
		meta.putDouble("sim_game_time", simGameTime);
		meta.putDouble("warp", warpFactor);
		meta.putBoolean("accel", useAccel);
		meta.putString("launch_dim", launchDim.identifier().toString());
		meta.putDouble("fuel_before", fuelBefore);
		tag.put("space_cubism_transit", meta);
		return tag;
	}

	private static void writeTransitFile(MinecraftServer server, UUID uuid, CompoundTag tag) {
		try {
			Path dir = transitDir(server);
			Files.createDirectories(dir);
			Path file = dir.resolve(uuid + ".nbt");
			try (OutputStream out = Files.newOutputStream(file)) {
				NbtIo.writeCompressed(tag, out);
			}
			LOGGER.info("POC TRANSIT_SAVED file={} bytes={}", file.getFileName(), Files.size(file));
		} catch (Exception e) {
			LOGGER.error("POC TRANSIT_SAVE_FAILED", e);
		}
	}

	private static void deleteTransitFile(MinecraftServer server, UUID uuid) {
		try {
			Path file = transitDir(server).resolve(uuid + ".nbt");
			boolean deleted = Files.deleteIfExists(file);
			LOGGER.info("POC TRANSIT_FILE_DELETED file={} deleted={}", file.getFileName(), deleted);
		} catch (Exception e) {
			LOGGER.error("POC TRANSIT_DELETE_FAILED", e);
		}
	}

	private static void restoreTransit() {
		// Server started hook initializes the first transit found on disk (see onServerStarted).
	}

	/** Resumes a transit saved on disk after a server restart: the ship is reloaded in space at its saved progress. */
	public static void onServerStarted(MinecraftServer server) {
		try {
			Path dir = transitDir(server);
			if (!Files.isDirectory(dir)) {
				return;
			}
			List<Path> files;
			try (var stream = Files.list(dir)) {
				files = stream.filter(p -> p.getFileName().toString().endsWith(".nbt")).toList();
			}
			if (files.isEmpty()) {
				return;
			}
			ServerLevel space = server.getLevel(SpaceCubism.SPACE);
			if (space == null) {
				return;
			}
			Path file = files.getFirst();
			CompoundTag tag;
			try (InputStream in = Files.newInputStream(file)) {
				tag = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
			}
			CompoundTag meta = tag.getCompoundOrEmpty("space_cubism_transit");
			if (!tag.contains("uuid") || meta.isEmpty()) {
				LOGGER.warn("POC TRANSIT_RESTORE_SKIP invalid file {}", file.getFileName());
				return;
			}
			SubLevelData data = SubLevelSerializer.fromData(tag);
			String targetId = meta.getStringOr("target", "");
			ResourceKey<Level> restoredTarget = List.of(SpaceCubism.LUNA, SpaceCubism.MARS, SpaceCubism.VENUS).stream()
				.filter(k -> k.identifier().toString().equals(targetId)).findFirst().orElse(SpaceCubism.LUNA);
			vesselId = data.uuid();
			targetDim = restoredTarget;
			launchDim = Level.OVERWORLD;
			distance = meta.getDoubleOr("distance", targetRadius(restoredTarget));
			progress = meta.getDoubleOr("progress", 0.0);
			warpFactor = Math.max(1.0, meta.getDoubleOr("warp", 100.0));
			useAccel = meta.getBooleanOr("accel", false);
			simGameTime = meta.getDoubleOr("sim_game_time", space.getGameTime());
			simPos.set(meta.getDoubleOr("sim_px", 0.5), meta.getDoubleOr("sim_py", SPACE_Y), meta.getDoubleOr("sim_pz", 0.5));
			simVel.set(meta.getDoubleOr("sim_vx", 0.0), meta.getDoubleOr("sim_vy", 0.0), meta.getDoubleOr("sim_vz", 0.0));
			Vec3 pos = new Vec3(simPos.x, simPos.y, simPos.z);
			ServerSubLevel arrival = ShipTransfer.attach(space, data, pos, simVel);
			activeLevel = space;
			if (arrival == null) {
				LOGGER.error("POC TRANSIT_RESTORE_FAILED uuid={}", vesselId);
				return;
			}
			phase = Phase.TRANSIT;
			startTick = space.getGameTime();
			logTicks = 0;
			LOGGER.info("POC TRANSIT_RESTORED uuid={} target={} pos=({}, {}, {}) vel=({}, {}, {}) warp={} accel={} ok=true",
				vesselId, targetDim.identifier(), fmt(simPos.x), fmt(simPos.y), fmt(simPos.z),
				fmt(simVel.x), fmt(simVel.y), fmt(simVel.z), fmt(warpFactor), useAccel);
		} catch (Exception e) {
			LOGGER.error("POC TRANSIT_RESTORE_FAILED", e);
		}
	}

	// --- Orbit measurement over a known interval ---

	private static long measureTicksLeft;
	private static long measureStartTime;
	private static final Map<ResourceKey<Level>, Vector3d> measureStartPos = new LinkedHashMap<>();
	private static final Map<ResourceKey<Level>, Double> measureStartAngle = new LinkedHashMap<>();

	public static int startOrbitMeasure(CommandSourceStack source, int ticks) {
		MinecraftServer server = source.getServer();
		long now = server.overworld().getGameTime();
		measureTicksLeft = ticks;
		measureStartTime = now;
		measureStartPos.clear();
		measureStartAngle.clear();
		StringBuilder sb = new StringBuilder();
		for (SolarSystemData.Body body : SolarSystemData.bodies()) {
			Vector3d p = body.position(now);
			measureStartPos.put(body.dimension(), p);
			measureStartAngle.put(body.dimension(), body.currentAngle(now));
			LOGGER.info("POC ORBIT_SAMPLE1 body={} t={} ticks angle_deg={} pos=({}, {}, {}) radius={}",
				body.dimension().identifier(), now, fmt(Math.toDegrees(body.currentAngle(now))), fmt(p.x), fmt(p.y), fmt(p.z), fmt(p.length()));
			sb.append(body.dimension().identifier()).append(" ");
		}
		String msg = "Orbit measurement started for " + ticks + " ticks: " + sb;
		source.sendSuccess(() -> Component.literal(msg), false);
		return 1;
	}

	public static void tickOrbitMeasure(MinecraftServer server) {
		if (measureTicksLeft <= 0) {
			return;
		}
		long now = server.overworld().getGameTime();
		long dt = now - measureStartTime;
		if (dt < measureTicksLeft) {
			return;
		}
		measureTicksLeft = 0;
		double dtSeconds = dt / 20.0;
		for (SolarSystemData.Body body : SolarSystemData.bodies()) {
			Vector3d p1 = measureStartPos.get(body.dimension());
			Vector3d p2 = body.position(now);
			if (p1 == null) {
				continue;
			}
			double measured = Math.atan2(p1.x * p2.z - p1.z * p2.x, p1.x * p2.x + p1.z * p2.z);
			if (measured < 0) {
				measured += Math.PI * 2.0;
			}
			double measuredDeg = Math.toDegrees(measured);
			double expectedDeg = 360.0 * dtSeconds / body.periodSeconds();
			double expectedRad = Math.toRadians(expectedDeg);
			double errorDeg = Math.toDegrees(measured - expectedRad);
			while (errorDeg > 180.0) errorDeg -= 360.0;
			while (errorDeg < -180.0) errorDeg += 360.0;
			double r1 = Math.hypot(p1.x, p1.z);
			double r2 = Math.hypot(p2.x, p2.z);
			boolean pass = Math.abs(errorDeg) < 0.01 && Math.abs(r2 - body.orbitalRadius()) < 0.01 && Math.abs(r1 - body.orbitalRadius()) < 0.01;
			LOGGER.info("POC ORBIT_SAMPLE2 body={} t={} ticks angle_deg={} pos=({}, {}, {}) radius={}",
				body.dimension().identifier(), now, fmt(Math.toDegrees(body.currentAngle(now))), fmt(p2.x), fmt(p2.y), fmt(p2.z), fmt(p2.length()));
			LOGGER.info("POC ORBIT_MEASURE body={} dt_ticks={} dt_s={} expected_deg={} measured_deg={} error_deg={} r1={} r2={} formula_angle_deg={} result={}",
				body.dimension().identifier(), dt, fmt(dtSeconds), fmt(expectedDeg), fmt(measuredDeg), fmt(errorDeg),
				fmt(r1), fmt(r2), fmt(Math.toDegrees(body.currentAngle(now) - measureStartAngle.get(body.dimension()))), pass ? "PASS" : "FAIL");
		}
	}

	private static String fmt(double value) {
		return String.format(Locale.ROOT, "%.2f", value);
	}
}
