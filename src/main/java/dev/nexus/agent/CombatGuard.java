package dev.nexus.agent;

import dev.nexus.util.Util;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;

import java.util.Random;

/**
 * Self defence for the autonomous agent: when the player gets hurt by another player or a mob, the
 * agent equips its best weapon from the hotbar / inventory, turns smoothly to the attacker, closes in and
 * fights back with human-like timing (full attack cooldown, small random delays, light strafing).
 */
public final class CombatGuard {
	private final Random rnd = new Random();
	private float lastHealth = -1;
	private LivingEntity target;
	private long lastHurtTick;
	private int strafeTicks;
	private boolean strafeLeft;
	private int hitDelay;
	public String lastEvent = "";

	public LivingEntity target() {
		return target;
	}

	public void reset() {
		target = null;
		lastHealth = -1;
	}

	/** @return true while fighting (movement + view are controlled by the guard) */
	public boolean tick() {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		long now = mc.world.getTime();
		float health = p.getHealth();
		boolean hurt = lastHealth >= 0 && health < lastHealth - 0.01f;
		lastHealth = health;

		if (hurt) {
			LivingEntity attacker = findAttacker(p);
			if (attacker != null) {
				if (target != attacker) lastEvent = "Attacked by " + attacker.getName().getString() + " - fighting back";
				target = attacker;
				lastHurtTick = now;
			}
		}
		// hostile mobs that walk up to us are engaged as well
		if (target == null) {
			LivingEntity close = Util.nearest(3.6, e -> Util.isHostile(e));
			if (close != null && p.canSee(close)) {
				target = close;
				lastHurtTick = now;
				lastEvent = "Hostile " + close.getName().getString() + " too close - defending";
			}
		}
		if (target == null) return false;
		if (!target.isAlive() || target.isRemoved() || p.squaredDistanceTo(target) > 16 * 16 || (now - lastHurtTick > 200 && p.squaredDistanceTo(target) > 36)) {
			target = null;
			return false;
		}

		BlockBreaker.stop();
		ToolUtil.equipWeapon(true);
		HumanLook.lookAt(Util.aimPoint(target), 17f);

		double dist = p.distanceTo(target);
		if (dist > 2.6) {
			Controls.forward(true);
			Controls.sprint(dist > 4);
			if (p.horizontalCollision && p.isOnGround()) Controls.jump(true);
		} else if (dist < 1.4) {
			Controls.back(true);
		} else {
			if (--strafeTicks <= 0) {
				strafeTicks = 8 + rnd.nextInt(14);
				strafeLeft = rnd.nextBoolean();
			}
			if (strafeLeft) Controls.left(true);
			else Controls.right(true);
		}

		if (hitDelay > 0) hitDelay--;
		if (dist <= 3.0 && hitDelay <= 0 && p.getAttackCooldownProgress(0.5f) >= 0.94f) {
			HitResult hr = mc.crosshairTarget;
			boolean onTarget = hr instanceof EntityHitResult ehr && ehr.getEntity() == target;
			float[] want = Util.rotationsTo(Util.eye(), Util.aimPoint(target));
			float yawErr = Math.abs(net.minecraft.util.math.MathHelper.wrapDegrees(want[0] - p.getYaw()));
			if (onTarget || yawErr < 9f) {
				mc.interactionManager.attackEntity(p, target);
				p.swingHand(Hand.MAIN_HAND);
				hitDelay = rnd.nextInt(3);
			}
		}
		return true;
	}

	private LivingEntity findAttacker(ClientPlayerEntity p) {
		DamageSource src = p.getRecentDamageSource();
		if (src != null && src.getAttacker() instanceof LivingEntity le && le != p && le.isAlive()) return le;
		LivingEntity player = Util.nearest(7, e -> e instanceof PlayerEntity && !Util.isFriend(e));
		if (player != null) return player;
		return Util.nearest(8, Util::isHostile);
	}
}
