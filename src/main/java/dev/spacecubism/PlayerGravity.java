package dev.spacecubism;

import dev.cubism.cube.SeamLayout;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaterniond;
import org.joml.Quaterniondc;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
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
	private static final Map<UUID, DeckLocal> SLIDE_PLAYER = new HashMap<>();
	private static final Map<UUID, DeckLocal> SLIDE_AS = new HashMap<>();
	private static long serverTicks;
	// Client side, keyed by entity id: last received up vector and the previous one for partial-tick interpolation.
	private static final Map<Integer, Vector3f> CLIENT_UP = new HashMap<>();
	private static final Map<Integer, Vector3f> CLIENT_PREV = new HashMap<>();

	private record DeckLocal(String ship, Vector3d local, long tick) {}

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
			boolean tracked = tracking != null && !tracking.isRemoved();
			slideLogPlayer(player, tracked ? tracking : null);
			if (tracked) {
				SubLevel ship = tracking;
				Vector3dc sp = ship.logicalPose().position();
				AABB box = new AABB(sp.x() - 8, sp.y() - 8, sp.z() - 8, sp.x() + 8, sp.y() + 8, sp.z() + 8);
				for (Entity e : ((ServerLevel) player.level()).getEntities((Entity) null, box, ent -> ent instanceof ArmorStand)) {
					logArmorStand(e, ship);
				}
			} else {
				SLIDE_PLAYER.remove(player.getUUID());
			}
			// No position correction here: pure Sable behavior is measured first.
			int id = player.getId();
			Vector3f current = SERVER_UP.get(id);
			Vector3f target = targetUp(player);
			if (current == null) {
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

	private static void slideLogPlayer(ServerPlayer player, SubLevel ship) {
		if (ship == null) {
			return;
		}
		Vector3d pos = new Vector3d(player.getX(), player.getY(), player.getZ());
		Vector3d localNow = ship.logicalPose().transformPositionInverse(pos, new Vector3d());
		DeckLocal st = SLIDE_PLAYER.get(player.getUUID());
		if (st == null || !st.ship().equals(ship.getUniqueId().toString())) {
			st = new DeckLocal(ship.getUniqueId().toString(), localNow, serverTicks);
			SLIDE_PLAYER.put(player.getUUID(), st);
			SpaceCubism.LOGGER.info("POC SLIDE_SRV_TRACK sublevel={} local0=({}, {}, {}) pos=({}, {}, {})",
				ship.getUniqueId(), fmt((float) localNow.x), fmt((float) localNow.y), fmt((float) localNow.z),
				fmt((float) pos.x), fmt((float) pos.y), fmt((float) pos.z));
		}
		Vector3d theo = ship.logicalPose().transformPosition(new Vector3d(st.local()));
		double err = pos.distance(theo);
		Vec3 vel = player.getDeltaMovement();
		Vector3dc sp = ship.logicalPose().position();
		Vector3d up = ship.logicalPose().orientation().transform(new Vector3d(0, 1, 0));
		SpaceCubism.LOGGER.info("POC SLIDE_SRV tick={} tracking=true pos=({}, {}, {}) vel=({}, {}, {}) onGround={} ship_pos=({}, {}, {}) ship_up=({}, {}, {}) local=({}, {}, {}) theo=({}, {}, {}) err={} drift=({}, {}, {})",
			serverTicks, fmt((float) pos.x), fmt((float) pos.y), fmt((float) pos.z),
			fmt((float) vel.x), fmt((float) vel.y), fmt((float) vel.z), player.onGround(),
			fmt((float) sp.x()), fmt((float) sp.y()), fmt((float) sp.z()),
			fmt((float) up.x), fmt((float) up.y), fmt((float) up.z),
			fmt((float) localNow.x), fmt((float) localNow.y), fmt((float) localNow.z),
			fmt((float) theo.x), fmt((float) theo.y), fmt((float) theo.z),
			fmt((float) err),
			fmt((float) (localNow.x - st.local().x)), fmt((float) (localNow.y - st.local().y)), fmt((float) (localNow.z - st.local().z)));
	}

	private static void logArmorStand(Entity e, SubLevel ship) {
		Vector3d pos = new Vector3d(e.getX(), e.getY(), e.getZ());
		Vector3d localNow = ship.logicalPose().transformPositionInverse(pos, new Vector3d());
		DeckLocal st = SLIDE_AS.get(e.getUUID());
		if (st == null || !st.ship().equals(ship.getUniqueId().toString())) {
			st = new DeckLocal(ship.getUniqueId().toString(), localNow, serverTicks);
			SLIDE_AS.put(e.getUUID(), st);
			SpaceCubism.LOGGER.info("POC SLIDE_AS_TRACK entity={} id={} local0=({}, {}, {}) pos=({}, {}, {})",
				e.getType().toString(), e.getId(), fmt((float) localNow.x), fmt((float) localNow.y), fmt((float) localNow.z),
				fmt((float) pos.x), fmt((float) pos.y), fmt((float) pos.z));
		}
		Vector3d theo = ship.logicalPose().transformPosition(new Vector3d(st.local()));
		double err = pos.distance(theo);
		Vec3 vel = e.getDeltaMovement();
		SubLevel track = Sable.HELPER.getTrackingSubLevel(e);
		SpaceCubism.LOGGER.info("POC SLIDE_AS tick={} entity={} id={} tracking={} pos=({}, {}, {}) vel=({}, {}, {}) onGround={} err={} drift=({}, {}, {})",
			serverTicks, e.getType().toString(), e.getId(), track != null && !track.isRemoved(),
			fmt((float) pos.x), fmt((float) pos.y), fmt((float) pos.z),
			fmt((float) vel.x), fmt((float) vel.y), fmt((float) vel.z), e.onGround(),
			fmt((float) err),
			fmt((float) (localNow.x - st.local().x)), fmt((float) (localNow.y - st.local().y)), fmt((float) (localNow.z - st.local().z)));
	}

	/** Wanted up for a player: Sable sub-level up when standing on/tracked by a sub-level, else Cubism up. */
	public static Vector3f targetUp(Player player) {
		SubLevel subLevel = Sable.HELPER.getTrackingSubLevel(player);
		if (subLevel != null && !subLevel.isRemoved()) {
			Vector3d up = subLevel.logicalPose().orientation().transform(new Vector3d(0.0, 1.0, 0.0));
			if (up.lengthSquared() > 1.0e-9) {
				up.normalize();
				return new Vector3f((float) up.x, (float) up.y, (float) up.z);
			}
		}
		ServerLevel level = (ServerLevel) player.level();
		SeamLayout layout = SeamLayout.of(level);
		if (layout != null) {
			int region = layout.regionAt((int) Math.floor(player.getX()), (int) Math.floor(player.getZ()));
			Vec3 pull;
			if (region >= 0 && region != SeamLayout.SPACE) {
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
				Vec3 cube = layout.cubeOffset(SeamLayout.SPACE, player.getX(), player.getY(), player.getZ());
				pull = layout.gravity.spacePull(cube.x, cube.y, cube.z);
				if (pull == null || pull.lengthSqr() < 1.0e-6) {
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
		// On a Sable sub-level, Sable already carries and orients the entity with the ship frame.
		// Returning a custom orientation here made the player leave the deck under rotation.
		SubLevel tracking = Sable.HELPER.getTrackingSubLevel(entity);
		if (tracking != null && !tracking.isRemoved()) {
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
		SubLevel tracking = Sable.HELPER.getTrackingSubLevel(entity);
		if (tracking != null && !tracking.isRemoved()) {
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
