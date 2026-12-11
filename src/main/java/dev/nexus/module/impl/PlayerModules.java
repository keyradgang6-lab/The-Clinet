package dev.nexus.module.impl;

import dev.nexus.agent.HumanLook;
import dev.nexus.agent.ToolUtil;
import dev.nexus.mixin.MinecraftClientAccessor;
import dev.nexus.module.Category;
import dev.nexus.module.Module;
import dev.nexus.render.Notifications;
import dev.nexus.setting.BoolSetting;
import dev.nexus.setting.NumberSetting;
import dev.nexus.setting.StringSetting;
import dev.nexus.util.Actions;
import dev.nexus.util.Lang;
import dev.nexus.util.Util;
import net.minecraft.block.BlockState;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.AbstractHorseEntity;
import net.minecraft.entity.vehicle.AbstractMinecartEntity;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import org.lwjgl.glfw.GLFW;

import java.util.List;
import java.util.Random;

/** Player / inventory quality-of-life modules. */
public final class PlayerModules {
	private PlayerModules() {
	}

	public static List<Module> all() {
		return List.of(new AutoTool(), new AutoEat(), new AutoFish(), new AutoReplenish(), new AutoDrop(), new InvMove(), new AntiAFK(), new Twerk(),
			new Spinbot(), new Derp(), new FastPlace(), new ToolSaver(), new AutoRepair(), new AutoMount(), new MiddleClickPearl(), new AutoUse());
	}

	// ------------------------------------------------------------------------------------------------
	/** Picks the best tool for what you are breaking / hitting, also pulling it from the inventory. */
	public static final class AutoTool extends Module {
		private final NumberSetting minDur = num("Min Durability %", 8, 0, 50, 1);
		private final BoolSetting useInv = bool("Use Inventory", true);
		private final BoolSetting weapons = bool("Weapons", true);
		private boolean warned;

		public AutoTool() {
			super("AutoTool", Category.PLAYER, "Automatically holds the best tool for the block you mine (also from your inventory) and skips tools that are almost broken");
		}

		@Override
		public void onTick() {
			if (mc.currentScreen != null || !mc.options.attackKey.isPressed()) {
				warned = false;
				return;
			}
			HitResult h = mc.crosshairTarget;
			if (h instanceof BlockHitResult bhr && h.getType() == HitResult.Type.BLOCK) {
				BlockState st = mc.world.getBlockState(bhr.getBlockPos());
				ToolUtil.Choice c = ToolUtil.choose(st, minDur.d() / 100.0, useInv.on());
				if (c.pick() == ToolUtil.Pick.LOW && !warned) {
					warned = true;
					Notifications.push(Lang.pick("AutoTool", "AutoTool"), Lang.pick("Every suitable tool is nearly broken - not using them.", "همه ابزارهای مناسب تقریباً خراب‌اند - استفاده نمی‌کنم."), Notifications.WARN);
				}
				if (c.pick() == ToolUtil.Pick.OK) ToolUtil.equip(c);
			} else if (h instanceof EntityHitResult && weapons.on()) {
				ToolUtil.equipWeapon(useInv.on());
			}
		}
	}

	public static final class AutoEat extends Module {
		private final NumberSetting hunger = num("Threshold", 14, 1, 19, 1);
		private int prev = -1;
		private int ticks;

		public AutoEat() {
			super("AutoEat", Category.PLAYER, "Eats the best food when you are hungry");
		}

		private static int nutrition(ItemStack s) {
			FoodComponent f = s.get(DataComponentTypes.FOOD);
			String id = Registries.ITEM.getId(s.getItem()).getPath();
			if (f == null || id.contains("rotten") || id.contains("spider_eye") || id.contains("pufferfish") || id.contains("poisonous") || id.contains("golden_apple") || id.contains("chorus")) return -1;
			return f.nutrition();
		}

		@Override
		public void onTick() {
			if (prev >= 0) {
				ticks++;
				mc.options.useKey.setPressed(true);
				if (!mc.player.isUsingItem() && ticks > 4 || mc.player.getHungerManager().getFoodLevel() >= 20) finish();
				return;
			}
			if (mc.player.getHungerManager().getFoodLevel() > hunger.i() || mc.currentScreen != null) return;
			int best = -1, bestN = 0;
			for (int i = 0; i < 9; i++) {
				int n = nutrition(mc.player.getInventory().getStack(i));
				if (n > bestN) {
					bestN = n;
					best = i;
				}
			}
			if (best < 0) return;
			prev = mc.player.getInventory().selectedSlot;
			Util.select(best);
			ticks = 0;
		}

		private void finish() {
			mc.options.useKey.setPressed(false);
			if (prev >= 0) Util.select(prev);
			prev = -1;
		}

		@Override
		protected void onDisable() {
			if (prev >= 0) finish();
		}
	}

