package dev.nexus.module.impl;

import dev.nexus.agent.CombatGuard;
import dev.nexus.agent.Controls;
import dev.nexus.agent.HumanLook;
import dev.nexus.agent.ToolUtil;
import dev.nexus.module.Category;
import dev.nexus.module.Module;
import dev.nexus.setting.BoolSetting;
import dev.nexus.setting.ModeSetting;
import dev.nexus.setting.NumberSetting;
import dev.nexus.util.Actions;
import dev.nexus.util.Util;
import net.minecraft.client.gui.screen.DeathScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.potion.Potions;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.text.Text;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.List;
import java.util.Random;

/** Combat / PvP modules. */
public final class CombatModules {
	private CombatModules() {
	}

	public static List<Module> all() {
		return List.of(new KillAura(), new MobAura(), new TriggerBot(), new AutoClicker(), new Criticals(), new AimAssist(), new BowAimbot(),
			new AutoTotem(), new AutoArmor(), new AutoWeapon(), new AutoShield(), new AutoPotion(), new AutoGapple(), new Velocity(),
			new FastBow(), new TargetStrafe(), new AutoLog(), new AutoRespawn(), new AntiBot(), new WTap(), new ShieldBreaker(), new AutoDefend());
	}

	static boolean cooledDown() {
		return mc.player.getAttackCooldownProgress(0.5f) >= 0.95f;
	}

	static Entity crosshairEntity() {
		HitResult h = mc.crosshairTarget;
		return h instanceof EntityHitResult e ? e.getEntity() : null;
	}

	private static final net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();

	// ------------------------------------------------------------------------------------------------
	public static final class KillAura extends Module {
		private final NumberSetting range = num("Range", 4.2, 2, 6, 0.1);
		private final BoolSetting players = bool("Players", true);
		private final BoolSetting mobs = bool("Mobs", true);
		private final BoolSetting animals = bool("Animals", false);
		private final BoolSetting smooth = bool("Smooth Look", true);
		private final NumberSetting lookSpeed = num("Look Speed", 14, 4, 40, 1);
		private final BoolSetting weapons = bool("Weapons", true);
		private LivingEntity target;

		public KillAura() {
			super("KillAura", Category.COMBAT, "Attacks nearby targets with smooth aiming and full attack cooldown");
		}

		@Override
		public void onTick() {
			target = Util.nearest(range.d(), e -> Util.isTarget(e, players.on(), mobs.on(), animals.on()) && mc.player.canSee(e));
			if (target == null) return;
			if (weapons.on()) ToolUtil.equipWeapon(false);
			Vec3d aim = Util.aimPoint(target);
			boolean aligned;
			if (smooth.on()) aligned = HumanLook.lookAt(aim, lookSpeed.f());
			else {
				float[] r = Util.rotationsTo(Util.eye(), aim);
				Actions.setRotation(r[0], r[1]);
				aligned = true;
			}
			if (aligned && cooledDown() && mc.player.distanceTo(target) <= range.d()) Actions.attack(target);
		}

		@Override
		public String hudInfo() {
			return target == null ? null : target.getName().getString();
		}

		@Override
		protected void onDisable() {
			target = null;
		}
	}

	public static final class MobAura extends Module {
		private final NumberSetting range = num("Range", 4.0, 2, 6, 0.1);
		private final NumberSetting lookSpeed = num("Look Speed", 16, 4, 40, 1);

		public MobAura() {
			super("MobAura", Category.COMBAT, "Only attacks hostile mobs (never players or animals)");
		}

		@Override
		public void onTick() {
			LivingEntity t = Util.nearest(range.d(), e -> Util.isHostile(e) && mc.player.canSee(e));
			if (t == null) return;
			ToolUtil.equipWeapon(false);
			if (HumanLook.lookAt(Util.aimPoint(t), lookSpeed.f()) && cooledDown()) Actions.attack(t);
		}
	}

	public static final class TriggerBot extends Module {
		private final BoolSetting players = bool("Players", true);
		private final BoolSetting mobs = bool("Mobs", true);
		private final BoolSetting animals = bool("Animals", false);

		public TriggerBot() {
			super("TriggerBot", Category.COMBAT, "Attacks whatever your crosshair points at as soon as the cooldown is ready");
		}

		@Override
		public void onTick() {
			Entity e = crosshairEntity();
			if (e != null && Util.isTarget(e, players.on(), mobs.on(), animals.on()) && cooledDown()) Actions.attack(e);
		}
	}

	public static final class AutoClicker extends Module {
		private final NumberSetting cps = num("Speed", 8, 1, 20, 1);
		private final BoolSetting onlyHold = bool("Only Visible", true);
		private int timer;

