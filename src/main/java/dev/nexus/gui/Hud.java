package dev.nexus.gui;

import dev.nexus.NexusClient;
import dev.nexus.agent.AgentEngine;
import dev.nexus.ai.Scanner;
import dev.nexus.render.Notifications;
import dev.nexus.util.Draw;
import dev.nexus.util.Lang;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

/** In-game overlay: HUD modules, top-right notifications and the agent / scanner status chips. */
public final class Hud {
	private Hud() {
	}

	public static void render(DrawContext ctx, float td) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.options.hudHidden || mc.world == null || mc.player == null) return;
		dev.nexus.module.impl.HudModules.beginFrame(ctx);
		NexusClient.modules.render2D(ctx, td);
		if (!(mc.currentScreen instanceof NexusScreen)) Notifications.render(ctx);

		int sw = ctx.getScaledWindowWidth();
		int y = 4;
		AgentEngine ag = AgentEngine.I;
		if (ag.isActive()) {
			String line = "AI  " + ag.goal().title() + (ag.goal().status().isEmpty() ? "" : "  |  " + ag.goal().status());
			line = Draw.fit(line, Math.min(sw - 260, 360));
			int w = Draw.width(line) + 16;
			int x = (sw - w) / 2;
			Draw.round(ctx, x, y, w, 14, 0xC00E1016);
			Draw.rect(ctx, x, y + 1, 2, 12, 0xFF3DDC84);
			Draw.text(ctx, line, x + 8, y + 3, 0xFFD7FBE4);
			y += 17;
		}
		Scanner sc = Scanner.I;
		if (sc.isActive() && sc.query() != null) {
			String line = Lang.pick("Scanning: ", "اسکن: ") + sc.query().label() + "  (" + (sc.query().base() ? sc.sites().size() : sc.hits().size()) + ")";
			int w = Draw.width(line) + 16;
			int x = (sw - w) / 2;
			Draw.round(ctx, x, y, w, 14, 0xC00E1016);
			Draw.rect(ctx, x, y + 1, 2, 12, 0xFFFF3030);
			Draw.text(ctx, line, x + 8, y + 3, 0xFFFFD2D2);
		}
	}
}
