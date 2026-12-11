package dev.nexus.agent;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Incremental "nearest matching block" search over the loaded chunks around the player. Work is sliced
 * into chunk sections and limited by a time budget per tick, so it can never freeze the game.
 * Sections whose palette does not contain a matching state are skipped in O(1).
 */
public final class NearestFinder {
	private record Unit(WorldChunk chunk, int sectionIndex, double minDist2) {
	}

	private Predicate<BlockState> pred;
	private Predicate<BlockPos> extra;
	private List<Unit> units = new ArrayList<>();
	private int cursor;
	private BlockPos best;
	private double bestD2;
	private boolean running;

	public boolean isRunning() {
		return running;
	}

	public void start(Predicate<BlockState> pred, int radius, Predicate<BlockPos> extra) {
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientWorld w = mc.world;
		ClientPlayerEntity p = mc.player;
		this.pred = pred;
		this.extra = extra == null ? x -> true : extra;
		units = new ArrayList<>();
		cursor = 0;
		best = null;
		bestD2 = Double.MAX_VALUE;
		int cr = (radius >> 4) + 1;
		int pcx = p.getBlockX() >> 4, pcz = p.getBlockZ() >> 4;
		for (int cx = pcx - cr; cx <= pcx + cr; cx++) {
			for (int cz = pcz - cr; cz <= pcz + cr; cz++) {
				WorldChunk chunk = w.getChunkManager().getWorldChunk(cx, cz);
				if (chunk == null) continue;
				ChunkSection[] sections = chunk.getSectionArray();
				for (int i = 0; i < sections.length; i++) {
					int y0 = (chunk.getBottomSectionCoord() + i) << 4;
					double dx = axisDist(p.getX(), cx << 4, (cx << 4) + 16);
					double dy = axisDist(p.getY(), y0, y0 + 16);
					double dz = axisDist(p.getZ(), cz << 4, (cz << 4) + 16);
					double d2 = dx * dx + dy * dy + dz * dz;
					if (d2 <= (double) radius * radius) units.add(new Unit(chunk, i, d2));
				}
			}
		}
		units.sort((a, b) -> Double.compare(a.minDist2, b.minDist2));
		running = true;
	}

	private static double axisDist(double v, double lo, double hi) {
		return v < lo ? lo - v : Math.max(0, v - hi);
	}

	/** Runs a slice; returns true when the search is complete. */
	public boolean tick(long budgetNanos) {
		if (!running) return true;
		MinecraftClient mc = MinecraftClient.getInstance();
		ClientPlayerEntity p = mc.player;
		long end = System.nanoTime() + budgetNanos;
		BlockPos.Mutable m = new BlockPos.Mutable();
		while (cursor < units.size()) {
			Unit u = units.get(cursor);
			if (best != null && u.minDist2 > bestD2) {
				cursor = units.size();
				break;
			}
			cursor++;
			ChunkSection sec = u.chunk.getSectionArray()[u.sectionIndex];
			if (sec == null || sec.isEmpty() || !sec.hasAny(pred)) continue;
			int bx = u.chunk.getPos().getStartX();
			int bz = u.chunk.getPos().getStartZ();
			int by = (u.chunk.getBottomSectionCoord() + u.sectionIndex) << 4;
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						if (!pred.test(sec.getBlockState(x, y, z))) continue;
						m.set(bx + x, by + y, bz + z);
						double d2 = p.squaredDistanceTo(m.getX() + 0.5, m.getY() + 0.5, m.getZ() + 0.5);
						if (d2 < bestD2 && extra.test(m)) {
							bestD2 = d2;
							best = m.toImmutable();
						}
					}
				}
			}
			if (System.nanoTime() > end) break;
		}
		if (cursor >= units.size()) running = false;
		return !running;
	}

	public BlockPos result() {
		return best;
	}
}
