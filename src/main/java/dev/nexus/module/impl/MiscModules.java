package dev.nexus.module.impl;

import dev.nexus.NexusClient;
import dev.nexus.agent.AgentEngine;
import dev.nexus.ai.Scanner;
import dev.nexus.module.Category;
import dev.nexus.module.Module;
import dev.nexus.render.Notifications;
import dev.nexus.setting.NumberSetting;
import dev.nexus.setting.StringSetting;
import dev.nexus.util.Lang;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.option.CloudRenderMode;
import net.minecraft.client.option.ParticlesMode;
import net.minecraft.entity.player.PlayerModelPart;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Miscellaneous modules: alerts, friends, chat tools, performance. */
public final class MiscModules {
	private MiscModules() {
	}

	public static List<Module> all() {
		return List.of(new Panic(), new Friends(), new MiddleClickFriend(), new ChatLogger(), new KeywordAlert(), new JoinLeaveAlert(), new DeathCoords(),
			new FPSBoost(), new SkinBlinker(), new MuteAll(), new LowHealthAlert(), new ArmorAlert(), new NightAlert(), new RainAlert(), new ServerBrand(),
			new Screenshotter(), new PingAlert(), new InventoryFullAlert(), new CopyCoords(), new ToggleToasts());
	}

	// ------------------------------------------------------------------------------------------------
	public static final class Panic extends Module {
		public Panic() {
			super("Panic", Category.MISC, "Emergency button: turns off every module, the scanner and the AI agent");
		}

		@Override
		protected void onEnable() {
			AgentEngine.I.stop(false);
			Scanner.I.clear();
			NexusClient.modules.disableAll();
			Notifications.push("Panic", Lang.pick("Everything is off.", "همه چیز خاموش شد."), Notifications.WARN);
		}
	}

	public static final class Friends extends Module {
		final StringSetting names = str("Message", "");

		public Friends() {
			super("Friends", Category.MISC, "Comma separated friend names: friends are never attacked and show green in ESP");
		}

		public static boolean isFriend(String name) {
			for (Module m : NexusClient.modules.all()) {
				if (m instanceof Friends f) {
					for (String n : f.names.list()) if (n.equalsIgnoreCase(name)) return true;
				}
			}
			return false;
		}
	}

	public static final class MiddleClickFriend extends Module {
		private boolean was;

		public MiddleClickFriend() {
			super("MiddleClickFriend", Category.MISC, "Middle-click a player to add or remove them from your friends");
		}

