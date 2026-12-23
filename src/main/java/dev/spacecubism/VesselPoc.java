package dev.spacecubism;

import dev.cubism.cube.SeamLayout;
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
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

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
	private static final double MAX_SPEED = 20.0;
	private static final double ACCEL = 10.0;
	private static final double SPACE_Y = 100.5;

	private static final Map<ResourceKey<Level>, Double> DISTANCES = Map.of(
		SpaceCubism.LUNA, 50_000.0,
		SpaceCubism.MARS, 150_000.0,
		SpaceCubism.VENUS, 400_000.0
	);

	public enum Phase { IDLE, ASCENDING, TRANSIT, LANDING }

	private static Phase phase = Phase.IDLE;
	private static UUID vesselId;
	private static ResourceKey<Level> launchDim;
	private static ResourceKey<Level> targetDim;
	private static ServerLevel activeLevel;
	private static double warpFactor = 100.0;
	private static boolean useAccel = true;
	private static double distance;
	private static double progress;
	private static double transitTime; // logical seconds at warp 1
	private static boolean accelApplied;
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
		if (!DISTANCES.containsKey(target)) {
			source.sendFailure(Component.literal("Unknown target " + target.identifier()));
			return 0;
		}
		vesselId = ship.getUniqueId();
		launchDim = level.dimension();
		targetDim = target;
		activeLevel = level;
		phase = Phase.ASCENDING;
		logTicks = 0;
		restTicks = 0;
		startTick = level.getGameTime();
		flightPlayers.clear();
		thruster.setActive(true);
		double eta = estimateTime(DISTANCES.get(target), useAccel);
		LOGGER.info("POC LAUNCH uuid={} from={} target={} pos={} fuel={} active={} accel={}",
			ship.getUniqueId(), launchDim.identifier(), target.identifier(), ship.logicalPose().position(),
			thruster.getFuel(), thruster.isActive(), useAccel);
		String message = String.format(Locale.ROOT,
			"Launch started: uuid=%s target=%s distance=%.0f vmax=%.0f accel=%s eta=%.1fs warp=%.0fx (%.1fs real) fuel=%.1f",
			ship.getUniqueId(), target.identifier(), DISTANCES.get(target), MAX_SPEED, useAccel, eta, warpFactor, eta / warpFactor, thruster.getFuel());
		source.sendSuccess(() -> Component.literal(message), true);
		return 1;
	}

	public static int setWarp(CommandSourceStack source, double factor) {
		warpFactor = factor;
		LOGGER.info("POC WARP factor={}", factor);
		source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Warp factor set to %.1fx", factor)), true);
		return 1;
	}

	public static int setAccel(CommandSourceStack source, boolean on) {
		useAccel = on;
		source.sendSuccess(() -> Component.literal("Acceleration profile " + (on ? "on" : "off")), true);
		return 1;
	}

	public static int status(CommandSourceStack source) {
		String text = String.format(Locale.ROOT,
			"phase=%s vessel=%s launch=%s target=%s progress=%.1f/%.0f warp=%.0fx accel=%s",
			phase, vesselId, launchDim == null ? "-" : launchDim.identifier(), targetDim == null ? "-" : targetDim.identifier(),
			progress, distance, warpFactor, useAccel);
		LOGGER.info("POC STATUS {}", text);
		source.sendSuccess(() -> Component.literal(text), false);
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

	private static double estimateTime(double d, boolean accel) {
		if (!accel) {
			return d / MAX_SPEED;
		}
		double ramp = MAX_SPEED * MAX_SPEED / ACCEL;
		if (d <= ramp) {
			return 2.0 * Math.sqrt(d / ACCEL);
		}
		return 2.0 * (MAX_SPEED / ACCEL) + (d - ramp) / MAX_SPEED;
	}

	private static double speedAt(double p, double d) {
		if (!useAccel) {
			return MAX_SPEED;
		}
		double accelLimit = Math.sqrt(2.0 * ACCEL * Math.max(0.0, p));
		double decelLimit = Math.sqrt(2.0 * ACCEL * Math.max(0.0, d - p));
		return Math.min(MAX_SPEED, Math.min(accelLimit, decelLimit));
	}

	public static void tick(ServerLevel level) {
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
		double fuelBefore = ShipTransfer.findThruster(ship) == null ? -1.0 : ShipTransfer.findThruster(ship).getFuel();
		SubLevelData data = ShipTransfer.detach(source, ship);
		distance = DISTANCES.getOrDefault(targetDim, 50_000.0);
		progress = 0.0;
		transitTime = estimateTime(distance, useAccel);
		accelApplied = false;
		CompoundTag persisted = persistTag(data, fuelBefore);
		writeTransitFile(server, data.uuid(), persisted);
		ServerSubLevel arrival = ShipTransfer.attach(space, data, new Vec3(0.5, SPACE_Y, 0.5));
		if (arrival == null) {
			LOGGER.error("POC TRANSFER_FAILED to=space_cubism:space");
			phase = Phase.IDLE;
			return;
		}
		ThrusterBlockEntity thruster = ShipTransfer.findThruster(arrival);
		double fuelAfter = thruster == null ? -1.0 : thruster.getFuel();
		boolean sameUuid = arrival.getUniqueId().equals(vesselId);
		LOGGER.info("POC TRANSFER_REAL from={} to=space_cubism:space uuid={} same_uuid={} mass={} fuel_before={} fuel_after={} active_before_transfer={}",
			source.dimension().identifier(), arrival.getUniqueId(), sameUuid, arrival.getMassTracker().getMass(),
			fmt(fuelBefore), fmt(fuelAfter), thruster != null && thruster.isActive());
		if (thruster != null) {
			thruster.setActive(false);
		}
		LOGGER.info("POC THRUSTER_OFF_IN_SPACE fuel={} active={} distance={} vmax={} accel={} eta={}s warp={}x eta_real={}s",
			fmt(fuelAfter), thruster != null && thruster.isActive(), distance, MAX_SPEED, useAccel,
			fmt(transitTime), fmt(warpFactor), fmt(transitTime / warpFactor));
		activeLevel = space;
		phase = Phase.TRANSIT;
		startTick = space.getGameTime();
		logTicks = 0;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.level() == source) {
				player.teleport(new TeleportTransition(space, new Vec3(12.5, SPACE_Y + 5.0, 12.5), Vec3.ZERO, 0.0F, 30.0F, TeleportTransition.DO_NOTHING));
				flightPlayers.add(player);
			}
		}
	}

	private static void tickTransit(ServerLevel space, ServerSubLevel ship) {
		double v = speedAt(progress, distance);
		progress = Math.min(distance, progress + v * TICK_SECONDS * warpFactor);
		Vec3 pos = new Vec3(0.5 + progress, SPACE_Y, 0.5);
		ShipTransfer.place(space, ship, pos);
		logTicks++;
		if (logTicks % 20 == 0 || progress >= distance) {
			double elapsedReal = (space.getGameTime() - startTick) / 20.0;
			LOGGER.info("POC TRANSIT x={} progress={}/{} speed={} elapsed_real={}s eta_real={}s",
				fmt(pos.x), fmt(progress), fmt(distance), fmt(v), fmt(elapsedReal), fmt(transitTime / warpFactor));
		}
		for (ServerPlayer player : flightPlayers) {
			if (player.level() == space && logTicks % 10 == 0) {
				player.teleport(new TeleportTransition(space, pos.add(10.0, 5.0, 10.0), Vec3.ZERO, 0.0F, 30.0F, TeleportTransition.DO_NOTHING));
			}
		}
		if (progress >= distance) {
			arriveAtTarget(space, ship);
		}
	}

	private static void arriveAtTarget(ServerLevel space, ServerSubLevel ship) {
		MinecraftServer server = space.getServer();
		ServerLevel target = server.getLevel(targetDim);
		if (target == null) {
			LOGGER.error("POC ARRIVAL_FAILED target missing {}", targetDim);
			phase = Phase.IDLE;
			return;
		}
		double fuelBefore = ShipTransfer.findThruster(ship) == null ? -1.0 : ShipTransfer.findThruster(ship).getFuel();
		SubLevelData data = ShipTransfer.detach(space, ship);
		deleteTransitFile(server, data.uuid());
		Vec3 arrivalPos = new Vec3(0.5, 150.5, 0.5);
		ServerSubLevel arrival = ShipTransfer.attach(target, data, arrivalPos);
		if (arrival == null) {
			LOGGER.error("POC ARRIVAL_FAILED dim={}", targetDim.identifier());
			phase = Phase.IDLE;
			return;
		}
		ThrusterBlockEntity thruster = ShipTransfer.findThruster(arrival);
		double fuelAfter = thruster == null ? -1.0 : thruster.getFuel();
		LOGGER.info("POC TRANSFER_REAL from=space_cubism:space to={} uuid={} same_uuid={} mass={} fuel_before={} fuel_after={} pos=({}, {}, {})",
			targetDim.identifier(), arrival.getUniqueId(), arrival.getUniqueId().equals(vesselId),
			arrival.getMassTracker().getMass(), fmt(fuelBefore), fmt(fuelAfter),
			fmt(arrivalPos.x), fmt(arrivalPos.y), fmt(arrivalPos.z));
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
			LOGGER.info("POC DESCEND tick={} y={} vy={} speed={} rest={} gravity_share={} g={}",
				logTicks, fmt(pos.y), fmt(velocity.y), fmt(speed), fmt(restTicks), fmt(share),
				fmt(PlanetGravity.baseGravity(level.dimension()) * share));
		}
		if (restTicks >= 20) {
			ThrusterBlockEntity thruster = ShipTransfer.findThruster(ship);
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
			distance = meta.getDoubleOr("distance", DISTANCES.getOrDefault(restoredTarget, 50_000.0));
			progress = meta.getDoubleOr("progress", 0.0);
			warpFactor = Math.max(1.0, meta.getDoubleOr("warp", 100.0));
			useAccel = meta.getBooleanOr("accel", true);
			transitTime = estimateTime(distance, useAccel);
			Vec3 pos = new Vec3(0.5 + progress, SPACE_Y, 0.5);
			ServerSubLevel arrival = ShipTransfer.attach(space, data, pos);
			activeLevel = space;
			if (arrival == null) {
				LOGGER.error("POC TRANSIT_RESTORE_FAILED uuid={}", vesselId);
				return;
			}
			phase = Phase.TRANSIT;
			startTick = space.getGameTime();
			logTicks = 0;
			LOGGER.info("POC TRANSIT_RESTORED uuid={} target={} progress={}/{} warp={} ok=true",
				vesselId, targetDim.identifier(), fmt(progress), fmt(distance), fmt(warpFactor));
		} catch (Exception e) {
			LOGGER.error("POC TRANSIT_RESTORE_FAILED", e);
		}
	}

	private static String fmt(double value) {
		return String.format(Locale.ROOT, "%.2f", value);
	}
}
