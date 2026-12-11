package dev.nexus.agent;

import dev.nexus.util.Util;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

/**
 * Human-like camera control: the view is never snapped. Angular velocity is low-pass filtered
 * (acceleration / deceleration), capped, perturbed by tiny noise and quantised to the mouse
 * sensitivity step, exactly like a real mouse would produce it.
 */
public final class HumanLook {
	private static final Random RND = new Random();
	private static float yawV;
	private static float pitchV;

	private HumanLook() {
	}

	public static void reset() {
		yawV = 0;
		pitchV = 0;
	}

	public static boolean lookAt(Vec3d point, float maxSpeed) {
		float[] r = Util.rotationsTo(Util.eye(), point);
		return smoothTo(r[0], r[1], maxSpeed);
	}

	/**
	 * Moves the camera one tick towards (yaw, pitch).
	 *
	 * @param maxSpeed maximum degrees per tick (typical human flick: 10-25)
	 * @return true once the view is within ~2 degrees of the target
	 */
	public static boolean smoothTo(float targetYaw, float targetPitch, float maxSpeed) {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		if (p == null) return false;
		float dy = MathHelper.wrapDegrees(targetYaw - p.getYaw());
		float dp = targetPitch - p.getPitch();

		float wantY = MathHelper.clamp(dy * 0.32f, -maxSpeed, maxSpeed);
		float wantP = MathHelper.clamp(dp * 0.32f, -maxSpeed * 0.7f, maxSpeed * 0.7f);
		yawV += (wantY - yawV) * 0.42f;
		pitchV += (wantP - pitchV) * 0.42f;

		// avoid asymptotic crawling: keep a minimum creep while far from the target
		if (Math.abs(dy) > 1.2f && Math.abs(yawV) < 0.6f) yawV = Math.copySign(0.6f, dy);
		if (Math.abs(dp) > 1.2f && Math.abs(pitchV) < 0.5f) pitchV = Math.copySign(0.5f, dp);
		// never overshoot
		if (Math.abs(yawV) > Math.abs(dy)) yawV = dy;
		if (Math.abs(pitchV) > Math.abs(dp)) pitchV = dp;

		float noiseY = (RND.nextFloat() - 0.5f) * 0.12f * Math.min(1f, Math.abs(dy) / 6f);
		float noiseP = (RND.nextFloat() - 0.5f) * 0.08f * Math.min(1f, Math.abs(dp) / 6f);

		float stepY = snap(yawV + noiseY);
		float stepP = snap(pitchV + noiseP);
		p.setYaw(p.getYaw() + stepY);
		p.setPitch(MathHelper.clamp(p.getPitch() + stepP, -90f, 90f));

		float ry = Math.abs(MathHelper.wrapDegrees(targetYaw - p.getYaw()));
		float rp = Math.abs(targetPitch - p.getPitch());
		return ry < 2.0f && rp < 2.0f;
	}

	/** Quantises to the smallest angle a mouse can produce at the current sensitivity. */
	private static float snap(float delta) {
		double sens = MinecraftClient.getInstance().options.getMouseSensitivity().getValue();
		double f = sens * 0.6 + 0.2;
		float gcd = (float) (f * f * f * 8.0 * 0.15);
		if (gcd <= 0.0001f) return delta;
		if (Math.abs(delta) < gcd * 0.5f) return 0f;
		return Math.round(delta / gcd) * gcd;
	}

	/** Small random "looking around" drift used while idle or walking. */
	public static void idleDrift(float strength) {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		if (p == null) return;
		if (RND.nextInt(60) == 0) {
			yawV += (RND.nextFloat() - 0.5f) * strength;
			pitchV += (RND.nextFloat() - 0.5f) * strength * 0.4f;
		}
		p.setYaw(p.getYaw() + snap(yawV));
		p.setPitch(MathHelper.clamp(p.getPitch() + snap(pitchV), -35f, 45f));
		yawV *= 0.8f;
		pitchV *= 0.8f;
	}
}
