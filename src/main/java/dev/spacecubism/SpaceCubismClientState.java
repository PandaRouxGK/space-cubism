package dev.spacecubism;

import org.joml.Vector3f;

/** Tiny client helper to tell the local player's gravity frames apart in logs. */
public final class SpaceCubismClientState {
	private static volatile int localPlayerId = -1;

	private SpaceCubismClientState() {}

	public static void setLocalPlayerId(int id) {
		localPlayerId = id;
	}

	public static boolean isLocal(int id, Vector3f old, Vector3f next) {
		return id == localPlayerId;
	}
}
