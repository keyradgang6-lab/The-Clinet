package dev.nexus.util;

import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.FallingBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import java.util.function.Predicate;

/** Reusable player actions (attack, place, use) shared by many modules. */
public final class Actions {
	private Actions() {
	}

	private static MinecraftClient mc() {
		return MinecraftClient.getInstance();
	}

	public static void attack(Entity e) {
		MinecraftClient mc = mc();
		mc.interactionManager.attackEntity(mc.player, e);
		mc.player.swingHand(Hand.MAIN_HAND);
	}

	public static void useItem() {
		MinecraftClient mc = mc();
		mc.interactionManager.interactItem(mc.player, Hand.MAIN_HAND);
		mc.player.swingHand(Hand.MAIN_HAND);
	}

	public static void setRotation(float yaw, float pitch) {
		ClientPlayerEntity p = mc().player;
		p.setYaw(yaw);
		p.setPitch(Math.max(-90f, Math.min(90f, pitch)));
	}

	public static boolean isPlaceable(ItemStack s) {
		if (s.isEmpty() || !(s.getItem() instanceof BlockItem bi)) return false;
		Block b = bi.getBlock();
		return !(b instanceof FallingBlock) && !(b instanceof BlockEntityProvider) && b.getDefaultState().isSolid();
	}

	/** Selects a hotbar slot holding a placeable full block; returns false if none. */
	public static boolean selectBlock() {
		int slot = Util.hotbar(Actions::isPlaceable);
		if (slot < 0) return false;
		Util.select(slot);
		return true;
	}

	public static boolean select(Predicate<ItemStack> p) {
		int slot = Util.hotbar(p);
		if (slot < 0) return false;
		Util.select(slot);
		return true;
	}

	/** Places the currently held block at {@code pos} against any solid neighbour. */
	public static boolean placeAt(BlockPos pos) {
		MinecraftClient mc = mc();
		BlockState here = mc.world.getBlockState(pos);
		if (!here.isReplaceable()) return false;
		for (Direction d : Direction.values()) {
			BlockPos n = pos.offset(d);
			if (mc.world.getBlockState(n).isReplaceable()) continue;
			Direction face = d.getOpposite();
			Vec3d hitVec = Vec3d.ofCenter(n).add(face.getOffsetX() * 0.5, face.getOffsetY() * 0.5, face.getOffsetZ() * 0.5);
			if (mc.player.getEyePos().squaredDistanceTo(hitVec) > 36) continue;
			ActionResult r = mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, new BlockHitResult(hitVec, face, n, false));
			if (r.isAccepted()) {
				mc.player.swingHand(Hand.MAIN_HAND);
				return true;
			}
		}
		return false;
	}

	/** Right-click a block (open chest, bed, bone meal, ...). */
	public static boolean interact(BlockPos pos) {
		MinecraftClient mc = mc();
		BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
		ActionResult r = mc.interactionManager.interactBlock(mc.player, Hand.MAIN_HAND, hit);
		if (r.isAccepted()) mc.player.swingHand(Hand.MAIN_HAND);
		return r.isAccepted();
	}

	public static void forEachBlock(int radius, java.util.function.Consumer<BlockPos> action) {
		BlockPos c = mc().player.getBlockPos();
		for (BlockPos p : BlockPos.iterate(c.add(-radius, -radius, -radius), c.add(radius, radius, radius))) action.accept(p.toImmutable());
	}
}
