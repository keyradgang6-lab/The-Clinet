package dev.nexus.module.impl;

import dev.nexus.NexusClient;
import dev.nexus.agent.ToolUtil;
import dev.nexus.module.Category;
import dev.nexus.module.Module;
import dev.nexus.setting.BoolSetting;
import dev.nexus.setting.NumberSetting;
import dev.nexus.util.Draw;
import dev.nexus.util.Lang;
import dev.nexus.util.Util;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/** HUD overlay modules. A tiny layout helper stacks the text panels so they never overlap. */
public final class HudModules {
	private static int leftY;
	private static int leftBottomY;
	private static int screenW;
	private static int screenH;

	private HudModules() {
	}

	public static List<Module> all() {
		return List.of(new Watermark(), new ArrayList_(), new Coordinates(), new FpsPing(), new Radar(), new Compass(), new ArmorStatus(), new TargetHUD(),
			new PotionHUD(), new Clock(), new SpeedMeter(), new ServerInfo(), new BiomeInfo(), new Keystrokes(), new ItemCounter(), new DurabilityHUD());
	}

	/** Called by the HUD before the modules draw. */
	public static void beginFrame(DrawContext ctx) {
		leftY = 4;
		leftBottomY = ctx.getScaledWindowHeight() - 4;
		screenW = ctx.getScaledWindowWidth();
		screenH = ctx.getScaledWindowHeight();
	}

	private static void leftLine(DrawContext ctx, String text, int color) {
		int w = Draw.width(text) + 8;
		Draw.round(ctx, 3, leftY, w, 11, 0x90000000);
		Draw.rect(ctx, 3, leftY + 1, 2, 9, 0xFF6C8CFF);
		Draw.text(ctx, text, 8, leftY + 2, color);
		leftY += 12;
	}

	private static void bottomLine(DrawContext ctx, String text, int color) {
		int w = Draw.width(text) + 8;
		leftBottomY -= 12;
		Draw.round(ctx, 3, leftBottomY, w, 11, 0x90000000);
		Draw.text(ctx, text, 7, leftBottomY + 2, color);
	}

	// ------------------------------------------------------------------------------------------------
	public static final class Watermark extends Module {
		public Watermark() {
			super("Watermark", Category.HUD, "Shows the client name");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			leftLine(c, "NEXUS  " + (mc.player == null ? "" : mc.player.getName().getString()), 0xFFFFFFFF);
		}
	}

	public static final class ArrayList_ extends Module {
		public ArrayList_() {
			super("ArrayList", Category.HUD, "Lists the enabled modules in the bottom-right corner");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			List<Module> on = new ArrayList<>();
			for (Module m : NexusClient.modules.all()) if (m.isEnabled() && m.showInList && m.category != Category.HUD) on.add(m);
			on.sort((a, b) -> Draw.width(label(b)) - Draw.width(label(a)));
			int y = screenH - 4;
			for (Module m : on) {
				String s = label(m);
				int w = Draw.width(s) + 8;
				y -= 11;
				Draw.rect(c, screenW - w - 2, y, w, 11, 0x80000000);
				Draw.rect(c, screenW - 3, y, 2, 11, 0xFF6C8CFF);
				Draw.text(c, s, screenW - w + 2, y + 2, 0xFFE6E8EF);
			}
		}

		private static String label(Module m) {
			return Lang.moduleName(m) + (m.hudInfo() != null ? " [" + m.hudInfo() + "]" : "");
		}
	}

	public static final class Coordinates extends Module {
		public Coordinates() {
			super("Coordinates", Category.HUD, "Shows your coordinates and the matching Nether / Overworld coordinates");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			BlockPos p = mc.player.getBlockPos();
			String dim = mc.world.getRegistryKey().getValue().getPath();
			String extra = dim.equals("the_nether") ? "  (OW " + p.getX() * 8 + " " + p.getZ() * 8 + ")" : dim.equals("overworld") ? "  (N " + p.getX() / 8 + " " + p.getZ() / 8 + ")" : "";
			leftLine(c, "XYZ " + p.getX() + " " + p.getY() + " " + p.getZ() + extra, 0xFFFFFFFF);
		}
	}

	public static final class FpsPing extends Module {
		public FpsPing() {
			super("FpsPing", Category.HUD, "Shows FPS and ping");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			String ping = "";
			if (mc.getNetworkHandler() != null) {
				PlayerListEntry e = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
				if (e != null) ping = "  |  " + e.getLatency() + " ms";
			}
			leftLine(c, mc.getCurrentFps() + " FPS" + ping, 0xFFB5BACB);
		}
	}

