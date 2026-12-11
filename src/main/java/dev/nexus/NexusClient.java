package dev.nexus;

import dev.nexus.agent.AgentEngine;
import dev.nexus.agent.ServerProbe;
import dev.nexus.ai.Brain;
import dev.nexus.ai.Scanner;
import dev.nexus.config.NexusConfig;
import dev.nexus.gui.AiScreen;
import dev.nexus.gui.ClickGuiScreen;
import dev.nexus.gui.Hud;
import dev.nexus.module.ModuleManager;
import dev.nexus.render.RenderUtil;
import dev.nexus.util.Lang;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Nexus Utility Client - client-side entrypoint.
 *
 * <ul>
 *   <li>Right Shift  -> ClickGUI (all modules)</li>
 *   <li>Minus (-)    -> AI / scanner / agent screen</li>
 * </ul>
 */
public class NexusClient implements ClientModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger("Nexus");
	public static final ModuleManager modules = new ModuleManager();

	private static KeyBinding guiKey;
	private static KeyBinding aiKey;

	public static NexusConfig config() {
		return NexusConfig.get();
	}

	@Override
	public void onInitializeClient() {
		NexusConfig.load();
		Lang.init();
		modules.init();

		guiKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.nexus.gui", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "category.nexus"));
		aiKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.nexus.ai", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_MINUS, "category.nexus"));

		ClientTickEvents.START_CLIENT_TICK.register(this::startTick);
		ClientTickEvents.END_CLIENT_TICK.register(this::endTick);

		HudRenderCallback.EVENT.register((ctx, tickCounter) -> Hud.render(ctx, tickCounter.getTickDelta(false)));

		WorldRenderEvents.AFTER_TRANSLUCENT.register(ctx -> {
			if (ctx.matrixStack() == null) return;
			Vec3d look = Vec3d.fromPolar(ctx.camera().getPitch(), ctx.camera().getYaw());
			RenderUtil.begin(ctx.camera().getPos(), look);
			Scanner.I.render();
			modules.render3D(ctx.matrixStack(), ctx.tickCounter().getTickDelta(false));
			RenderUtil.flush(ctx.matrixStack());
		});

		ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
			if (!overlay) ServerProbe.onMessage(message.getString());
		});
		ClientReceiveMessageEvents.CHAT.register((message, signed, sender, params, ts) -> {
			ServerProbe.onMessage(message.getString());
			AgentEngine.I.onChat(sender == null ? "?" : sender.getName(), message.getString());
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			AgentEngine.I.stop(false);
			Scanner.I.clear();
			NexusConfig.save();
		});
		Runtime.getRuntime().addShutdownHook(new Thread(NexusConfig::save, "nexus-config-save"));
		Brain.greet();
		LOGGER.info("Nexus Utility Client loaded - Right Shift = ClickGUI, Minus = AI screen");
	}

	private void startTick(MinecraftClient mc) {
		AgentEngine.I.tick();
		modules.tick();
	}

	private void endTick(MinecraftClient mc) {
		Scanner.I.tick();
		NexusConfig.autosave();
		if (mc.world == null) {
			while (guiKey.wasPressed()) {
			}
			while (aiKey.wasPressed()) {
			}
			return;
		}
		while (guiKey.wasPressed()) {
			if (mc.currentScreen == null) mc.setScreen(new ClickGuiScreen());
		}
		while (aiKey.wasPressed()) {
			if (mc.currentScreen == null) mc.setScreen(new AiScreen());
		}
	}
}
