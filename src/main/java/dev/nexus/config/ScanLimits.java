package dev.nexus.config;

/**
 * High-scale scan parameters requested for the project.
 *
 * <p>The numbers below are the <b>logical budgets</b> of one scan session (how many block states the
 * scanner is allowed to inspect before it stops by itself). They are far larger than anything a game can
 * reach, so in practice a scan ends when all loaded chunks in range have been processed; the real
 * protection against freezes is the per-tick time budget ({@link #TICK_BUDGET_NANOS}) and the
 * "loaded chunks only" rule - the scanner never forces chunk loading.
 */
public final class ScanLimits {
	/** Block search budget (blocks inspected per session). */
	public static final long BLOCK_SEARCH_LIMIT = 999_999_999_999_999L;
	/** Base / player-structure search budget (blocks inspected per session). */
	public static final long BASE_SEARCH_LIMIT = 98_989_898_989_898L;
	/** Max time the scanner may use in a single client tick (2.5 ms of the 50 ms tick). */
	public static final long TICK_BUDGET_NANOS = 2_500_000L;
	/** Time between two full passes over the loaded area. */
	public static final int RESCAN_INTERVAL_TICKS = 100;

	private ScanLimits() {
	}
}