		public AutoClicker() {
			super("AutoClicker", Category.COMBAT, "Clicks automatically while the attack key is held");
		}

		@Override
		public void onTick() {
			if (mc.currentScreen != null || (onlyHold.on() && !mc.options.attackKey.isPressed())) return;
			if (++timer < 20 / cps.i()) return;
			timer = 0;
			Entity e = crosshairEntity();
			if (e != null && cooledDown()) Actions.attack(e);
		}
	}

	public static final class Criticals extends Module {
		public Criticals() {
			super("Criticals", Category.COMBAT, "Sends a tiny hop before each attack so hits count as critical");
		}

		@Override
		public void onTick() {
			Entity e = crosshairEntity();
			if (e == null || !mc.options.attackKey.isPressed() || !mc.player.isOnGround() || mc.player.isTouchingWater()) return;
			if (!cooledDown()) return;
			double x = mc.player.getX(), y = mc.player.getY(), z = mc.player.getZ();
			Util.send(new PlayerMoveC2SPacket.PositionAndOnGround(x, y + 0.0625, z, false));
			Util.send(new PlayerMoveC2SPacket.PositionAndOnGround(x, y, z, false));
		}
	}

	public static final class AimAssist extends Module {
		private final NumberSetting range = num("Range", 4.5, 2, 8, 0.1);
		private final NumberSetting speed = num("Look Speed", 6, 1, 20, 1);
		private final BoolSetting players = bool("Players", true);
		private final BoolSetting mobs = bool("Mobs", true);

		public AimAssist() {
			super("AimAssist", Category.COMBAT, "Gently pulls your aim to the nearest target while you hold attack");
		}

		@Override
		public void onTick() {
			if (!mc.options.attackKey.isPressed() || mc.currentScreen != null) return;
			LivingEntity t = Util.nearest(range.d(), e -> Util.isTarget(e, players.on(), mobs.on(), false) && mc.player.canSee(e));
			if (t != null) HumanLook.lookAt(Util.aimPoint(t), speed.f());
		}
	}

	public static final class BowAimbot extends Module {
		private final BoolSetting players = bool("Players", true);
		private final BoolSetting mobs = bool("Mobs", true);
		private final NumberSetting speed = num("Look Speed", 18, 4, 40, 1);

		public BowAimbot() {
			super("BowAimbot", Category.COMBAT, "Aims your bow at the nearest target with lead and drop compensation");
		}

		@Override
		public void onTick() {
			if (!mc.player.isUsingItem() || !(mc.player.getActiveItem().getItem() instanceof BowItem)) return;
			LivingEntity t = Util.nearest(60, e -> Util.isTarget(e, players.on(), mobs.on(), false) && mc.player.canSee(e));
			if (t == null) return;
			double dist = mc.player.distanceTo(t);
			Vec3d vel = t.getPos().subtract(new Vec3d(t.prevX, t.prevY, t.prevZ));
			Vec3d aim = Util.aimPoint(t).add(vel.multiply(dist / 2.6)).add(0, dist * dist * 0.0032, 0);
			HumanLook.lookAt(aim, speed.f());
		}
	}

	public static final class AutoTotem extends Module {
		private final NumberSetting health = num("Health", 10, 1, 20, 1);
		private int cooldown;

