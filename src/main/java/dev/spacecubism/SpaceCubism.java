package dev.spacecubism;

import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.ryanhcode.sable.fabric.event.FabricSablePrePhysicsTickEvent;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Space Cubism: cube planets with Cubism and physical ships with Sable. */
public class SpaceCubism implements ModInitializer {
	public static final String MOD_ID = "space_cubism";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	public static final ResourceKey<Level> LUNA = key("luna");
	public static final ResourceKey<Level> MARS = key("mars");
	public static final ResourceKey<Level> VENUS = key("venus");
	public static final ResourceKey<Level> SPACE = key("space");

	private static ResourceKey<Level> key(String path) {
		return ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, Identifier.fromNamespaceAndPath(MOD_ID, path));
	}

	@Override
	public void onInitialize() {
		SpaceCubismBlocks.register();
		LunaWorldgen.register();
		PayloadTypeRegistry.clientboundPlay().register(GravityFramePayload.TYPE, GravityFramePayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(OpenHelpPayload.TYPE, OpenHelpPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(OxygenPayload.TYPE, OxygenPayload.CODEC);
		ServerTickEvents.END_SERVER_TICK.register(PlayerGravity::serverTick);
		ServerTickEvents.END_SERVER_TICK.register(OxygenManager::tick);
		ServerTickEvents.END_SERVER_TICK.register(EnvironmentManager::tick);
		ServerTickEvents.END_SERVER_TICK.register(QuestManager::tickChain);
		net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) ->
			QuestManager.onBlockBreak(level, player, state));
		ServerLifecycleEvents.SERVER_STARTED.register(OxygenManager::load);
		ServerLifecycleEvents.SERVER_STARTED.register(EnvironmentManager::load);
		net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> { OxygenManager.saveQuit(handler.player); EnvironmentManager.saveQuit(handler.player); });
		FabricSablePrePhysicsTickEvent.EVENT.register(VesselPoc::landingPhysicsTick);
		ServerTickEvents.END_SERVER_TICK.register(VesselPoc::tickOrbitMeasure);
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
			Commands.literal("spacecubism").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
				.then(tp("overworld", Level.OVERWORLD))
				.then(tp("luna", LUNA))
				.then(tp("mars", MARS))
				.then(tp("venus", VENUS))
				.then(tp("space", SPACE))
				.then(Commands.literal("vessel").executes(context -> buildVessel(context.getSource())))
				.then(Commands.literal("board").executes(context -> VesselPoc.board(context.getSource())))
				.then(Commands.literal("spin").then(Commands.argument("deg", IntegerArgument.integer(-360, 360)).executes(context -> VesselPoc.setSpin(context.getSource(), IntegerArgument.getInteger(context, "deg")))))
				.then(Commands.literal("launch")
					.executes(context -> VesselPoc.launch(context.getSource(), LUNA))
					.then(Commands.literal("luna").executes(context -> VesselPoc.launch(context.getSource(), LUNA)))
					.then(Commands.literal("mars").executes(context -> VesselPoc.launch(context.getSource(), MARS)))
					.then(Commands.literal("venus").executes(context -> VesselPoc.launch(context.getSource(), VENUS))))
				.then(Commands.literal("warp")
					.then(Commands.argument("factor", IntegerArgument.integer(1, 100000))
						.executes(context -> VesselPoc.setWarp(context.getSource(), IntegerArgument.getInteger(context, "factor")))))
				.then(Commands.literal("accel")
					.then(Commands.literal("on").executes(context -> VesselPoc.setAccel(context.getSource(), true)))
					.then(Commands.literal("off").executes(context -> VesselPoc.setAccel(context.getSource(), false))))
				.then(Commands.literal("status").executes(context -> VesselPoc.status(context.getSource())))
				.then(Commands.literal("orbit")
					.executes(context -> VesselPoc.orbits(context.getSource()))
					.then(Commands.literal("measure")
						.then(Commands.argument("ticks", IntegerArgument.integer(20, 24000))
							.executes(context -> VesselPoc.startOrbitMeasure(context.getSource(), IntegerArgument.getInteger(context, "ticks"))))))
				.then(Commands.literal("quest")
					.then(Commands.literal("list")
						.executes(context -> QuestManager.list(context.getSource(), null))
						.then(Commands.argument("period", StringArgument.word())
							.executes(context -> QuestManager.list(context.getSource(), StringArgument.getString(context, "period")))))
					.then(Commands.literal("progress")
						.then(Commands.argument("id", StringArgument.word())
							.then(Commands.argument("amount", IntegerArgument.integer(1, 1000))
								.executes(context -> QuestManager.credit(context.getSource(), StringArgument.getString(context, "id"), IntegerArgument.getInteger(context, "amount"))))))
					.then(Commands.literal("chain").executes(context -> QuestManager.chainList(context.getSource())))
					.then(Commands.literal("claim").executes(context -> QuestManager.claim(context.getSource())))
					.then(Commands.literal("completed").executes(context -> QuestManager.completed(context.getSource()))))
				.then(Commands.literal("oxygen")
					.executes(context -> OxygenManager.status(context.getSource().getPlayerOrException(), 0))
					.then(Commands.literal("fill").executes(context -> OxygenManager.status(context.getSource().getPlayerOrException(), OxygenManager.MAX_AIR))))
				.then(Commands.literal("help")
					.executes(context -> MachineHelp.help(context.getSource(), null))
					.then(Commands.argument("machine", StringArgument.word())
						.executes(context -> MachineHelp.help(context.getSource(), StringArgument.getString(context, "machine")))))
		));
		ServerTickEvents.START_LEVEL_TICK.register(VesselPoc::tick);
		FabricSablePrePhysicsTickEvent.EVENT.register(PlanetGravity::prePhysicsTick);
		FabricSablePrePhysicsTickEvent.EVENT.register(SpacePhysics::prePhysicsTick);
		SolarSystemData.bodies();
		ServerLifecycleEvents.SERVER_STARTED.register(VesselPoc::onServerStarted);
		LOGGER.info("Space Cubism initialized");
	}

	private static LiteralArgumentBuilder<CommandSourceStack> tp(String name, ResourceKey<Level> target) {
		return Commands.literal("tp").then(Commands.literal(name).executes(context -> {
			ServerPlayer player = context.getSource().getPlayerOrException();
			ServerLevel level = context.getSource().getServer().getLevel(target);
			if (level == null) {
				context.getSource().sendFailure(Component.literal("Dimension missing: " + target.identifier()));
				return 0;
			}
			double y = target == SPACE ? 100.0 : 130.0;
			player.teleport(new TeleportTransition(level, new Vec3(0.5, y, 0.5), Vec3.ZERO, 0.0F, 30.0F, TeleportTransition.DO_NOTHING));
			VesselPoc.LOGGER.info("POC TP player={} dim={} y={}", player.getName().getString(), target.identifier(), y);
			return 1;
		}));
	}

	private static int buildVessel(CommandSourceStack source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();
		ServerLevel level = player.level();
		var anchor = player.blockPosition().relative(player.getDirection(), 5).above(1);
		ServerSubLevel ship = VesselPoc.assembleVessel(level, anchor);
		if (ship == null) {
			source.sendFailure(Component.literal("Vessel assembly failed"));
			return 0;
		}
		VesselPoc.setVessel(ship.getUniqueId(), level.dimension());
		ThrusterBlockEntity thruster = ShipTransfer.findThruster(ship);
		source.sendSuccess(() -> Component.literal("Vessel assembled " + ship.getUniqueId() + " at " + ship.logicalPose().position()
			+ " fuel=" + (thruster == null ? "none" : String.format("%.1f", thruster.getFuel()))), true);
		return 1;
	}
}
