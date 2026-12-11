package dev.nexus.agent;

import dev.nexus.util.Util;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.AttributeModifiersComponent;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.SlotActionType;

/**
 * Tool intelligence shared by AutoTool, AutoMiner and the autonomous agent:
 * picks the fastest suitable tool, refuses tools whose durability is nearly gone and can pull a better
 * tool from the main inventory into the hotbar.
 */
public final class ToolUtil {
	public enum Pick { OK, NO_TOOL, LOW }

	public record Choice(int slot, Pick pick) {
	}

	private static long lastSwapTick = -100;

	private ToolUtil() {
	}

	public static double durability(ItemStack s) {
		if (s.isEmpty() || !s.isDamageable()) return 1.0;
		return (double) (s.getMaxDamage() - s.getDamage()) / Math.max(1, s.getMaxDamage());
	}

	/** True when the item may still be used (not nearly broken). */
	public static boolean usable(ItemStack s, double minFraction) {
		if (s.isEmpty() || !s.isDamageable()) return true;
		return s.getMaxDamage() - s.getDamage() > 2 && durability(s) >= minFraction;
	}

	/**
	 * Chooses the slot (0-35) holding the best tool for the block.
	 * slot == -1 means "keep whatever is safe in hand" (block needs no tool).
	 */
	public static Choice choose(BlockState state, double minFraction, boolean useInventory) {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		PlayerInventory inv = p.getInventory();
		boolean needs = state.isToolRequired();
		int limit = useInventory ? 36 : 9;
		int best = -1;
		float bestSpeed = 1.0f;
		boolean worn = false;
		for (int i = 0; i < limit; i++) {
			ItemStack s = inv.getStack(i);
			if (s.isEmpty()) continue;
			boolean suitable = s.isSuitableFor(state);
			float speed = s.getMiningSpeedMultiplier(state);
			if (needs && !suitable) continue;
			if (speed <= 1.0f && !suitable) continue;
			if (!usable(s, minFraction)) {
				worn = true;
				continue;
			}
			float score = speed + (suitable ? 0.01f : 0f);
			if (best == -1 || score > bestSpeed) {
				best = i;
				bestSpeed = score;
			}
		}
		if (best >= 0) return new Choice(best, Pick.OK);
		if (needs) return new Choice(-1, worn ? Pick.LOW : Pick.NO_TOOL);
		return new Choice(-1, Pick.OK);
	}

	/** Makes the chosen tool the selected hotbar item. Returns false if a swap was throttled. */
	public static boolean equip(Choice c) {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		PlayerInventory inv = p.getInventory();
		if (c.slot() < 0) {
			// block needs no tool: do not hold a nearly broken tool
			ItemStack held = inv.getMainHandStack();
			if (held.isDamageable() && !usable(held, 0.10)) {
				int safe = Util.hotbar(s -> s.isEmpty() || !s.isDamageable());
				if (safe >= 0) Util.select(safe);
			}
			return true;
		}
		if (c.slot() < 9) {
			Util.select(c.slot());
			return true;
		}
		long now = MinecraftClient.getInstance().world.getTime();
		if (now - lastSwapTick < 4) return false;
		lastSwapTick = now;
		// pull the tool from the main inventory into the currently selected hotbar slot
		MinecraftClient.getInstance().interactionManager.clickSlot(p.playerScreenHandler.syncId, c.slot(), inv.selectedSlot, SlotActionType.SWAP, p);
		return true;
	}

	public static double attackDamage(ItemStack s) {
		if (s.isEmpty()) return 1.0;
		AttributeModifiersComponent comp = s.getOrDefault(DataComponentTypes.ATTRIBUTE_MODIFIERS, AttributeModifiersComponent.DEFAULT);
		double d = 0;
		for (AttributeModifiersComponent.Entry e : comp.modifiers()) {
			if (e.attribute().equals(EntityAttributes.GENERIC_ATTACK_DAMAGE)) d += e.modifier().value();
		}
		return d <= 0 ? 1.0 : d;
	}

	/** Best usable weapon in the hotbar (or whole inventory), -1 if only fists. */
	public static int bestWeapon(boolean useInventory) {
		PlayerInventory inv = MinecraftClient.getInstance().player.getInventory();
		int limit = useInventory ? 36 : 9;
		int best = -1;
		double bestD = 1.5;
		for (int i = 0; i < limit; i++) {
			ItemStack s = inv.getStack(i);
			if (s.isEmpty() || !usable(s, 0.04)) continue;
			double d = attackDamage(s);
			if (d > bestD) {
				bestD = d;
				best = i;
			}
		}
		return best;
	}

	public static void equipWeapon(boolean useInventory) {
		int w = bestWeapon(useInventory);
		if (w >= 0) equip(new Choice(w, Pick.OK));
	}
}