	public static final class Radar extends Module {
		private final NumberSetting range = num("Range", 40, 10, 100, 5);

		public Radar() {
			super("Radar", Category.HUD, "Mini radar: players red, hostile mobs orange, animals green, items yellow");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			int size = 72, x = screenW - size - 6, y = screenH / 2 - size / 2;
			Draw.round(c, x, y, size, size, 0xA0000000);
			Draw.outline(c, x, y, size, size, 0xFF22273A);
			int cx = x + size / 2, cy = y + size / 2;
			Draw.rect(c, cx - 1, cy - 1, 3, 3, 0xFFFFFFFF);
			double yaw = Math.toRadians(mc.player.getYaw());
			double cos = Math.cos(yaw), sin = Math.sin(yaw);
			for (Entity e : mc.world.getEntities()) {
				if (e == mc.player) continue;
				int col;
				if (e instanceof PlayerEntity) col = 0xFFFF4040;
				else if (e instanceof LivingEntity) col = Util.isHostile(e) ? 0xFFFF9020 : 0xFF40E060;
				else if (e instanceof ItemEntity) col = 0xFFFFD83A;
				else continue;
				double dx = e.getX() - mc.player.getX(), dz = e.getZ() - mc.player.getZ();
				double rx = (dx * -cos - dz * sin) / range.d() * (size / 2.0);
				double rz = (dx * -sin + dz * cos) / range.d() * (size / 2.0);
				if (Math.abs(rx) > size / 2 - 2 || Math.abs(rz) > size / 2 - 2) continue;
				Draw.rect(c, cx + (int) rx - 1, cy + (int) rz - 1, 3, 3, col);
			}
		}
	}

	public static final class Compass extends Module {
		public Compass() {
			super("Compass", Category.HUD, "Shows your facing direction at the top of the screen");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			float yaw = MathHelper.wrapDegrees(mc.player.getYaw());
			String[] names = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
			int idx = Math.floorMod(Math.round((yaw + 180f) / 45f), 8);
			String dir = names[idx];
			Draw.center(c, dir + "  " + (int) Math.floorMod((long) (yaw + 180), 360L) + "°", screenW / 2, 22, 0xFFE6E8EF);
		}
	}

	public static final class ArmorStatus extends Module {
		public ArmorStatus() {
			super("ArmorStatus", Category.HUD, "Shows your armor with durability bars above the hotbar");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			int x = screenW / 2 + 98, y = screenH - 40;
			for (int i = 3; i >= 0; i--) {
				ItemStack s = mc.player.getInventory().armor.get(i);
				if (s.isEmpty()) continue;
				c.drawItem(s, x, y);
				c.drawItemInSlot(mc.textRenderer, s, x, y);
				x += 17;
			}
		}
	}

	public static final class TargetHUD extends Module {
		public TargetHUD() {
			super("TargetHUD", Category.HUD, "Shows name and health of the entity you look at");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			LivingEntity t = mc.crosshairTarget instanceof EntityHitResult h && h.getEntity() instanceof LivingEntity le ? le : null;
			if (t == null) return;
			int w = 100, x = screenW / 2 + 12, y = screenH / 2 + 12;
			Draw.round(c, x, y, w, 24, 0xB0000000);
			Draw.text(c, Draw.fit(t.getName().getString(), w - 8), x + 4, y + 3, 0xFFFFFFFF);
			float f = MathHelper.clamp(t.getHealth() / t.getMaxHealth(), 0f, 1f);
			Draw.rect(c, x + 4, y + 15, w - 8, 5, 0xFF2A2F40);
			Draw.rect(c, x + 4, y + 15, (int) ((w - 8) * f), 5, Draw.lerp(0xFFFF4040, 0xFF40E060, f));
		}
	}

	public static final class PotionHUD extends Module {
		public PotionHUD() {
			super("PotionHUD", Category.HUD, "Lists your active potion effects with remaining time");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			for (StatusEffectInstance e : mc.player.getStatusEffects()) {
				int s = e.getDuration() / 20;
				bottomLine(c, e.getEffectType().value().getName().getString() + " " + (e.getAmplifier() + 1) + "  " + s / 60 + ":" + String.format("%02d", s % 60), 0xFFB5E8FF);
			}
		}
	}

	public static final class Clock extends Module {
		public Clock() {
			super("Clock", Category.HUD, "Shows real time and the in-game time of day");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			long t = (mc.world.getTimeOfDay() + 6000) % 24000;
			String game = String.format("%02d:%02d", t / 1000, (t % 1000) * 60 / 1000);
			leftLine(c, LocalTime.now().withNano(0) + "  |  MC " + game, 0xFFB5BACB);
		}
	}

