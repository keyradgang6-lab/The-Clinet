package dev.nexus.render;

import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Time-sliced "all matching blocks around the player" scan used by the ESP modules (XRay, StorageESP,
 * BlockESP ...). Works on loaded chunks only and uses at most ~1.2 ms per tick.
 *
 * <p><b>Anti-XRay note:</b> servers with anti-xray (Paper engine-mode 1/2) never send the real ore
 * blocks that are fully enclosed by stone; engine-mode 2 additionally sprinkles <i>fake</i> ores into
 * hidden stone. The client only receives the true blocks next to air, plus the blocks the server
 * "reveals" within a few blocks of the player once they move closer. Therefore {@code exposedOnly}
 * keeps ores that touch air / liquid (always real) and {@code proximity} keeps everything within N blocks of the
 * player (the server updates those chunks around you), which filters out most fake ores.
 */
public final class BlockScan {
	private record Unit(WorldChunk chunk, int index, double d2) {
	}

	public final List<BlockPos> results = new ArrayList<>();
	public int radius = 32;
	public int interval = 30;
	public int max = 1500;
	public boolean exposedOnly;
	public int proximity;
	private Predicate<BlockState> pred;
	private List<Unit> units = new ArrayList<>();
	private List<BlockPos> building = new ArrayList<>();
	private int cursor;
	private int rest;
	private boolean running;

	public BlockScan(Predicate<BlockState> pred) {
		this.pred = pred;
	}

	public void setPredicate(Predicate<BlockState> p) {
		this.pred = p;
		restart();
	}

	public void restart() {
		running = false;
		rest = 0;
	}

	public void clear() {
		results.clear();
		building.clear();
		running = false;
		rest = 0;
	}

	public void tick() {
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.world == null || mc.player == null) return;
		if (!running) {
			if (rest-- > 0) return;
			begin(mc);
		}
		long end = System.nanoTime() + 1_200_000L;
		ClientPlayerEntity p = mc.player;
		ClientWorld w = mc.world;
		while (cursor < units.size()) {
			Unit u = units.get(cursor++);
			ChunkSection sec = u.chunk.getSectionArray()[u.index];
			if (sec == null || sec.isEmpty() || !sec.hasAny(pred)) continue;
			int bx = u.chunk.getPos().getStartX();
			int bz = u.chunk.getPos().getStartZ();
			int by = (u.chunk.getBottomSectionCoord() + u.index) << 4;
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						if (!pred.test(sec.getBlockState(x, y, z))) continue;
						BlockPos pos = new BlockPos(bx + x, by + y, bz + z);
						double d2 = p.squaredDistanceTo(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
						if (d2 > (double) radius * radius) continue;
						if (exposedOnly && !(d2 <= (double) proximity * proximity) && !exposed(w, pos)) continue;
						if (building.size() < max) building.add(pos);
					}
				}
			}
			if (System.nanoTime() > end) return;
		}
		results.clear();
		results.addAll(building);
		running = false;
		rest = interval;
	}

	private void begin(MinecraftClient mc) {
		ClientPlayerEntity p = mc.player;
		units = new ArrayList<>();
		building = new ArrayList<>();
		cursor = 0;
		int cr = (radius >> 4) + 1;
		int pcx = p.getBlockX() >> 4, pcz = p.getBlockZ() >> 4;
		for (int cx = pcx - cr; cx <= pcx + cr; cx++) {
			for (int cz = pcz - cr; cz <= pcz + cr; cz++) {
				WorldChunk chunk = mc.world.getChunkManager().getWorldChunk(cx, cz);
				if (chunk == null) continue;
				ChunkSection[] secs = chunk.getSectionArray();
				for (int i = 0; i < secs.length; i++) {
					int y0 = (chunk.getBottomSectionCoord() + i) << 4;
					double dx = axis(p.getX(), cx << 4, (cx << 4) + 16);
					double dy = axis(p.getY(), y0, y0 + 16);
					double dz = axis(p.getZ(), cz << 4, (cz << 4) + 16);
					double d2 = dx * dx + dy * dy + dz * dz;
					if (d2 <= (double) radius * radius) units.add(new Unit(chunk, i, d2));
				}
			}
		}
		units.sort((a, b) -> Double.compare(a.d2, b.d2));
		running = true;
	}

	private static double axis(double v, double lo, double hi) {
		return v < lo ? lo - v : Math.max(0, v - hi);
	}

	private static boolean exposed(ClientWorld w, BlockPos pos) {
		for (Direction d : Direction.values()) {
			BlockPos n = pos.offset(d);
			if (!w.getChunkManager().isChunkLoaded(n.getX() >> 4, n.getZ() >> 4)) continue;
			if (!w.getBlockState(n).isOpaque()) return true;
		}
		return false;
	}

	private static final java.util.Map<net.minecraft.block.Block, Boolean> ORE_CACHE = new java.util.IdentityHashMap<>();

	/** Cached "is this block an ore" test (registry path ends with _ore or is ancient debris). */
	public static boolean isOre(BlockState s) {
		return ORE_CACHE.computeIfAbsent(s.getBlock(), b -> {
			String p = net.minecraft.registry.Registries.BLOCK.getId(b).getPath();
			return p.endsWith("_ore") || p.equals("ancient_debris");
		});
	}

	public static int oreColor(BlockState s) {
		String p = net.minecraft.registry.Registries.BLOCK.getId(s.getBlock()).getPath();
		if (p.contains("diamond")) return 0xFF30D5FF;
		if (p.contains("emerald")) return 0xFF30E060;
		if (p.contains("gold")) return 0xFFFFD83A;
		if (p.contains("iron")) return 0xFFD8AF93;
		if (p.contains("coal")) return 0xFF9A9A9A;
		if (p.contains("redstone")) return 0xFFFF3030;
		if (p.contains("lapis")) return 0xFF3A55FF;
		if (p.contains("copper")) return 0xFFFF9020;
		if (p.contains("debris")) return 0xFFB050FF;
		if (p.contains("quartz")) return 0xFFFFFFFF;
		return 0xFFFFFFFF;
	}
}
