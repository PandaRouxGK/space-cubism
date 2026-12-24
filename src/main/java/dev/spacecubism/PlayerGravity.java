package dev.spacecubism;

import dev.cubism.cube.SeamLayout;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Progressive player gravity direction. The server computes the wanted "up" of each player (the up of the Sable
 * sub-level under their feet, else the inverse of Cubism's pull near a planet edge/face), slerps it over about
 * 10 ticks and broadcasts the current value to all clients. Clients use the same smoothed direction to orient
 * the camera and the player model, so the local player and observers see the same progressive turn instead of a
 * 90 degree snap.
 */
public final class PlayerGravity {
	/** Fraction of the remaining angle turned each server tick (about 10 ticks for a 90 degree turn). */
	public static final float TURN_PER_TICK = 0.16F;

	// Server side, keyed by entity id: smoothed up vector.
	private static final Map<Integer, Vector3f> SERVER_UP = new HashMap<>();
	private static final Map<UUID, Integer> SERVER_IDS = new HashMap<>();
	private static final Map<Integer, Vector3f> SERVER_LAST_SENT = new HashMap<>();
	private static final Map<UUID, String> LAST_TRACK = new HashMap<>();
	private static final Map<UUID, DeckState> DECK = new HashMap<>();
	private static long serverTicks;

	/** Deck lock state: the player keeps this position in the sub-level frame while standing on the deck. */
	private static final class DeckState {
		final UUID ship;
		final Vector3d local;
		long tick;
		DeckState(UUID ship, Vector3d local, long tick) {
			this.ship = ship;
			this.local = local;
			this.tick = tick;
		}
	}
	// Client side, keyed by entity id: last received up vector and the previous one for partial-tick interpolation.
	private static final Map<Integer, Vector3f> CLIENT_UP = new HashMap<>();
	private static final Map<Integer, Vector3f> CLIENT_PREV = new HashMap<>();

	private PlayerGravity() {}

	public static void serverTick(MinecraftServer server) {
		serverTicks++;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			SubLevel tracking = Sable.HELPER.getTrackingSubLevel(player);
			String trackTag = tracking == null || tracking.isRemoved() ? "none" : tracking.getUniqueId().toString();
			if (!trackTag.equals(LAST_TRACK.put(player.getUUID(), trackTag)) || (tracking != null && serverTicks % 20 == 0)) {
				SpaceCubism.LOGGER.info("POC GRAVITY_TRACK player={} entity={} sublevel={} tracking={} pos=({}, {}, {})",
					player.getGameProfile().name(), player.getId(), trackTag, tracking != null && !tracking.isRemoved(), fmt((float) player.getX()), fmt((float) player.getY()), fmt((float) player.getZ()));
			}
			if (tracking != null && !tracking.isRemoved() && !player.isSpectator() && !player.isPassenger()) {
				shipDeckLock(player, tracking);
			} else {
				DECK.remove(player.getUUID());
			}
			int id = player.getId();
			Vector3f current = SERVER_UP.get(id);
			Vector3f target = targetUp(player);
			if (current == null) {
				// Start on the wanted direction when a player joins.
				current = new Vector3f(target);
				SERVER_UP.put(id, current);
			} else {
				current.lerp(target, TURN_PER_TICK).normalize();
			}
			Vector3f last = SERVER_LAST_SENT.get(id);
			boolean changed = last == null || last.distanceSquared(current) > 1.0e-8F;
			if (changed) {
				Vector3f sent = new Vector3f(current);
				SERVER_LAST_SENT.put(id, sent);
				GravityFramePayload payload = new GravityFramePayload(id, current.x, current.y, current.z);
				for (ServerPlayer observer : server.getPlayerList().getPlayers()) {
					ServerPlayNetworking.send(observer, payload);
				}
				float angle = (float) Math.toDegrees(current.angle(target));
				if (angle > 1.0F || last == null) {
					SpaceCubism.LOGGER.info("POC GRAVITY_SMOOTH player={} entity={} up=({}, {}, {}) target=({}, {}, {}) remaining_angle={} observers={}",
						player.getGameProfile().name(), id, fmt(current.x), fmt(current.y), fmt(current.z),
						fmt(target.x), fmt(target.y), fmt(target.z), fmt(angle), server.getPlayerList().getPlayers().size());
				}
			}
		}
	}

	/**
	 * Keeps a tracked player on the deck of a rotating Sable sub-level. While grounded, the player keeps its
	 * position in the sub-level frame: the ship rotation carries it and slow sliding is cancelled. Fast local
	 * movement (walking) is accepted. When airborne, world gravity is replaced by sub-level gravity.
	 */
	private static void shipDeckLock(ServerPlayer player, SubLevel subLevel) {
		Quaterniondc orientation = subLevel.logicalPose().orientation();
		Vector3d shipUp = orientation.transform(new Vector3d(0.0, 1.0, 0.0));
		if (shipUp.lengthSquared() <= 1.0e-9) {
			return;
		}
		shipUp.normalize();
		boolean flying = player.getAbilities().flying;
		DeckState previous = DECK.get(player.getUUID());
		boolean grace = previous != null && previous.ship.equals(subLevel.getUniqueId()) && serverTicks - previous.tick <= 6;
		boolean jumping = player.getDeltaMovement().y > 0.2;
		if (!flying && !jumping && (player.onGround() || grace)) {
			Vector3d localNow = subLevel.logicalPose().transformPositionInverse(new Vector3d(player.getX(), player.getY(), player.getZ()), new Vector3d());
			DeckState state = previous;
			if (state == null || !state.ship.equals(subLevel.getUniqueId()) || state.tick != serverTicks - 1) {
				state = new DeckState(subLevel.getUniqueId(), localNow, serverTicks);
				DECK.put(player.getUUID(), state);
			} else {
				// Keep the deck height and the local X/Z; accept local movement only when the player really walks.
				Vec3 dm = player.getDeltaMovement();
				double walkSpeed = Math.hypot(dm.x, dm.z);
				if (walkSpeed > 0.08) {
					state.local.x = localNow.x;
					state.local.z = localNow.z;
				}
				state.tick = serverTicks;
			}
			Vector3d want = subLevel.logicalPose().transformPosition(new Vector3d(state.local));
			if (want.distanceSquared(player.getX(), player.getY(), player.getZ()) > 1.0e-6) {
				player.setDeltaMovement(Vec3.ZERO);
				player.teleport(new TeleportTransition((ServerLevel) player.level(), new Vec3(want.x, want.y, want.z), Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
			}
			if (serverTicks % 10 == 0) {
				SpaceCubism.LOGGER.info("POC GRAVITY_LOCK player={} entity={} sublevel={} on_ground=true local=({}, {}, {}) pos=({}, {}, {}) up=({}, {}, {})",
					player.getGameProfile().name(), player.getId(), subLevel.getUniqueId(),
					fmt((float) state.local.x), fmt((float) state.local.y), fmt((float) state.local.z),
					fmt((float) player.getX()), fmt((float) player.getY()), fmt((float) player.getZ()),
					fmt((float) shipUp.x), fmt((float) shipUp.y), fmt((float) shipUp.z));
			}
		} else {
			DECK.remove(player.getUUID());
			if (!flying) {
				// Vanilla applies 0.08 down each tick on world Y: cancel it, then apply 0.08 down along the ship.
				double g = 0.08;
				player.addDeltaMovement(new Vec3(-shipUp.x * g, (1.0 - shipUp.y) * g, -shipUp.z * g));
			}
		}
	}

	/** Wanted up for a player: Sable sub-level up when standing on/tracked by a sub-level, else Cubism up. */
	public static Vector3f targetUp(Player player) {
		SubLevel subLevel = Sable.HELPER.getTrackingSubLevel(player);
		if (subLevel != null && !subLevel.isRemoved()) {
			Vector3d up = subLevel.logicalPose().orientation().transform(new Vector3d(0.0, 1.0, 0.0));
			if (up.lengthSquared() > 1.0e-9) {
				up.normalize();
				// Keep the turn on the shortest path: if the sub-level rotates continuously the up follows it directly.
				return new Vector3f((float) up.x, (float) up.y, (float) up.z);
			}
		}
		ServerLevel level = (ServerLevel) player.level();
		SeamLayout layout = SeamLayout.of(level);
		if (layout != null) {
			int region = layout.regionAt((int) Math.floor(player.getX()), (int) Math.floor(player.getZ()));
			Vec3 pull;
			if (region >= 0 && region != SeamLayout.SPACE) {
				// Cube frame for this face region, then Cubism's pull, then back to the storage frame.
				Vec3 cube = layout.cubeOffset(region, player.getX(), player.getY(), player.getZ());
				Vec3 cubePull = layout.gravity.spacePull(cube.x, cube.y, cube.z);
				if (cubePull == null || cubePull.lengthSqr() < 1.0e-6) {
					return new Vector3f(0.0F, 1.0F, 0.0F);
				}
				int[] m = layout.rotation(region);
				pull = new Vec3(
					m[0] * cubePull.x + m[3] * cubePull.y + m[6] * cubePull.z,
					m[1] * cubePull.x + m[4] * cubePull.y + m[7] * cubePull.z,
					m[2] * cubePull.x + m[5] * cubePull.y + m[8] * cubePull.z);
			} else if (region == SeamLayout.SPACE) {
				// Space region stores the cube frame at SPACE_X: map to the cube frame first.
				Vec3 cube = layout.cubeOffset(SeamLayout.SPACE, player.getX(), player.getY(), player.getZ());
				pull = layout.gravity.spacePull(cube.x, cube.y, cube.z);
				if (pull == null || pull.lengthSqr() < 1.0e-6) {
					// Past the exosphere gravity points back to the cube center.
					pull = cube.scale(-1.0);
				}
			} else {
				pull = null;
			}
			if (pull != null && pull.lengthSqr() > 1.0e-6) {
				Vec3 up = pull.scale(-1.0).normalize();
				return new Vector3f((float) up.x, (float) up.y, (float) up.z);
			}
		}
		return new Vector3f(0.0F, 1.0F, 0.0F);
	}

	public static void onClientPayload(GravityFramePayload payload) {
		int id = payload.entityId();
		Vector3f next = new Vector3f(payload.x(), payload.y(), payload.z());
		if (next.lengthSquared() < 1.0e-8F) {
			next.set(0.0F, 1.0F, 0.0F);
		}
		next.normalize();
		Vector3f old = CLIENT_UP.get(id);
		if (old != null) {
			CLIENT_PREV.put(id, new Vector3f(old));
		}
		CLIENT_UP.put(id, next);
		if (SpaceCubismClientState.isLocal(id, old, next)) {
			SpaceCubism.LOGGER.info("POC GRAVITY_CLIENT entity={} up=({}, {}, {}) prev=({}, {}, {})",
				id, fmt(next.x), fmt(next.y), fmt(next.z),
				old == null ? "-" : fmt(old.x), old == null ? "-" : fmt(old.y), old == null ? "-" : fmt(old.z));
		} else if (old == null || old.angle(next) > Math.toRadians(1.0)) {
			SpaceCubism.LOGGER.info("POC GRAVITY_CLIENT_REMOTE entity={} up=({}, {}, {}) prev=({}, {}, {})",
				id, fmt(next.x), fmt(next.y), fmt(next.z),
				old == null ? "-" : fmt(old.x), old == null ? "-" : fmt(old.y), old == null ? "-" : fmt(old.z));
		}
	}

	public static void clearClient() {
		CLIENT_UP.clear();
		CLIENT_PREV.clear();
	}

	/** Rotation from the entity local up (+Y) to its smoothed world up, or null when the direction is plain up. */
	public static Quaterniond orientation(Entity entity, float partialTicks) {
		if (!(entity instanceof Player)) {
			return null;
		}
		Vector3f up = CLIENT_UP.get(entity.getId());
		Vector3f prev = CLIENT_PREV.get(entity.getId());
		if (up == null) {
			return null;
		}
		Vector3f blended = new Vector3f(up);
		if (prev != null && partialTicks > 0.0F && partialTicks < 1.0F) {
			blended.lerp(prev, 1.0F - partialTicks).normalize();
		}
		if (blended.distanceSquared(0.0F, 1.0F, 0.0F) < 1.0e-8F) {
			return null;
		}
		Quaternionf q = new Quaternionf().rotationTo(0.0F, 1.0F, 0.0F, blended.x, blended.y, blended.z);
		return new Quaterniond(q);
	}

	public static boolean hasOrientation(Entity entity) {
		if (!(entity instanceof Player)) {
			return false;
		}
		Vector3f up = CLIENT_UP.get(entity.getId());
		return up != null && up.distanceSquared(0.0F, 1.0F, 0.0F) >= 1.0e-8F;
	}

	/** Server side orientation when the server itself needs the smoothed frame for a player. */
	public static Quaterniondc serverOrientation(Entity entity) {
		if (!(entity instanceof Player)) {
			return null;
		}
		Vector3f up = SERVER_UP.get(entity.getId());
		if (up == null) {
			return null;
		}
		Quaternionf q = new Quaternionf().rotationTo(0.0F, 1.0F, 0.0F, up.x, up.y, up.z);
		return new Quaterniond(q);
	}

	public static Vector3f clientUp(int entityId) {
		return CLIENT_UP.get(entityId);
	}

	private static String fmt(float value) {
		return String.format(java.util.Locale.ROOT, "%.3f", value);
	}
}
