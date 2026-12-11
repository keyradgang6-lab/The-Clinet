package dev.nexus.agent;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.util.Random;

/** Wanders over the surface with the navigator to reveal new chunks / find resources. */
public final class Explorer {
	private final Navigator nav = new Navigator();
	private final Random rnd = new Random();
	private double bearing = rnd.nextDouble() * 360.0;
	private Vec3d dest;
	private int failures;

	public void reset() {
		nav.cancel();
		dest = null;
	}

	public void tick() {
		ClientPlayerEntity p = MinecraftClient.getInstance().player;
		if (dest == null || nav.state() == Navigator.State.ARRIVED || nav.state() == Navigator.State.FAILED) {
			if (nav.state() == Navigator.State.FAILED) {
				failures++;
				bearing += 90 + rnd.nextInt(120);
			} else {
				bearing += rnd.nextInt(100) - 50;
			}
			double dist = 28 + rnd.nextInt(18);
			double rad = Math.toRadians(bearing);
			dest = new Vec3d(p.getX() + Math.cos(rad) * dist, p.getY(), p.getZ() + Math.sin(rad) * dist);
			final Vec3d d = dest;
			nav.cancel();
			nav.goNearPoint(d, 3.0);
		}
		nav.tick();
	}

	public int failures() {
		return failures;
	}

	public BlockPos destination() {
		return dest == null ? null : BlockPos.ofFloored(dest);
	}
}
