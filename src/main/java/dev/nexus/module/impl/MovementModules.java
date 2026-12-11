package dev.nexus.module.impl;

import dev.nexus.mixin.LivingEntityAccessor;
import dev.nexus.module.Category;
import dev.nexus.module.Module;
import dev.nexus.setting.BoolSetting;
import dev.nexus.setting.ModeSetting;
import dev.nexus.setting.NumberSetting;
import net.minecraft.block.Blocks;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.vehicle.BoatEntity;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

import java.util.List;

/** Movement modules. */
public final class MovementModules {
	private MovementModules() {
	}

	public static List<Module> all() {
		return List.of(new AutoSprint(), new AutoWalk(), new AutoJump(), new BunnyHop(), new Speed(), new Flight(), new CreativeFlight(),
			new Glide(), new Jetpack(), new Jesus(), new Spider(), new Step(), new HighJump(), new LongJump(), new AirJump(), new NoFall(),
			new FastLadder(), new SafeWalk(), new Sneak(), new Parkour(), new ElytraFly(), new FastFall(), new AntiVoid(), new NoClip(),
			new Strafe(), new WaterSpeed(), new NoJumpDelay(), new BoatFly(), new AutoSwim(), new Dash());
	}

	private static final net.minecraft.client.MinecraftClient MC = net.minecraft.client.MinecraftClient.getInstance();

	static boolean moving() {
		return MC.player.input.movementForward != 0 || MC.player.input.movementSideways != 0;
	}

	/** Sets the horizontal velocity (blocks / tick) along the current input direction. */
	static void setSpeed(double speed) {
		float f = MC.player.input.movementForward;
		float s = MC.player.input.movementSideways;
		if (f == 0 && s == 0) return;
		double yaw = Math.toRadians(MC.player.getYaw());
		double dx = -Math.sin(yaw) * f + Math.cos(yaw) * s;
		double dz = Math.cos(yaw) * f + Math.sin(yaw) * s;
		double len = Math.max(1.0, Math.sqrt(dx * dx + dz * dz));
		Vec3d v = MC.player.getVelocity();
		MC.player.setVelocity(dx / len * speed, v.y, dz / len * speed);
	}

	static double horizontalSpeed() {
		Vec3d v = MC.player.getVelocity();
		return Math.sqrt(v.x * v.x + v.z * v.z);
	}

	static void release(KeyBinding k) {
		if (MC.currentScreen == null) KeyBinding.updatePressedStates();
		else k.setPressed(false);
	}

	/** True when there is no solid ground slightly ahead of the player. */
	static boolean edgeAhead(double lookAhead) {
		Vec3d v = MC.player.getVelocity();
		Box box = MC.player.getBoundingBox().offset(v.x * lookAhead * 10, -0.6, v.z * lookAhead * 10);
		return !MC.world.getBlockCollisions(MC.player, box).iterator().hasNext();
	}

	// ------------------------------------------------------------------------------------------------
	public static final class AutoSprint extends Module {
		public AutoSprint() {
			super("AutoSprint", Category.MOVEMENT, "Sprints whenever you walk forward");
		}

		@Override
		public void onTick() {
			if (mc.player.input.movementForward > 0 && !mc.player.isSneaking() && !mc.player.horizontalCollision
				&& mc.player.getHungerManager().getFoodLevel() > 6) mc.player.setSprinting(true);
		}
	}

	public static final class AutoWalk extends Module {
		public AutoWalk() {
			super("AutoWalk", Category.MOVEMENT, "Holds the forward key for you");
		}

		@Override
		public void onTick() {
			mc.options.forwardKey.setPressed(true);
		}

		@Override
		protected void onDisable() {
			release(mc.options.forwardKey);
		}
	}

	public static final class AutoJump extends Module {
		public AutoJump() {
			super("AutoJump", Category.MOVEMENT, "Jumps automatically when you walk into a block");
		}

		@Override
		public void onTick() {
			if (mc.player.isOnGround() && mc.player.horizontalCollision && moving()) mc.player.jump();
		}
	}

	public static final class BunnyHop extends Module {
		public BunnyHop() {
			super("BunnyHop", Category.MOVEMENT, "Jumps continuously while you move");
		}

		@Override
		public void onTick() {
			if (mc.player.isOnGround() && moving() && !mc.player.isSneaking()) mc.player.jump();
		}
	}

	public static final class Speed extends Module {
		private final NumberSetting speed = num("Speed", 0.28, 0.1, 1.0, 0.01);
		private final ModeSetting mode = mode("Mode", "Ground", "Ground", "Always");

		public Speed() {
			super("Speed", Category.MOVEMENT, "Moves faster than normal walking speed");
		}

