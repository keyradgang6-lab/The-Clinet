package dev.nexus.mixin;

import dev.nexus.NexusClient;
import dev.nexus.module.impl.CombatModules;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public abstract class ClientPlayNetworkHandlerMixin {
	/** Velocity module: ignore knockback packets that target the local player. */
	@Inject(method = "onEntityVelocityUpdate", at = @At("HEAD"), cancellable = true)
	private void nexus$velocity(EntityVelocityUpdateS2CPacket packet, CallbackInfo ci) {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.player != null && packet.getEntityId() == mc.player.getId() && NexusClient.modules.isOn(CombatModules.Velocity.class)) {
			CombatModules.Velocity v = NexusClient.modules.get(CombatModules.Velocity.class);
			if (v.cancelled()) ci.cancel();
		}
	}
}