	public static final class AutoFish extends Module {
		private int cooldown;
		private int age;

		public AutoFish() {
			super("AutoFish", Category.PLAYER, "Casts and reels in the fishing rod automatically when a fish bites");
		}

		@Override
		public void onTick() {
			if (!mc.player.getMainHandStack().isOf(Items.FISHING_ROD)) return;
			if (cooldown > 0) {
				cooldown--;
				return;
			}
			if (mc.player.fishHook == null) {
				Actions.useItem();
				cooldown = 25;
				age = 0;
				return;
			}
			age++;
			if (age > 40 && mc.player.fishHook.getVelocity().y < -0.045) {
				Actions.useItem();
				cooldown = 18;
			}
		}
	}

	public static final class AutoReplenish extends Module {
		private final NumberSetting threshold = num("Threshold", 8, 1, 32, 1);
		private int cooldown;

		public AutoReplenish() {
			super("AutoReplenish", Category.PLAYER, "Refills hotbar stacks (blocks, food, arrows) from your inventory");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0 || mc.currentScreen != null) return;
			var inv = mc.player.getInventory();
			for (int h = 0; h < 9; h++) {
				ItemStack s = inv.getStack(h);
				if (s.isEmpty() || !s.isStackable() || s.getCount() > threshold.i() || s.getCount() >= s.getMaxCount()) continue;
				for (int i = 9; i < 36; i++) {
					ItemStack o = inv.getStack(i);
					if (!ItemStack.areItemsAndComponentsEqual(s, o)) continue;
					int sid = mc.player.playerScreenHandler.syncId;
					mc.interactionManager.clickSlot(sid, i, 0, SlotActionType.PICKUP, mc.player);
					mc.interactionManager.clickSlot(sid, 36 + h, 0, SlotActionType.PICKUP, mc.player);
					mc.interactionManager.clickSlot(sid, i, 0, SlotActionType.PICKUP, mc.player);
					cooldown = 10;
					return;
				}
			}
		}
	}

	public static final class AutoDrop extends Module {
		private final StringSetting items = str("Blocks", "rotten_flesh, poisonous_potato, spider_eye, dirt, gravel, andesite, diorite, granite");
		private int cooldown;

		public AutoDrop() {
			super("AutoDrop", Category.PLAYER, "Throws away junk items whose id contains one of the listed words");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0 || mc.currentScreen != null) return;
			List<String> words = items.list();
			for (int i = 9; i < 45; i++) {
				ItemStack s = mc.player.playerScreenHandler.getSlot(i).getStack();
				if (s.isEmpty()) continue;
				String id = Registries.ITEM.getId(s.getItem()).getPath();
				for (String w : words) {
					if (id.contains(w)) {
						mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, i, 1, SlotActionType.THROW, mc.player);
						cooldown = 6;
						return;
					}
				}
			}
		}
	}

	public static final class InvMove extends Module {
		public InvMove() {
			super("InvMove", Category.PLAYER, "Keep walking and jumping while an inventory or chest is open");
		}

		@Override
		public void onTick() {
			if (!(mc.currentScreen instanceof HandledScreen) || mc.currentScreen instanceof ChatScreen) return;
			long handle = mc.getWindow().getHandle();
			KeyBinding[] keys = {mc.options.forwardKey, mc.options.backKey, mc.options.leftKey, mc.options.rightKey, mc.options.jumpKey, mc.options.sprintKey};
			for (KeyBinding k : keys) {
				int code = net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper.getBoundKeyOf(k).getCode();
				k.setPressed(InputUtil.isKeyPressed(handle, code));
			}
		}
	}

	public static final class AntiAFK extends Module {
		private final Random rnd = new Random();
		private int timer;
		private int jumpTimer;

		public AntiAFK() {
			super("AntiAFK", Category.PLAYER, "Moves and looks around now and then so servers do not kick you for being idle");
		}

		@Override
		public void onTick() {
			timer++;
			if (timer % 200 == 0) HumanLook.idleDrift(30f);
			if (timer % 40 == 0) HumanLook.idleDrift(8f);
			if (++jumpTimer > 400 + rnd.nextInt(400)) {
				jumpTimer = 0;
				mc.player.jump();
			}
			HumanLook.idleDrift(0f);
		}
	}

	public static final class Twerk extends Module {
		private int t;

		public Twerk() {
			super("Twerk", Category.PLAYER, "Rapidly toggles sneak");
		}

		@Override
		public void onTick() {
			mc.options.sneakKey.setPressed((t++ & 3) < 2);
		}

		@Override
		protected void onDisable() {
			if (mc.currentScreen == null) KeyBinding.updatePressedStates();
		}
	}

	public static final class Spinbot extends Module {
		private final NumberSetting speed = num("Speed", 30, 1, 90, 1);
		private float yaw;

		public Spinbot() {
			super("Spinbot", Category.PLAYER, "Spins your character for other players while your own view stays unchanged");
		}

		@Override
		public void onTick() {
			yaw += speed.f();
			Util.send(new PlayerMoveC2SPacket.LookAndOnGround(yaw, 0f, mc.player.isOnGround()));
		}
	}

	public static final class Derp extends Module {
		private final Random rnd = new Random();

		public Derp() {
			super("Derp", Category.PLAYER, "Random head movements visible to other players");
		}

		@Override
		public void onTick() {
			Util.send(new PlayerMoveC2SPacket.LookAndOnGround(rnd.nextFloat() * 360f - 180f, rnd.nextFloat() * 180f - 90f, mc.player.isOnGround()));
		}
	}

	public static final class FastPlace extends Module {
		public FastPlace() {
			super("FastPlace", Category.PLAYER, "Removes the delay between placing blocks / using items");
		}

		@Override
		public void onTick() {
			((MinecraftClientAccessor) mc).nexus$setItemUseCooldown(0);
		}
	}

	public static final class ToolSaver extends Module {
		private final NumberSetting minDur = num("Min Durability %", 5, 1, 30, 1);

		public ToolSaver() {
			super("ToolSaver", Category.PLAYER, "Never mines with a tool that is nearly broken: switches to a safe item instead");
		}

		@Override
		public void onTick() {
			if (!mc.options.attackKey.isPressed() || mc.currentScreen != null) return;
			ItemStack held = mc.player.getMainHandStack();
			if (held.isDamageable() && !ToolUtil.usable(held, minDur.d() / 100.0)) {
				int safe = Util.hotbar(s -> s.isEmpty() || !s.isDamageable());
				if (safe >= 0) Util.select(safe);
			}
		}
	}

	public static final class AutoRepair extends Module {
		private int prev = -1;
		private int timer;

		public AutoRepair() {
			super("AutoRepair", Category.PLAYER, "Throws XP bottles at your feet while armor is damaged (needs Mending armor)");
		}

		private boolean damaged() {
			for (ItemStack a : mc.player.getInventory().armor) if (!a.isEmpty() && a.isDamaged() && ToolUtil.durability(a) < 0.6) return true;
			return false;
		}

		@Override
		public void onTick() {
			int slot = Util.hotbar(s -> s.isOf(Items.EXPERIENCE_BOTTLE));
			if (slot < 0 || !damaged()) {
				if (prev >= 0) {
					Util.select(prev);
					prev = -1;
				}
				return;
			}
			if (prev < 0) prev = mc.player.getInventory().selectedSlot;
			Util.select(slot);
			if (HumanLook.smoothTo(mc.player.getYaw(), 90f, 25f) && ++timer % 6 == 0) Actions.useItem();
		}

		@Override
		protected void onDisable() {
			if (prev >= 0 && mc.player != null) Util.select(prev);
			prev = -1;
		}
	}

	public static final class AutoMount extends Module {
		private int cooldown;

		public AutoMount() {
			super("AutoMount", Category.PLAYER, "Gets into the nearest boat, minecart or horse");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0 || mc.player.hasVehicle()) return;
			Entity best = null;
			double bd = 9;
			for (Entity e : mc.world.getEntities()) {
				if (!(e instanceof BoatEntity || e instanceof AbstractMinecartEntity || e instanceof AbstractHorseEntity)) continue;
				double d = mc.player.squaredDistanceTo(e);
				if (d < bd) {
					bd = d;
					best = e;
				}
			}
			if (best != null) {
				mc.interactionManager.interactEntity(mc.player, best, Hand.MAIN_HAND);
				cooldown = 20;
			}
		}
	}

	public static final class MiddleClickPearl extends Module {
		private boolean was;

		public MiddleClickPearl() {
			super("MiddleClickPearl", Category.PLAYER, "Throws an ender pearl from your hotbar when you press the middle mouse button");
		}

		@Override
		public void onTick() {
			boolean down = mc.currentScreen == null && GLFW.glfwGetMouseButton(mc.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_MIDDLE) == GLFW.GLFW_PRESS;
			if (down && !was) {
				int slot = Util.hotbar(s -> s.isOf(Items.ENDER_PEARL));
				if (slot >= 0) {
					int prev = mc.player.getInventory().selectedSlot;
					Util.select(slot);
					Actions.useItem();
					Util.select(prev);
				}
			}
			was = down;
		}
	}

	public static final class AutoUse extends Module {
		private final NumberSetting delay = num("Delay", 10, 1, 100, 1);
		private int t;

		public AutoUse() {
			super("AutoUse", Category.PLAYER, "Right-clicks the held item at a fixed interval");
		}

		@Override
		public void onTick() {
			if (mc.currentScreen == null && ++t >= delay.i()) {
				t = 0;
				Actions.useItem();
			}
		}
	}

	static boolean unused(LivingEntity e) {
		return e == null;
	}
}
