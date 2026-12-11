package dev.nexus.agent;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;

/**
 * Virtual keyboard used by the autonomous agent. Controllers describe what they want every tick
 * (begin -> forward(...) -> apply); keys released by the agent fall back to the physical key state so
 * the real player always regains control cleanly.
 */
public final class Controls {
	private static final int N = 8;
	private static final boolean[] want = new boolean[N];
	private static final boolean[] applied = new boolean[N];

	private static final int FWD = 0, BACK = 1, LEFT = 2, RIGHT = 3, JUMP = 4, SNEAK = 5, SPRINT = 6, USE = 7;

	private Controls() {
	}

	public static void begin() {
		for (int i = 0; i < N; i++) want[i] = false;
	}

	public static void forward(boolean v) {
		want[FWD] = v;
	}

	public static void back(boolean v) {
		want[BACK] = v;
	}

	public static void left(boolean v) {
		want[LEFT] = v;
	}

	public static void right(boolean v) {
		want[RIGHT] = v;
	}

	public static void jump(boolean v) {
		want[JUMP] = v;
	}

	public static void sneak(boolean v) {
		want[SNEAK] = v;
	}

	public static void sprint(boolean v) {
		want[SPRINT] = v;
	}

	public static void use(boolean v) {
		want[USE] = v;
	}

	private static KeyBinding key(int i) {
		GameOptions o = MinecraftClient.getInstance().options;
		return switch (i) {
			case FWD -> o.forwardKey;
			case BACK -> o.backKey;
			case LEFT -> o.leftKey;
			case RIGHT -> o.rightKey;
			case JUMP -> o.jumpKey;
			case SNEAK -> o.sneakKey;
			case SPRINT -> o.sprintKey;
			default -> o.useKey;
		};
	}

	public static void apply() {
		boolean restore = false;
		for (int i = 0; i < N; i++) {
			if (want[i]) {
				key(i).setPressed(true);
				applied[i] = true;
			} else if (applied[i]) {
				key(i).setPressed(false);
				applied[i] = false;
				restore = true;
			}
		}
		if (restore) restorePhysical();
	}

	/** Releases every key the agent was holding. */
	public static void release() {
		begin();
		apply();
		restorePhysical();
	}

	private static void restorePhysical() {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.currentScreen == null) KeyBinding.updatePressedStates();
	}
}
