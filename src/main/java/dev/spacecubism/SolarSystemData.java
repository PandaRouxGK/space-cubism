package dev.spacecubism;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Realistic (but scaled) solar system: circular coplanar orbits in the XZ plane of the {@code space_cubism:space}
 * frame, positions computed from game time, Newtonian attraction between planets and ships.
 * <p>
 * Data lives in {@code data/space_cubism/solar_system.json}: orbital radius (blocks), period (seconds), phase,
 * compressed mass (kg) and surface gravity. Masses are compressed ({@code M = g R^2 / G}) so that the orbital
 * radii stay playable in Minecraft while keeping Newton's law and the wanted surface gravities.
 */
public final class SolarSystemData {
	public static final double DEFAULT_G = 6.674e-11;
	public static final double DEFAULT_SOFTENING = 16.0;

	public record Body(ResourceKey<Level> dimension, double orbitalRadius, double periodSeconds, double phaseRadians,
					   double massKg, double cubeRadius, double surfaceGravity) {
		/** Position on its orbit at the given game time (ticks), in the space frame. */
		public Vector3d position(double gameTime) {
			double t = gameTime / 20.0;
			double angle = this.phaseRadians + Math.PI * 2.0 * t / this.periodSeconds;
			return new Vector3d(this.orbitalRadius * Math.cos(angle), 0.0, this.orbitalRadius * Math.sin(angle));
		}

		/** Current orbital velocity (derivative of {@link #position(long)}), in blocks/s. */
		public Vector3d velocity(double gameTime) {
			double t = gameTime / 20.0;
			double angle = this.phaseRadians + Math.PI * 2.0 * t / this.periodSeconds;
			double speed = Math.PI * 2.0 * this.orbitalRadius / this.periodSeconds;
			return new Vector3d(-speed * Math.sin(angle), 0.0, speed * Math.cos(angle));
		}

		public double currentAngle(double gameTime) {
			double t = gameTime / 20.0;
			return this.phaseRadians + Math.PI * 2.0 * t / this.periodSeconds;
		}
	}

	private static double G = DEFAULT_G;
	private static double softening = DEFAULT_SOFTENING;
	private static final List<Body> BODIES = new ArrayList<>();
	private static boolean loaded;

	private SolarSystemData() {}

	private static synchronized void ensureLoaded() {
		if (loaded) {
			return;
		}
		loaded = true;
		try (var in = SolarSystemData.class.getResourceAsStream("/data/space_cubism/solar_system.json")) {
			if (in == null) {
				SpaceCubism.LOGGER.error("SolarSystemData: resource missing");
				return;
			}
			JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
			G = root.has("gravity_constant") ? root.get("gravity_constant").getAsDouble() : DEFAULT_G;
			softening = root.has("softening_blocks") ? root.get("softening_blocks").getAsDouble() : DEFAULT_SOFTENING;
			JsonArray bodies = root.getAsJsonArray("bodies");
			for (var element : bodies) {
				JsonObject o = element.getAsJsonObject();
				Identifier id = Identifier.parse(o.get("dimension").getAsString());
				ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, id);
				BODIES.add(new Body(key, o.get("orbital_radius").getAsDouble(), o.get("period_seconds").getAsDouble(),
					Math.toRadians(o.get("phase_degrees").getAsDouble()), o.get("mass_kg").getAsDouble(),
					o.get("cube_radius").getAsDouble(), o.get("surface_gravity").getAsDouble()));
			}
			SpaceCubism.LOGGER.info("POC SOLAR_SYSTEM_LOADED bodies={} G={} softening={}", BODIES.size(), G, softening);
		} catch (Exception e) {
			SpaceCubism.LOGGER.error("POC SOLAR_SYSTEM_LOAD_FAILED", e);
		}
	}

	public static List<Body> bodies() {
		ensureLoaded();
		return List.copyOf(BODIES);
	}

	public static Optional<Body> body(ResourceKey<Level> dimension) {
		ensureLoaded();
		return BODIES.stream().filter(b -> b.dimension().equals(dimension)).findFirst();
	}

	public static double gravityConstant() {
		ensureLoaded();
		return G;
	}

	/** Newtonian attraction of all planets at a point of the space frame, in blocks/s^2. */
	public static Vector3d accelerationAt(Vector3d position, double gameTime) {
		ensureLoaded();
		Vector3d result = new Vector3d();
		double minSq = softening * softening;
		for (Body body : BODIES) {
			Vector3d p = body.position(gameTime);
			double dx = p.x - position.x;
			double dy = p.y - position.y;
			double dz = p.z - position.z;
			double d2 = Math.max(minSq, dx * dx + dy * dy + dz * dz);
			double d = Math.sqrt(d2);
			double factor = G * body.massKg() / (d2 * d);
			result.x += dx * factor;
			result.y += dy * factor;
			result.z += dz * factor;
		}
		return result;
	}
}
