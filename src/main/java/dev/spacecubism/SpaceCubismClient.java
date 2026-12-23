package dev.spacecubism;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;

/** Registers the client receiver for the synchronized progressive gravity frames. */
public class SpaceCubismClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(GravityFramePayload.TYPE, (payload, context) -> {
			context.client().execute(() -> PlayerGravity.onClientPayload(payload));
		});
		ClientPlayNetworking.registerGlobalReceiver(OpenHelpPayload.TYPE, (payload, context) -> {
			context.client().execute(() -> EmiHelpBridge.display(payload.machine()));
		});
		ClientPlayNetworking.registerGlobalReceiver(OxygenPayload.TYPE, (payload, context) -> {
			context.client().execute(() -> OxygenManagerClient.onPayload(context.client(), payload));
		});
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			if (client.player != null) {
				SpaceCubismClientState.setLocalPlayerId(client.player.getId());
			}
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> PlayerGravity.clearClient());

		// Remember the local player id as soon as a tick sees it.
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (client.player != null) {
				SpaceCubismClientState.setLocalPlayerId(client.player.getId());
			}
		});
	}
}