		@Override
		public void onTick() {
			if (!moving() || mc.player.isSneaking()) return;
			if (mode.is("Always") || mc.player.isOnGround()) setSpeed(speed.d());
		}
	}

	public static final class Flight extends Module {
		private final NumberSetting speed = num("Speed", 0.5, 0.1, 3.0, 0.05);
		private final NumberSetting vspeed = num("Height", 0.4, 0.1, 2.0, 0.05);

		public Flight() {
			super("Flight", Category.MOVEMENT, "Fly freely: Space = up, Shift = down");
		}

		@Override
		public void onTick() {
			mc.player.setOnGround(false);
			double y = mc.options.jumpKey.isPressed() ? vspeed.d() : mc.options.sneakKey.isPressed() ? -vspeed.d() : 0;
			Vec3d v = mc.player.getVelocity();
			mc.player.setVelocity(0, y, 0);
			if (moving()) setSpeed(speed.d());
			else mc.player.setVelocity(0, y, 0);
			mc.player.fallDistance = 0;
		}
	}

	public static final class CreativeFlight extends Module {
		private final NumberSetting speed = num("Speed", 1.0, 0.5, 5.0, 0.1);

		public CreativeFlight() {
			super("CreativeFlight", Category.MOVEMENT, "Enables the vanilla creative flight (double-tap jump)");
		}

		@Override
		public void onTick() {
			mc.player.getAbilities().allowFlying = true;
			mc.player.getAbilities().setFlySpeed(0.05f * speed.f());
		}

		@Override
		protected void onDisable() {
			if (mc.player != null && !mc.player.isCreative() && !mc.player.isSpectator()) {
				mc.player.getAbilities().allowFlying = false;
				mc.player.getAbilities().flying = false;
				mc.player.getAbilities().setFlySpeed(0.05f);
			}
		}
	}

	public static final class Glide extends Module {
		private final NumberSetting fall = num("Speed", 0.08, 0.01, 0.5, 0.01);

		public Glide() {
			super("Glide", Category.MOVEMENT, "Falls slowly like a feather");
		}

		@Override
		public void onTick() {
			Vec3d v = mc.player.getVelocity();
			if (!mc.player.isOnGround() && v.y < -fall.d() && !mc.player.isTouchingWater()) mc.player.setVelocity(v.x, -fall.d(), v.z);
		}
	}

	public static final class Jetpack extends Module {
		private final NumberSetting power = num("Strength", 0.12, 0.02, 0.5, 0.01);

		public Jetpack() {
			super("Jetpack", Category.MOVEMENT, "Hold jump to keep accelerating upwards");
		}

		@Override
		public void onTick() {
			if (mc.options.jumpKey.isPressed()) {
				Vec3d v = mc.player.getVelocity();
				mc.player.setVelocity(v.x, Math.min(v.y + power.d(), 0.7), v.z);
			}
		}
	}

	public static final class Jesus extends Module {
		public Jesus() {
			super("Jesus", Category.MOVEMENT, "Walk on water and lava-free liquids");
		}

		@Override
		public void onTick() {
			if (mc.player.isSneaking() || mc.options.jumpKey.isPressed() && !mc.player.isTouchingWater()) return;
			BlockPos feet = mc.player.getBlockPos();
			boolean inWater = mc.world.getFluidState(feet).isIn(net.minecraft.registry.tag.FluidTags.WATER);
			boolean onWater = mc.world.getFluidState(feet.down()).isIn(net.minecraft.registry.tag.FluidTags.WATER) && mc.world.getBlockState(feet).isAir();
			Vec3d v = mc.player.getVelocity();
			if (inWater) mc.player.setVelocity(v.x, 0.12, v.z);
			else if (onWater) {
				mc.player.setVelocity(v.x, 0, v.z);
				mc.player.setOnGround(true);
			}
		}
	}

	public static final class Spider extends Module {
		public Spider() {
			super("Spider", Category.MOVEMENT, "Climb walls by walking into them");
		}

		@Override
		public void onTick() {
			if (mc.player.horizontalCollision && moving()) {
				Vec3d v = mc.player.getVelocity();
				mc.player.setVelocity(v.x, 0.2, v.z);
			}
		}
	}

	public static final class Step extends Module {
		private final NumberSetting height = num("Height", 1.5, 0.6, 5, 0.1);

		public Step() {
			super("Step", Category.MOVEMENT, "Walk up blocks without jumping");
		}

		@Override
		public void onTick() {
			mc.player.getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT).setBaseValue(height.d());
		}

