package dev.nexus.util;

import dev.nexus.NexusClient;
import net.minecraft.block.Block;
import net.minecraft.client.MinecraftClient;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.Packet;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Small shared helpers for entities, inventory and packets. */
public final class Util {
	private Util() {
	}

	public static MinecraftClient mc() {
		return MinecraftClient.getInstance();
	}

	public static boolean inGame() {
		MinecraftClient mc = mc();
		return mc.player != null && mc.world != null;
	}

	// ---------------------------------------------------------------- entities
	public static boolean isHostile(Entity e) {
		return e instanceof Monster;
	}

	public static boolean isFriend(Entity e) {
		return e instanceof PlayerEntity p && dev.nexus.module.impl.MiscModules.Friends.isFriend(p.getName().getString());
	}

	public static boolean isTarget(Entity e, boolean players, boolean mobs, boolean animals) {
		MinecraftClient mc = mc();
		if (!(e instanceof LivingEntity le) || e == mc.player || !le.isAlive() || e == mc.getCameraEntity()) return false;
		if (e instanceof PlayerEntity) return players && !isFriend(e) && !((PlayerEntity) e).isSpectator()
			&& !(NexusClient.modules.isOn(dev.nexus.module.impl.CombatModules.AntiBot.class) && dev.nexus.module.impl.CombatModules.AntiBot.isBot(e));
		if (isHostile(e)) return mobs;
		if (e instanceof AnimalEntity) return animals;
		return false;
	}

	public static List<LivingEntity> livingAround(double range, Predicate<LivingEntity> filter) {
		List<LivingEntity> out = new ArrayList<>();
		MinecraftClient mc = mc();
		if (mc.world == null || mc.player == null) return out;
		double r2 = range * range;
		for (Entity e : mc.world.getEntities()) {
			if (e instanceof LivingEntity le && le != mc.player && mc.player.squaredDistanceTo(le) <= r2 && filter.test(le)) out.add(le);
		}
		out.sort((a, b) -> Double.compare(mc.player.squaredDistanceTo(a), mc.player.squaredDistanceTo(b)));
		return out;
	}

	public static LivingEntity nearest(double range, Predicate<LivingEntity> filter) {
		List<LivingEntity> l = livingAround(range, filter);
		return l.isEmpty() ? null : l.get(0);
	}

	public static Vec3d aimPoint(Entity e) {
		return new Vec3d(e.getX(), e.getY() + e.getHeight() * 0.62, e.getZ());
	}

	public static Vec3d eye() {
		return mc().player.getEyePos();
	}

	public static float[] rotationsTo(Vec3d from, Vec3d to) {
		double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
		double h = Math.sqrt(dx * dx + dz * dz);
		float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
		float pitch = (float) -Math.toDegrees(Math.atan2(dy, h));
		return new float[] {MathHelper.wrapDegrees(yaw), MathHelper.clamp(pitch, -90f, 90f)};
	}

	public static double speedBps() {
		PlayerEntity p = mc().player;
		if (p == null) return 0;
		double dx = p.getX() - p.prevX, dz = p.getZ() - p.prevZ;
		return Math.sqrt(dx * dx + dz * dz) * 20.0;
	}

	// --------------------------------------------------------------- inventory
	public static boolean isFood(ItemStack s) {
		return !s.isEmpty() && s.contains(DataComponentTypes.FOOD);
	}

	/** Returns the first hotbar slot (0-8) matching, or -1. */
	public static int hotbar(Predicate<ItemStack> p) {
		var inv = mc().player.getInventory();
		for (int i = 0; i < 9; i++) if (p.test(inv.getStack(i))) return i;
		return -1;
	}

	/** Returns the first slot 0-35 (hotbar first) matching, or -1. */
	public static int inventory(Predicate<ItemStack> p) {
		var inv = mc().player.getInventory();
		for (int i = 0; i < 36; i++) if (p.test(inv.getStack(i))) return i;
		return -1;
	}

	public static int count(Predicate<ItemStack> p) {
		var inv = mc().player.getInventory();
		int n = 0;
		for (int i = 0; i < 36; i++) {
			ItemStack s = inv.getStack(i);
			if (p.test(s)) n += s.getCount();
		}
		return n;
	}

	public static void select(int hotbarSlot) {
		if (hotbarSlot >= 0 && hotbarSlot < 9) mc().player.getInventory().selectedSlot = hotbarSlot;
	}

	public static void send(Packet<?> packet) {
		var h = mc().getNetworkHandler();
		if (h != null) h.sendPacket(packet);
	}

	public static String blockId(Block b) {
		return Registries.BLOCK.getId(b).getPath();
	}
}
