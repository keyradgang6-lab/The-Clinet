package dev.nexus.mixin;

import dev.nexus.agent.BlockBreaker;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {
	/**
	 * Vanilla calls handleBlockBreaking(false) every tick when the attack key is not held, which cancels
	 * any breaking progress. While the AutoMiner / agent controls breaking we skip that call.
	 */
	@Inject(method = "handleBlockBreaking", at = @At("HEAD"), cancellable = true)
	private void nexus$keepBreaking(boolean breaking, CallbackInfo ci) {
		if (BlockBreaker.isControlling()) ci.cancel();
	}
}