		@Override
		protected void onDisable() {
			if (mc.player != null) mc.player.getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT).setBaseValue(0.6);
		}
	}

	public static final class HighJump extends Module {
		private final NumberSetting power = num("Strength", 0.8, 0.45, 2.0, 0.05);

		public HighJump() {
			super("HighJump", Category.MOVEMENT, "Jump much higher");
		}

		@Override
		public void onTick() {
			if (mc.player.isOnGround() && mc.options.jumpKey.isPressed()) {
				Vec3d v = mc.player.getVelocity();
				mc.player.setVelocity(v.x, power.d(), v.z);
			}
		}
	}

	public static final class LongJump extends Module {
		private final NumberSetting boost = num("Strength", 1.6, 1.0, 3.0, 0.1);
		private boolean boosted;

		public LongJump() {
			super("LongJump", Category.MOVEMENT, "Boosts your horizontal speed at the start of a jump");
		}

		@Override
		public void onTick() {
			if (mc.player.isOnGround()) boosted = false;
			else if (!boosted && mc.player.getVelocity().y > 0.3 && moving()) {
				Vec3d v = mc.player.getVelocity();
				mc.player.setVelocity(v.x * boost.d(), v.y, v.z * boost.d());
				boosted = true;
			}
		}
	}

	public static final class AirJump extends Module {
		private boolean was;

		public AirJump() {
			super("AirJump", Category.MOVEMENT, "Jump again while in mid-air");
		}

		@Override
		public void onTick() {
			boolean down = mc.options.jumpKey.isPressed();
			if (down && !was && !mc.player.isOnGround() && !mc.player.isTouchingWater()) {
				Vec3d v = mc.player.getVelocity();
				mc.player.setVelocity(v.x, 0.42, v.z);
			}
			was = down;
		}
	}

	public static final class NoFall extends Module {
		public NoFall() {
			super("NoFall", Category.MOVEMENT, "Prevents fall damage");
		}

		@Override
		public void onTick() {
			if (mc.player.fallDistance > 2.5f && !mc.player.isFallFlying()) {
				Util_send();
			}
		}

		private void Util_send() {
			dev.nexus.util.Util.send(new PlayerMoveC2SPacket.OnGroundOnly(true));
		}
	}

	public static final class FastLadder extends Module {
		public FastLadder() {
			super("FastLadder", Category.MOVEMENT, "Climb ladders and vines faster");
		}

		@Override
		public void onTick() {
			if (mc.player.isClimbing() && (mc.options.forwardKey.isPressed() || mc.options.jumpKey.isPressed())) {
				Vec3d v = mc.player.getVelocity();
				mc.player.setVelocity(v.x, 0.32, v.z);
			}
		}
	}

	public static final class SafeWalk extends Module {
		private boolean pressed;

		public SafeWalk() {
			super("SafeWalk", Category.MOVEMENT, "Automatically sneaks at block edges so you never fall");
		}

		@Override
		public void onTick() {
			boolean edge = mc.player.isOnGround() && moving() && edgeAhead(0.35);
			if (edge) mc.options.sneakKey.setPressed(true);
			else if (pressed) release(mc.options.sneakKey);
			pressed = edge;
		}

		@Override
		protected void onDisable() {
			if (pressed) release(mc.options.sneakKey);
			pressed = false;
		}
	}

	public static final class Sneak extends Module {
		public Sneak() {
			super("Sneak", Category.MOVEMENT, "Holds sneak for you");
		}

		@Override
		public void onTick() {
			mc.options.sneakKey.setPressed(true);
		}

		@Override
		protected void onDisable() {
			release(mc.options.sneakKey);
		}
	}

	public static final class Parkour extends Module {
		public Parkour() {
			super("Parkour", Category.MOVEMENT, "Jumps automatically at the edge of a block");
		}

		@Override
		public void onTick() {
			if (mc.player.isOnGround() && moving() && !mc.player.isSneaking() && edgeAhead(0.2)) mc.player.jump();
		}
	}

	public static final class ElytraFly extends Module {
		private final NumberSetting speed = num("Speed", 1.2, 0.3, 3.0, 0.1);

		public ElytraFly() {
			super("ElytraFly", Category.MOVEMENT, "Controls elytra flight: look to steer, jump to accelerate, sneak to brake");
		}

		@Override
		public void onTick() {
			if (!mc.player.isFallFlying()) return;
			Vec3d look = mc.player.getRotationVec(1f);
			if (mc.options.jumpKey.isPressed()) mc.player.setVelocity(look.multiply(speed.d()));
			else if (mc.options.sneakKey.isPressed()) mc.player.setVelocity(mc.player.getVelocity().multiply(0.8));
		}
	}

	public static final class FastFall extends Module {
		private final NumberSetting speed = num("Speed", 1.2, 0.3, 4, 0.1);

		public FastFall() {
			super("FastFall", Category.MOVEMENT, "Falls down much faster");
		}

		@Override
		public void onTick() {
			Vec3d v = mc.player.getVelocity();
			if (!mc.player.isOnGround() && v.y < -0.1 && !mc.player.isTouchingWater() && !mc.player.isFallFlying()) mc.player.setVelocity(v.x, -speed.d(), v.z);
		}
	}

	public static final class AntiVoid extends Module {
		private Vec3d safe;

		public AntiVoid() {
			super("AntiVoid", Category.MOVEMENT, "Teleports you back when you fall into the void");
		}

		@Override
		public void onTick() {
			if (mc.player.isOnGround()) safe = mc.player.getPos();
			if (safe != null && mc.player.getY() < mc.world.getBottomY() + 1) {
				mc.player.setPosition(safe.x, safe.y, safe.z);
				mc.player.setVelocity(Vec3d.ZERO);
			}
		}
	}

	public static final class NoClip extends Module {
		private final NumberSetting speed = num("Speed", 0.5, 0.1, 2.0, 0.05);

		public NoClip() {
			super("NoClip", Category.MOVEMENT, "Pass through blocks (use Space / Shift for height)");
		}

		@Override
		public void onTick() {
			mc.player.noClip = true;
			mc.player.setOnGround(false);
			double y = mc.options.jumpKey.isPressed() ? speed.d() : mc.options.sneakKey.isPressed() ? -speed.d() : 0;
			mc.player.setVelocity(0, y, 0);
			if (moving()) setSpeed(speed.d());
			else mc.player.setVelocity(0, y, 0);
		}

		@Override
		protected void onDisable() {
			if (mc.player != null) mc.player.noClip = false;
		}
	}

	public static final class Strafe extends Module {
		public Strafe() {
			super("Strafe", Category.MOVEMENT, "Full air control: change direction freely while airborne");
		}

		@Override
		public void onTick() {
			if (!mc.player.isOnGround() && moving()) setSpeed(Math.max(0.2, horizontalSpeed()));
		}
	}

	public static final class WaterSpeed extends Module {
		private final NumberSetting speed = num("Speed", 0.3, 0.1, 1.0, 0.01);

		public WaterSpeed() {
			super("WaterSpeed", Category.MOVEMENT, "Swim much faster");
		}

		@Override
		public void onTick() {
			if (mc.player.isTouchingWater() && moving()) setSpeed(speed.d());
		}
	}

	public static final class NoJumpDelay extends Module {
		public NoJumpDelay() {
			super("NoJumpDelay", Category.MOVEMENT, "Removes the delay between jumps");
		}

		@Override
		public void onTick() {
			((LivingEntityAccessor) mc.player).nexus$setJumpingCooldown(0);
		}
	}

	public static final class BoatFly extends Module {
		private final NumberSetting speed = num("Speed", 0.6, 0.1, 3.0, 0.05);

		public BoatFly() {
			super("BoatFly", Category.MOVEMENT, "Fly with your boat: Space = up, Shift = down");
		}

		@Override
		public void onTick() {
			Entity v = mc.player.getVehicle();
			if (!(v instanceof BoatEntity)) return;
			v.setNoGravity(true);
			double y = mc.options.jumpKey.isPressed() ? 0.35 : mc.options.sneakKey.isPressed() ? -0.35 : 0;
			Vec3d look = Vec3d.fromPolar(0, mc.player.getYaw());
			double f = mc.options.forwardKey.isPressed() ? speed.d() : 0;
			v.setVelocity(look.x * f, y, look.z * f);
		}

		@Override
		protected void onDisable() {
			if (mc.player != null && mc.player.getVehicle() != null) mc.player.getVehicle().setNoGravity(false);
		}
	}

	public static final class AutoSwim extends Module {
		public AutoSwim() {
			super("AutoSwim", Category.MOVEMENT, "Keeps you afloat and swimming in water");
		}

		@Override
		public void onTick() {
			if (mc.player.isTouchingWater() && !mc.player.isSneaking()) {
				Vec3d v = mc.player.getVelocity();
				if (v.y < 0.1) mc.player.setVelocity(v.x, 0.1, v.z);
				if (moving()) mc.player.setSprinting(true);
			}
		}
	}

	public static final class Dash extends Module {
		private final NumberSetting power = num("Strength", 1.6, 0.5, 4.0, 0.1);

		public Dash() {
			super("Dash", Category.MOVEMENT, "One-shot forward dash each time it is enabled");
		}

		@Override
		protected void onEnable() {
			if (mc.player == null) return;
			Vec3d look = Vec3d.fromPolar(0, mc.player.getYaw()).multiply(power.d());
			mc.player.addVelocity(look.x, 0.25, look.z);
			setEnabled(false);
		}
	}

	static boolean unused(BoolSetting b) {
		return b != null && Blocks.AIR != null;
	}
}