		@Override
		public void onTick() {
			boolean down = mc.currentScreen == null && GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_MIDDLE) == GLFW.GLFW_PRESS;
			if (down && !was && mc.crosshairTarget instanceof net.minecraft.util.hit.EntityHitResult e && e.getEntity() instanceof PlayerEntity p) {
				Friends f = NexusClient.modules.get(Friends.class);
				List<String> list = new java.util.ArrayList<>(f.names.list());
				String n = p.getName().getString().toLowerCase();
				boolean removed = list.remove(n);
				if (!removed) list.add(n);
				f.names.set(String.join(", ", list));
				Notifications.push("Friends", p.getName().getString() + (removed ? Lang.pick(" removed", " حذف شد") : Lang.pick(" added", " اضافه شد")), Notifications.OK);
			}
			was = down;
		}
	}

	public static final class ChatLogger extends Module {
		private final Path file = FabricLoader.getInstance().getConfigDir().resolve("nexus_chat.log");

		public ChatLogger() {
			super("ChatLogger", Category.MISC, "Saves every chat message to .minecraft/config/nexus_chat.log");
			ClientReceiveMessageEvents.GAME.register((msg, overlay) -> {
				if (isEnabled() && !overlay) write(msg.getString());
			});
			ClientReceiveMessageEvents.CHAT.register((msg, signed, sender, params, ts) -> {
				if (isEnabled()) write(msg.getString());
			});
		}

		private void write(String line) {
			try {
				Files.writeString(file, "[" + LocalTime.now().withNano(0) + "] " + line + System.lineSeparator(), StandardCharsets.UTF_8,
					StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			} catch (IOException ignored) {
			}
		}
	}

	public static final class KeywordAlert extends Module {
		private final StringSetting words = str("Message", "diamond, free, event");

		public KeywordAlert() {
			super("KeywordAlert", Category.MISC, "Shows a notification when chat contains one of your keywords");
			ClientReceiveMessageEvents.GAME.register((msg, overlay) -> check(msg.getString(), overlay));
			ClientReceiveMessageEvents.CHAT.register((msg, signed, sender, params, ts) -> check(msg.getString(), false));
		}

		private void check(String text, boolean overlay) {
			if (!isEnabled() || overlay) return;
			String l = text.toLowerCase();
			for (String w : words.list()) {
				if (l.contains(w)) {
					Notifications.push(Lang.pick("Keyword: ", "کلمه کلیدی: ") + w, text, Notifications.WARN, null, true);
					return;
				}
			}
		}
	}

	public static final class JoinLeaveAlert extends Module {
		private Set<String> known = new HashSet<>();
		private int t;

		public JoinLeaveAlert() {
			super("JoinLeaveAlert", Category.MISC, "Tells you when players join or leave the server");
		}

		@Override
		protected void onEnable() {
			known = names();
		}

		private Set<String> names() {
			Set<String> s = new HashSet<>();
			if (mc.getNetworkHandler() != null) for (PlayerListEntry e : mc.getNetworkHandler().getPlayerList()) s.add(e.getProfile().getName());
			return s;
		}

		@Override
		public void onTick() {
			if (++t % 20 != 0) return;
			Set<String> now = names();
			for (String n : now) if (!known.contains(n)) Notifications.push(Lang.pick("Player joined", "بازیکن وارد شد"), n, Notifications.INFO);
			for (String n : known) if (!now.contains(n)) Notifications.push(Lang.pick("Player left", "بازیکن خارج شد"), n, Notifications.INFO);
			known = now;
		}
	}

	public static final class DeathCoords extends Module {
		private boolean dead;

		public DeathCoords() {
			super("DeathCoords", Category.MISC, "Shows and remembers the coordinates where you died");
		}

		@Override
		public void onTick() {
			boolean now = mc.player.isDead() || mc.currentScreen instanceof DeathScreen;
			if (now && !dead) {
				BlockPos p = mc.player.getBlockPos();
				Notifications.push(Lang.pick("You died", "مردی"), p.getX() + " " + p.getY() + " " + p.getZ() + "  (" + mc.world.getRegistryKey().getValue().getPath() + ")", Notifications.FOUND, p, true);
				NexusClient.LOGGER.info("Death at {}", p.toShortString());
			}
			dead = now;
		}
	}

	public static final class FPSBoost extends Module {
		private CloudRenderMode clouds;
		private ParticlesMode particles;
		private boolean shadows;

		public FPSBoost() {
			super("FPSBoost", Category.MISC, "Lowers clouds, particles and entity shadows for more FPS");
		}

		@Override
		protected void onEnable() {
			clouds = mc.options.getCloudRenderMode().getValue();
			particles = mc.options.getParticles().getValue();
			shadows = mc.options.getEntityShadows().getValue();
			mc.options.getCloudRenderMode().setValue(CloudRenderMode.OFF);
			mc.options.getParticles().setValue(ParticlesMode.MINIMAL);
			mc.options.getEntityShadows().setValue(false);
		}

		@Override
		protected void onDisable() {
			if (clouds != null) {
				mc.options.getCloudRenderMode().setValue(clouds);
				mc.options.getParticles().setValue(particles);
				mc.options.getEntityShadows().setValue(shadows);
			}
		}
	}

	public static final class SkinBlinker extends Module {
		private final Random rnd = new Random();
		private int t;

		public SkinBlinker() {
			super("SkinBlinker", Category.MISC, "Randomly toggles your skin layers (jacket, hat, sleeves, pants)");
		}

		@Override
		public void onTick() {
			if (++t % 6 != 0) return;
			PlayerModelPart[] parts = PlayerModelPart.values();
			PlayerModelPart p = parts[rnd.nextInt(parts.length)];
			mc.options.togglePlayerModelPart(p, rnd.nextBoolean());
		}

		@Override
		protected void onDisable() {
			for (PlayerModelPart p : PlayerModelPart.values()) mc.options.togglePlayerModelPart(p, true);
		}
	}

	public static final class MuteAll extends Module {
		private double old = 1.0;

		public MuteAll() {
			super("MuteAll", Category.MISC, "Mutes the master volume while enabled");
		}

		@Override
		protected void onEnable() {
			old = mc.options.getSoundVolumeOption(SoundCategory.MASTER).getValue();
			mc.options.getSoundVolumeOption(SoundCategory.MASTER).setValue(0.0);
		}

		@Override
		protected void onDisable() {
			mc.options.getSoundVolumeOption(SoundCategory.MASTER).setValue(old <= 0 ? 1.0 : old);
		}
	}

	public static final class LowHealthAlert extends Module {
		private final NumberSetting health = num("Health", 6, 1, 19, 1);
		private boolean low;

		public LowHealthAlert() {
			super("LowHealthAlert", Category.MISC, "Warns you when your health is low");
		}

		@Override
		public void onTick() {
			boolean now = mc.player.getHealth() <= health.d();
			if (now && !low) Notifications.push(Lang.pick("Low health!", "جان کم است!"), (int) mc.player.getHealth() + " HP", Notifications.FOUND, null, true);
			low = now;
		}
	}

	public static final class ArmorAlert extends Module {
		private final boolean[] warned = new boolean[4];

		public ArmorAlert() {
			super("ArmorAlert", Category.MISC, "Warns you when a piece of armor is almost broken");
		}

		@Override
		public void onTick() {
			for (int i = 0; i < 4; i++) {
				ItemStack s = mc.player.getInventory().armor.get(i);
				boolean low = !s.isEmpty() && s.isDamageable() && (double) (s.getMaxDamage() - s.getDamage()) / s.getMaxDamage() < 0.1;
				if (low && !warned[i]) Notifications.push(Lang.pick("Armor almost broken", "زره در حال خراب شدن"), s.getName().getString(), Notifications.WARN, null, true);
				warned[i] = low;
			}
		}
	}

	public static final class NightAlert extends Module {
		private boolean night;

		public NightAlert() {
			super("NightAlert", Category.MISC, "Tells you when night starts and ends");
		}

		@Override
		public void onTick() {
			long t = mc.world.getTimeOfDay() % 24000;
			boolean now = t >= 12542 && t < 23460;
			if (now != night) {
				Notifications.push(now ? Lang.pick("Night is falling", "شب شد") : Lang.pick("Morning", "صبح شد"),
					now ? Lang.pick("Hostile mobs spawn now - find shelter or sleep.", "موجودات خصمانه اسپاون می‌شوند - پناه بگیر یا بخواب.") : Lang.pick("It is safe outside again.", "بیرون دوباره امن است."), Notifications.INFO);
			}
			night = now;
		}
	}

	public static final class RainAlert extends Module {
		private boolean rain;

		public RainAlert() {
			super("RainAlert", Category.MISC, "Tells you when it starts or stops raining");
		}

		@Override
		public void onTick() {
			boolean now = mc.world.isRaining();
			if (now != rain) Notifications.push(now ? Lang.pick("It started raining", "باران شروع شد") : Lang.pick("The rain stopped", "باران قطع شد"), "", Notifications.INFO);
			rain = now;
		}
	}

	public static final class ServerBrand extends Module {
		public ServerBrand() {
			super("ServerBrand", Category.MISC, "Shows the server software, address and player count once");
		}

		@Override
		protected void onEnable() {
			if (mc.getNetworkHandler() == null) return;
			String brand = mc.getNetworkHandler().getBrand();
			String addr = mc.getCurrentServerEntry() != null ? mc.getCurrentServerEntry().address : "singleplayer";
			Notifications.push("Server", addr + "\n" + brand + "\n" + mc.getNetworkHandler().getPlayerList().size() + " players", Notifications.INFO);
			setEnabled(false);
		}
	}

	public static final class Screenshotter extends Module {
		public Screenshotter() {
			super("Screenshotter", Category.MISC, "Takes a screenshot each time it is enabled");
		}

		@Override
		protected void onEnable() {
			ScreenshotRecorder.saveScreenshot(mc.runDirectory, mc.getFramebuffer(), msg -> Notifications.push("Screenshot", msg.getString(), Notifications.OK));
			setEnabled(false);
		}
	}

	public static final class PingAlert extends Module {
		private final NumberSetting limit = num("Threshold", 250, 50, 2000, 10);
		private long last;

		public PingAlert() {
			super("PingAlert", Category.MISC, "Warns you when your latency to the server is high");
		}

		@Override
		public void onTick() {
			if (mc.world.getTime() % 40 != 0 || mc.getNetworkHandler() == null) return;
			PlayerListEntry e = mc.getNetworkHandler().getPlayerListEntry(mc.player.getUuid());
			if (e != null && e.getLatency() > limit.i() && System.currentTimeMillis() - last > 30000) {
				last = System.currentTimeMillis();
				Notifications.push(Lang.pick("High ping", "پینگ بالا"), e.getLatency() + " ms", Notifications.WARN);
			}
		}
	}

	public static final class InventoryFullAlert extends Module {
		private long last;

		public InventoryFullAlert() {
			super("InventoryFullAlert", Category.MISC, "Warns you when your inventory has no free slot");
		}

		@Override
		public void onTick() {
			if (mc.world.getTime() % 40 != 0 || System.currentTimeMillis() - last < 30000) return;
			for (int i = 0; i < 36; i++) if (mc.player.getInventory().getStack(i).isEmpty()) return;
			last = System.currentTimeMillis();
			Notifications.push(Lang.pick("Inventory full", "اینونتوری پر است"), Lang.pick("Drop or store some items.", "چند آیتم را بینداز یا ذخیره کن."), Notifications.WARN);
		}
	}

	public static final class CopyCoords extends Module {
		public CopyCoords() {
			super("CopyCoords", Category.MISC, "Copies your coordinates to the clipboard each time it is enabled");
		}

		@Override
		protected void onEnable() {
			if (mc.player == null) return;
			BlockPos p = mc.player.getBlockPos();
			String s = p.getX() + " " + p.getY() + " " + p.getZ();
			mc.keyboard.setClipboard(s);
			Notifications.push(Lang.pick("Copied", "کپی شد"), s, Notifications.OK);
			setEnabled(false);
		}
	}

	public static final class ToggleToasts extends Module {
		public static boolean active;

		public ToggleToasts() {
			super("ToggleToasts", Category.MISC, "Shows a small notification every time a module is switched on or off");
		}

		@Override
		protected void onEnable() {
			active = true;
		}

		@Override
		protected void onDisable() {
			active = false;
		}
	}
}
