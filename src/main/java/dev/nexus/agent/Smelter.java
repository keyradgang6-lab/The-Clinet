package dev.nexus.agent;

import dev.nexus.util.Util;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.FurnaceScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Smelts raw ores in a furnace (placed from the inventory when none is nearby). */
public final class Smelter {
	public enum Status { WORKING, DONE, FAILED }

	public String error = "";
	private int phase;
	private int wait;
	private int tries;
	private int idleChecks;
	private int total;
	private BlockPos furnace;

	public void start() {
		phase = 0;
		wait = 0;
		tries = 0;
		idleChecks = 0;
		error = "";
		furnace = null;
		total = 0;
	}

	private Status fail(String why) {
		error = why;
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		if (p != null && p.currentScreenHandler instanceof FurnaceScreenHandler) p.closeHandledScreen();
		return Status.FAILED;
	}

	private static boolean raw(ItemStack s) {
		return s.isOf(Items.RAW_IRON) || s.isOf(Items.RAW_COPPER) || s.isOf(Items.RAW_GOLD);
	}

	public Status tick() {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		if (wait > 0) {
			wait--;
			return Status.WORKING;
		}
		switch (phase) {
			case 0 -> {
				if (Util.inventory(Smelter::raw) < 0) return fail("nothing to smelt");
				for (BlockPos q : BlockPos.iterate(p.getBlockPos().add(-4, -3, -4), p.getBlockPos().add(4, 3, 4))) {
					if (mc.world.getBlockState(q).isOf(Blocks.FURNACE)) {
						furnace = q.toImmutable();
						break;
					}
				}
				if (furnace == null) {
					BlockPos placed = Crafter.placeNear(Items.FURNACE);
					if (placed == null) {
						if (Util.inventory(s -> s.isOf(Items.FURNACE)) < 0) return fail("no furnace available");
						wait = 5;
						if (++tries > 12) return fail("no place for the furnace");
						break;
					}
					furnace = placed;
					wait = 8;
				}
				phase = 1;
				tries = 0;
			}
			case 1 -> {
				if (p.currentScreenHandler instanceof FurnaceScreenHandler) {
					phase = 2;
					wait = 3;
					break;
				}
				if (++tries > 6) return fail("could not open the furnace");
				mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, new BlockHitResult(Vec3d.ofCenter(furnace), Direction.UP, furnace, false));
				p.swingHand(Hand.MAIN_HAND);
				wait = 6;
			}
			case 2 -> {
				FurnaceScreenHandler h = (FurnaceScreenHandler) p.currentScreenHandler;
				total = Util.count(Smelter::raw);
				// fuel first (coal / charcoal, then anything burnable that is not smeltable)
				Slot fuel = findInvSlot(h, s -> s.isOf(Items.COAL) || s.isOf(Items.CHARCOAL));
				if (fuel == null) fuel = findInvSlot(h, s -> !raw(s) && AbstractFurnaceBlockEntity.canUseAsFuel(s) && !s.isOf(Items.CRAFTING_TABLE));
				if (fuel == null) return fail("no fuel for the furnace");
				mc.interactionManager.clickSlot(h.syncId, fuel.id, 0, SlotActionType.QUICK_MOVE, p);
				Slot raw = findInvSlot(h, Smelter::raw);
				if (raw != null) mc.interactionManager.clickSlot(h.syncId, raw.id, 0, SlotActionType.QUICK_MOVE, p);
				phase = 3;
				wait = 20;
			}
			case 3 -> {
				if (!(p.currentScreenHandler instanceof FurnaceScreenHandler h)) return fail("furnace closed");
				if (!h.getSlot(2).getStack().isEmpty()) {
					mc.interactionManager.clickSlot(h.syncId, 2, 0, SlotActionType.QUICK_MOVE, p);
					idleChecks = 0;
				}
				if (h.getSlot(0).getStack().isEmpty() && h.getSlot(2).getStack().isEmpty()) {
					// more raw items left in the inventory? load them too
					Slot raw = findInvSlot(h, Smelter::raw);
					if (raw != null) {
						mc.interactionManager.clickSlot(h.syncId, raw.id, 0, SlotActionType.QUICK_MOVE, p);
					} else {
						p.closeHandledScreen();
						return Status.DONE;
					}
				}
				if (h.getSlot(1).getStack().isEmpty() && !h.getSlot(0).getStack().isEmpty() && !h.isBurning()) {
					Slot fuel = findInvSlot(h, s -> s.isOf(Items.COAL) || s.isOf(Items.CHARCOAL) || (!raw(s) && AbstractFurnaceBlockEntity.canUseAsFuel(s)));
					if (fuel == null) return fail("furnace ran out of fuel");
					mc.interactionManager.clickSlot(h.syncId, fuel.id, 0, SlotActionType.QUICK_MOVE, p);
				}
				if (++idleChecks > 90 * (Math.max(total, 1) + 2)) return fail("smelting timed out");
				wait = 20;
			}
			default -> {
				return Status.DONE;
			}
		}
		return Status.WORKING;
	}

	private static Slot findInvSlot(FurnaceScreenHandler h, java.util.function.Predicate<ItemStack> pred) {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		for (Slot s : h.slots) {
			if (s.inventory == p.getInventory() && !s.getStack().isEmpty() && pred.test(s.getStack())) return s;
		}
		return null;
	}
}