		public AutoTotem() {
			super("AutoTotem", Category.COMBAT, "Keeps a Totem of Undying in your off-hand");
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0 || mc.currentScreen != null) return;
			if (mc.player.getOffHandStack().isOf(Items.TOTEM_OF_UNDYING)) return;
			if (mc.player.getHealth() > health.d() && !mc.player.getOffHandStack().isEmpty()) return;
			int slot = Util.inventory(s -> s.isOf(Items.TOTEM_OF_UNDYING));
			if (slot < 0) return;
			int screenSlot = slot < 9 ? 36 + slot : slot;
			mc.interactionManager.clickSlot(mc.player.playerScreenHandler.syncId, screenSlot, 40, SlotActionType.SWAP, mc.player);
			cooldown = 6;
		}
	}

	public static final class AutoArmor extends Module {
		private int cooldown;

		public AutoArmor() {
			super("AutoArmor", Category.COMBAT, "Equips the best armor pieces found in your inventory");
		}

		private static int value(ItemStack s) {
			return s.getItem() instanceof ArmorItem a ? a.getProtection() * 100 + (int) (ToolUtil.durability(s) * 50) : -1;
		}

		@Override
		public void onTick() {
			if (cooldown-- > 0 || mc.currentScreen != null) return;
			for (int i = 9; i < 36; i++) {
				ItemStack s = mc.player.getInventory().getStack(i);
				if (!(s.getItem() instanceof ArmorItem a)) continue;
				int armorSlot = switch (a.getType()) {
					case HELMET -> 5;
					case CHESTPLATE -> 6;
					case LEGGINGS -> 7;
					default -> 8;
				};
				ItemStack worn = mc.player.playerScreenHandler.getSlot(armorSlot).getStack();
				if (value(s) <= value(worn)) continue;
				int sid = mc.player.playerScreenHandler.syncId;
				mc.interactionManager.clickSlot(sid, i, 0, SlotActionType.PICKUP, mc.player);
				mc.interactionManager.clickSlot(sid, armorSlot, 0, SlotActionType.PICKUP, mc.player);
				mc.interactionManager.clickSlot(sid, i, 0, SlotActionType.PICKUP, mc.player);
				cooldown = 8;
				return;
			}
		}
	}

	public static final class AutoWeapon extends Module {
		public AutoWeapon() {
			super("AutoWeapon", Category.COMBAT, "Switches to your best weapon when you look at an enemy");
		}

		@Override
		public void onTick() {
			Entity e = crosshairEntity();
			if (e instanceof LivingEntity && mc.options.attackKey.isPressed()) ToolUtil.equipWeapon(false);
		}
	}

	public static final class AutoShield extends Module {
		private boolean pressed;

		public AutoShield() {
			super("AutoShield", Category.COMBAT, "Raises your shield when a hostile mob or player is close");
		}

		@Override
		public void onTick() {
			boolean has = mc.player.getOffHandStack().isOf(Items.SHIELD) || mc.player.getMainHandStack().isOf(Items.SHIELD);
			boolean danger = Util.nearest(4.5, e -> Util.isHostile(e) || (e instanceof PlayerEntity && !Util.isFriend(e))) != null;
			boolean want = has && danger && !mc.options.attackKey.isPressed();
			if (want) mc.options.useKey.setPressed(true);
			else if (pressed) mc.options.useKey.setPressed(false);
			pressed = want;
		}

		@Override
		protected void onDisable() {
			if (pressed) mc.options.useKey.setPressed(false);
			pressed = false;
		}
	}

	public static final class AutoPotion extends Module {
		private final NumberSetting health = num("Health", 8, 1, 19, 1);
		private int cooldown;
		private int prev = -1;
		private int use;

		public AutoPotion() {
			super("AutoPotion", Category.COMBAT, "Drinks a healing potion from the hotbar when your health is low");
		}

		private static boolean healing(ItemStack s) {
			if (!s.isOf(Items.POTION)) return false;
			PotionContentsComponent c = s.get(DataComponentTypes.POTION_CONTENTS);
			return c != null && c.potion().map(p -> p.matches(Potions.HEALING) || p.matches(Potions.STRONG_HEALING)).orElse(false);
		}

		@Override
		public void onTick() {
			if (use > 0) {
				use--;
				mc.options.useKey.setPressed(true);
				if (use == 0) {
					mc.options.useKey.setPressed(false);
					if (prev >= 0) Util.select(prev);
					prev = -1;
				}
				return;
			}
			if (cooldown-- > 0 || mc.player.getHealth() > health.d()) return;
			int slot = Util.hotbar(AutoPotion::healing);
			if (slot < 0) return;
			prev = mc.player.getInventory().selectedSlot;
			Util.select(slot);
			use = 34;
			cooldown = 80;
		}
	}

	public static final class AutoGapple extends Module {
		private final NumberSetting health = num("Health", 10, 1, 19, 1);
		private int prev = -1;
		private int eat;
		private int cooldown;

		public AutoGapple() {
			super("AutoGapple", Category.COMBAT, "Eats a golden apple when your health drops below the threshold");
		}

		@Override
		public void onTick() {
			if (eat > 0) {
				eat--;
				mc.options.useKey.setPressed(true);
				if (eat == 0) {
					mc.options.useKey.setPressed(false);
					if (prev >= 0) Util.select(prev);
					prev = -1;
				}
				return;
			}
			if (cooldown-- > 0 || mc.player.getHealth() > health.d()) return;
			int slot = Util.hotbar(s -> s.isOf(Items.GOLDEN_APPLE) || s.isOf(Items.ENCHANTED_GOLDEN_APPLE));
			if (slot < 0) return;
			prev = mc.player.getInventory().selectedSlot;
			Util.select(slot);
			eat = 36;
			cooldown = 120;
		}
	}

	public static final class Velocity extends Module {
		private final NumberSetting chance = num("Chance", 100, 0, 100, 5);
		private final Random rnd = new Random();

		public Velocity() {
			super("Velocity", Category.COMBAT, "Ignores knockback from hits and explosions");
		}

		/** Called by the network mixin. */
		public boolean cancelled() {
			return rnd.nextInt(100) < chance.i();
		}
	}

	public static final class FastBow extends Module {
		private final NumberSetting ticks = num("Delay", 3, 1, 20, 1);

		public FastBow() {
			super("FastBow", Category.COMBAT, "Releases the bow after a short draw time");
		}

		@Override
		public void onTick() {
			if (mc.player.isUsingItem() && mc.player.getActiveItem().getItem() instanceof BowItem && mc.player.getItemUseTime() >= ticks.i()) {
				mc.interactionManager.stopUsingItem(mc.player);
			}
		}
	}

	public static final class TargetStrafe extends Module {
		private final NumberSetting dist = num("Range", 3.0, 1.5, 6, 0.1);
		private final NumberSetting speed = num("Speed", 0.22, 0.1, 0.5, 0.01);
		private boolean left = true;
		private int flip;

		public TargetStrafe() {
			super("TargetStrafe", Category.COMBAT, "Circles around the nearest player while you fight");
		}

		@Override
		public void onTick() {
			LivingEntity t = Util.nearest(6, e -> e instanceof PlayerEntity && Util.isTarget(e, true, false, false));
			if (t == null || !mc.options.attackKey.isPressed()) return;
			if (++flip > 50) {
				flip = 0;
				left = !left;
			}
			double dx = mc.player.getX() - t.getX(), dz = mc.player.getZ() - t.getZ();
			double len = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
			double tx = (left ? -dz : dz) / len, tz = (left ? dx : -dx) / len;
			double push = (len - dist.d()) * -0.25;
			Vec3d v = mc.player.getVelocity();
			mc.player.setVelocity(tx * speed.d() + dx / len * push * 0.3, v.y, tz * speed.d() + dz / len * push * 0.3);
		}
	}

	public static final class AutoLog extends Module {
		private final NumberSetting health = num("Health", 5, 1, 19, 1);

		public AutoLog() {
			super("AutoLog", Category.COMBAT, "Disconnects from the server when health gets critically low");
		}

		@Override
		public void onTick() {
			if (mc.player.getHealth() <= health.d() && mc.getNetworkHandler() != null) {
				mc.getNetworkHandler().getConnection().disconnect(Text.literal("[Nexus AutoLog] health " + (int) mc.player.getHealth()));
				setEnabled(false);
			}
		}
	}

	public static final class AutoRespawn extends Module {
		private int wait;

		public AutoRespawn() {
			super("AutoRespawn", Category.COMBAT, "Respawns automatically after dying");
		}

		@Override
		public void onTick() {
			if (mc.currentScreen instanceof DeathScreen && ++wait > 20) {
				mc.player.requestRespawn();
				wait = 0;
			}
		}
	}

	public static final class AntiBot extends Module {
		public AntiBot() {
			super("AntiBot", Category.COMBAT, "Ignores fake players that are not in the server's tab list");
		}

		public static boolean isBot(Entity e) {
			return e instanceof PlayerEntity p && mc.getNetworkHandler() != null && mc.getNetworkHandler().getPlayerListEntry(p.getUuid()) == null;
		}
	}

	public static final class WTap extends Module {
		public WTap() {
			super("WTap", Category.COMBAT, "Resets sprint after every hit for extra knockback");
		}

		@Override
		public void onTick() {
			if (mc.player.getAttackCooldownProgress(0f) < 0.05f && mc.player.isSprinting() && crosshairEntity() != null) mc.player.setSprinting(false);
		}
	}

	public static final class ShieldBreaker extends Module {
		public ShieldBreaker() {
			super("ShieldBreaker", Category.COMBAT, "Switches to an axe when the player you attack is blocking with a shield");
		}

		@Override
		public void onTick() {
			Entity e = crosshairEntity();
			if (e instanceof PlayerEntity p && p.isBlocking()) {
				int slot = Util.hotbar(s -> s.getItem() instanceof AxeItem);
				if (slot >= 0) Util.select(slot);
			}
		}
	}

	public static final class AutoDefend extends Module {
		private final CombatGuard guard = new CombatGuard();

		public AutoDefend() {
			super("AutoDefend", Category.COMBAT, "Fights back automatically (best weapon, smooth aim) when something attacks you");
		}

		@Override
		public void onTick() {
			Controls.begin();
			boolean fighting = guard.tick();
			if (fighting) Controls.apply();
			else Controls.release();
		}

		@Override
		protected void onDisable() {
			guard.reset();
			Controls.release();
		}
	}

	static float wrap(float v) {
		return MathHelper.wrapDegrees(v);
	}
}