	public static final class SpeedMeter extends Module {
		public SpeedMeter() {
			super("SpeedMeter", Category.HUD, "Shows your speed in blocks per second");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			leftLine(c, String.format("%.1f b/s", Util.speedBps()), 0xFFB5BACB);
		}
	}

	public static final class ServerInfo extends Module {
		public ServerInfo() {
			super("ServerInfo", Category.HUD, "Shows server address and player count");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			String a = mc.getCurrentServerEntry() != null ? mc.getCurrentServerEntry().address : "singleplayer";
			int n = mc.getNetworkHandler() == null ? 0 : mc.getNetworkHandler().getPlayerList().size();
			leftLine(c, a + "  (" + n + ")", 0xFFB5BACB);
		}
	}

	public static final class BiomeInfo extends Module {
		public BiomeInfo() {
			super("BiomeInfo", Category.HUD, "Shows the biome and dimension you are in");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			String b = mc.world.getBiome(mc.player.getBlockPos()).getKey().map(k -> k.getValue().getPath()).orElse("?");
			leftLine(c, b + "  |  " + mc.world.getRegistryKey().getValue().getPath(), 0xFFB5BACB);
		}
	}

	public static final class Keystrokes extends Module {
		public Keystrokes() {
			super("Keystrokes", Category.HUD, "Shows WASD / space key states");
		}

		private void key(DrawContext c, int x, int y, int w, String label, boolean down) {
			Draw.round(c, x, y, w, 16, down ? 0xE06C8CFF : 0x90000000);
			Draw.center(c, label, x + w / 2, y + 4, 0xFFFFFFFF);
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			int x = 6, y = screenH - 120;
			key(c, x + 18, y, 16, "W", mc.options.forwardKey.isPressed());
			key(c, x, y + 18, 16, "A", mc.options.leftKey.isPressed());
			key(c, x + 18, y + 18, 16, "S", mc.options.backKey.isPressed());
			key(c, x + 36, y + 18, 16, "D", mc.options.rightKey.isPressed());
			key(c, x, y + 36, 52, "SPACE", mc.options.jumpKey.isPressed());
		}
	}

	public static final class ItemCounter extends Module {
		private final BoolSetting icons = bool("Fill", true);

		public ItemCounter() {
			super("ItemCounter", Category.HUD, "Counts totems, pearls, golden apples, arrows and XP bottles in your inventory");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			net.minecraft.item.Item[] items = {Items.TOTEM_OF_UNDYING, Items.ENDER_PEARL, Items.GOLDEN_APPLE, Items.ARROW, Items.EXPERIENCE_BOTTLE};
			int x = screenW / 2 - 100, y = screenH - 58;
			for (net.minecraft.item.Item it : items) {
				int n = Util.count(s -> s.isOf(it));
				if (n == 0) continue;
				ItemStack st = new ItemStack(it);
				c.drawItem(st, x, y);
				Draw.shadow(c, String.valueOf(n), x + 17 - Draw.width(String.valueOf(n)), y + 9, 0xFFFFFFFF);
				x -= 20;
			}
		}
	}

	public static final class DurabilityHUD extends Module {
		public DurabilityHUD() {
			super("DurabilityHUD", Category.HUD, "Shows the durability of the tool in your hand and warns when it is low");
		}

		@Override
		public void onRender2D(DrawContext c, float td) {
			ItemStack s = mc.player.getMainHandStack();
			if (s.isEmpty() || !s.isDamageable()) return;
			double d = ToolUtil.durability(s);
			int remaining = s.getMaxDamage() - s.getDamage();
			String t = remaining + " / " + s.getMaxDamage() + (d < 0.1 ? "  !" : "");
			int w = Draw.width(t) + 10, x = screenW / 2 - w / 2, y = screenH / 2 + 30;
			Draw.round(c, x, y, w, 16, 0xB0000000);
			Draw.text(c, t, x + 5, y + 2, d < 0.1 ? 0xFFFF5050 : 0xFFE6E8EF);
			Draw.rect(c, x + 3, y + 12, w - 6, 2, 0xFF2A2F40);
			Draw.rect(c, x + 3, y + 12, (int) ((w - 6) * d), 2, Draw.lerp(0xFFFF4040, 0xFF40E060, (float) d));
		}
	}

	static boolean unused(BlockPos p) {
		return p == null;
	}
}
