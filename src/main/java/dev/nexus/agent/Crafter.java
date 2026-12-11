package dev.nexus.agent;

import dev.nexus.util.Util;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.recipe.CraftingRecipe;
import net.minecraft.recipe.Ingredient;
import net.minecraft.recipe.RecipeEntry;
import net.minecraft.recipe.RecipeType;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Crafts items through the server-side recipe request (like clicking a recipe in the recipe book) and
 * takes the result with a shift-click. 3x3 recipes use a crafting table that is found nearby, or placed
 * from the inventory.
 */
public final class Crafter {
	public enum Status { WORKING, DONE, FAILED }

	public String error = "";

	private Item item;
	private int times;
	private int done;
	private int phase;
	private int wait;
	private int openTries;
	private int countBefore;
	private BlockPos tablePos;
	private RecipeEntry<CraftingRecipe> entry;

	public void start(Item item, int times) {
		this.item = item;
		this.times = Math.max(1, times);
		this.done = 0;
		this.phase = 0;
		this.wait = 0;
		this.openTries = 0;
		this.error = "";
		this.entry = null;
		this.tablePos = null;
	}

	private Status fail(String why) {
		error = why;
		closeIfTable();
		return Status.FAILED;
	}

	private void closeIfTable() {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		if (p != null && p.currentScreenHandler instanceof CraftingScreenHandler) p.closeHandledScreen();
	}

	public Status tick() {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		ClientPlayerInteractionManager im = mc.interactionManager;
		if (wait > 0) {
			wait--;
			return Status.WORKING;
		}
		switch (phase) {
			case 0 -> {
				entry = find(item);
				if (entry == null) return fail("missing ingredients or recipe for " + item);
				if (entry.value().fits(2, 2) || p.currentScreenHandler instanceof CraftingScreenHandler) {
					phase = 4;
				} else {
					tablePos = findTable(p);
					phase = tablePos != null ? 1 : 2;
				}
			}
			case 1 -> {
				if (p.currentScreenHandler instanceof CraftingScreenHandler) {
					phase = 4;
					wait = 2;
					break;
				}
				if (++openTries > 6) return fail("could not open the crafting table");
				BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(tablePos), Direction.UP, tablePos, false);
				im.interactBlock(p, Hand.MAIN_HAND, hit);
				p.swingHand(Hand.MAIN_HAND);
				wait = 6;
			}
			case 2 -> {
				BlockPos placed = placeNear(Items.CRAFTING_TABLE);
				if (placed == null) {
					if (Util.inventory(s -> s.isOf(Items.CRAFTING_TABLE)) < 0) return fail("no crafting table in inventory");
					wait = 5; // item swap in progress
					if (++openTries > 12) return fail("no place to put a crafting table");
					break;
				}
				tablePos = placed;
				phase = 1;
				wait = 8;
			}
			case 4 -> {
				ScreenHandler h = p.currentScreenHandler;
				countBefore = Util.count(s -> s.isOf(item));
				im.clickRecipe(h.syncId, entry, false);
				wait = 4;
				phase = 5;
			}
			case 5 -> {
				ScreenHandler h = p.currentScreenHandler;
				im.clickSlot(h.syncId, 0, 0, SlotActionType.QUICK_MOVE, p);
				wait = 4;
				phase = 6;
			}
			case 6 -> {
				int now = Util.count(s -> s.isOf(item));
				if (now <= countBefore) return fail("server did not craft " + item + " (recipe locked or ingredients missing)");
				done++;
				if (done < times && find(item) != null) {
					phase = 4;
				} else {
					closeIfTable();
					return Status.DONE;
				}
			}
			default -> {
				return Status.DONE;
			}
		}
		return Status.WORKING;
	}

	// ----------------------------------------------------------------- helpers
	public static RecipeEntry<CraftingRecipe> find(Item result) {
		MinecraftClient mc = MinecraftClient.getInstance();
		RecipeEntry<CraftingRecipe> fallback = null;
		for (RecipeEntry<CraftingRecipe> e : mc.world.getRecipeManager().listAllOfType(RecipeType.CRAFTING)) {
			if (!e.value().getResult(mc.world.getRegistryManager()).isOf(result)) continue;
			if (canMake(e.value())) return e;
		}
		return fallback;
	}

	public static boolean canMake(CraftingRecipe r) {
		var inv = MinecraftClient.getInstance().player.getInventory();
		int[] counts = new int[36];
		for (int i = 0; i < 36; i++) counts[i] = inv.getStack(i).getCount();
		for (Ingredient ing : r.getIngredients()) {
			if (ing.isEmpty()) continue;
			boolean ok = false;
			for (int i = 0; i < 36; i++) {
				if (counts[i] > 0 && ing.test(inv.getStack(i))) {
					counts[i]--;
					ok = true;
					break;
				}
			}
			if (!ok) return false;
		}
		return true;
	}

	public static BlockPos findTable(ClientPlayerEntity p) {
		BlockPos base = p.getBlockPos();
		BlockPos best = null;
		double bd = 16.0;
		for (BlockPos q : BlockPos.iterate(base.add(-4, -3, -4), base.add(4, 3, 4))) {
			if (MinecraftClient.getInstance().world.getBlockState(q).isOf(Blocks.CRAFTING_TABLE)) {
				double d = p.squaredDistanceTo(Vec3d.ofCenter(q));
				if (d < bd) {
					bd = d;
					best = q.toImmutable();
				}
			}
		}
		return best;
	}

	/** Places the item (a block item) on the ground next to the player. Returns the new block position or null. */
	public static BlockPos placeNear(Item block) {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		int slot = Util.inventory(s -> s.isOf(block));
		if (slot < 0) return null;
		if (slot >= 9 || p.getInventory().selectedSlot != slot) {
			ToolUtil.equip(new ToolUtil.Choice(slot, ToolUtil.Pick.OK));
			return null; // wait a few ticks for the swap
		}
		BlockPos feet = p.getBlockPos();
		for (int r = 1; r <= 2; r++) {
			for (Direction d : new Direction[] {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
				BlockPos spot = feet.offset(d, r);
				BlockPos floor = spot.down();
				BlockState fs = mc.world.getBlockState(floor);
				if (!mc.world.getBlockState(spot).isReplaceable() || !mc.world.getBlockState(spot.up()).isAir()) continue;
				if (!fs.isSideSolidFullSquare(mc.world, floor, Direction.UP)) continue;
				BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(floor).add(0, 0.5, 0), Direction.UP, floor, false);
				mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
				p.swingHand(Hand.MAIN_HAND);
				return spot;
			}
		}
		return null;
	}

	public static boolean isBlock(BlockPos p, Block b) {
		return MinecraftClient.getInstance().world.getBlockState(p).isOf(b);
	}
}
