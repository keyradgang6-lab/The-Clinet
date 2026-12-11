package dev.nexus.ai;

import dev.nexus.util.Lang;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.Heightmap;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Heuristic detector for player activity ("base finder"). It works per chunk section so that it can be
 * time-sliced by the scanner, and looks for:
 * <ul>
 *   <li>player utility blocks (chests, ender chests, shulker boxes, furnaces, beds, crafting tables ...)</li>
 *   <li>farms (farmland), large amounts of artificial building blocks (planks, bricks, glass, wool ...)</li>
 *   <li>dug-out artificial tunnels: perfectly straight 1x2 corridors of 8+ blocks underground</li>
 * </ul>
 * Natural structures (villages, mineshafts) are partially discounted to limit false positives.
 */
public final class BaseDetector {
	public record Site(BlockPos center, Box box, int score, String reasons, List<BlockPos> markers) {
	}

	private static final Map<Block, Integer> UTILITY = new HashMap<>();
	private static final Map<Block, String> UTILITY_NAME = new HashMap<>();
	private static final Set<Block> STRUCT = new HashSet<>();
	private static final Set<Block> VILLAGE = new HashSet<>();
	private static final Set<Block> MINESHAFT = new HashSet<>();
	private static Block farmland;
	private static boolean ready;

	private static final class Acc {
		final Map<String, Integer> counts = new HashMap<>();
		final List<BlockPos> markers = new ArrayList<>();
		int score;
		int farm;
		int struct;
		int tunnelCells;
		int village;
		int mineshaft;
		boolean spawner;
		int surfaceMax = Integer.MIN_VALUE;
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;

		void mark(BlockPos p, boolean marker) {
			minX = Math.min(minX, p.getX());
			minY = Math.min(minY, p.getY());
			minZ = Math.min(minZ, p.getZ());
			maxX = Math.max(maxX, p.getX());
			maxY = Math.max(maxY, p.getY());
			maxZ = Math.max(maxZ, p.getZ());
			if (marker && markers.size() < 40) markers.add(p);
		}
	}

	private final Map<Long, Acc> accs = new HashMap<>();

	private static void init() {
		if (ready) return;
		ready = true;
		for (Block b : Registries.BLOCK) {
			String p = Registries.BLOCK.getId(b).getPath();
			int w = weight(p);
			if (w > 0) {
				UTILITY.put(b, w);
				UTILITY_NAME.put(b, p.endsWith("_bed") ? "bed" : p.endsWith("shulker_box") ? "shulker box" : p.replace('_', ' '));
			} else if (p.endsWith("_planks") || p.endsWith("bricks") || p.endsWith("_glass") || p.endsWith("glass_pane") || p.endsWith("_wool")
				|| p.endsWith("_concrete") || p.endsWith("_terracotta") || p.equals("smooth_stone") || p.equals("quartz_block")
				|| p.endsWith("_door") || p.endsWith("_fence") || p.endsWith("_stairs") || p.endsWith("_slab") || p.equals("lantern") || p.equals("glowstone")) {
				STRUCT.add(b);
			}
			if (p.equals("bell") || p.equals("hay_block") || p.equals("dirt_path") || p.equals("lectern") || p.equals("composter")
				|| p.equals("cartography_table") || p.equals("fletching_table") || p.equals("loom") || p.equals("grindstone")
				|| p.equals("stonecutter") || p.equals("smithing_table")) VILLAGE.add(b);
			if (p.equals("rail") || p.equals("cobweb") || p.equals("oak_fence")) MINESHAFT.add(b);
			if (p.equals("farmland")) farmland = b;
		}
	}

	private static int weight(String p) {
		if (p.equals("ender_chest")) return 5;
		if (p.endsWith("shulker_box")) return 6;
		if (p.equals("beacon")) return 8;
		if (p.equals("chest") || p.equals("trapped_chest") || p.equals("barrel")) return 2;
		if (p.endsWith("_bed")) return 2;
		if (p.equals("enchanting_table") || p.equals("brewing_stand")) return 2;
		if (p.equals("respawn_anchor")) return 3;
		if (p.equals("furnace") || p.equals("blast_furnace") || p.equals("smoker") || p.equals("crafting_table")
			|| p.endsWith("anvil") || p.equals("hopper") || p.equals("jukebox") || p.equals("dispenser") || p.equals("dropper")) return 1;
		return 0;
	}

	public void reset() {
		accs.clear();
	}

	/** Analyses one chunk section (called time-sliced). */
	public void analyzeSection(WorldChunk chunk, int sectionIndex) {
		init();
		ChunkSection sec = chunk.getSectionArray()[sectionIndex];
		if (sec == null || sec.isEmpty()) return;
		Acc a = accs.computeIfAbsent(chunk.getPos().toLong(), k -> new Acc());
		int bx = chunk.getPos().getStartX();
		int bz = chunk.getPos().getStartZ();
		int by = (chunk.getBottomSectionCoord() + sectionIndex) << 4;

		boolean interesting = sec.hasAny(s -> {
			Block b = s.getBlock();
			return UTILITY.containsKey(b) || STRUCT.contains(b) || b == farmland || VILLAGE.contains(b) || MINESHAFT.contains(b)
				|| b == net.minecraft.block.Blocks.SPAWNER;
		});
		if (interesting) {
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						Block b = sec.getBlockState(x, y, z).getBlock();
						Integer w = UTILITY.get(b);
						if (w != null) {
							String key = UTILITY_NAME.get(b);
							int c = a.counts.merge(key, 1, Integer::sum);
							if (c <= 10) a.score += w;
							BlockPos p = new BlockPos(bx + x, by + y, bz + z);
							a.mark(p, w >= 2);
						} else if (b == farmland) {
							a.farm++;
						} else if (STRUCT.contains(b)) {
							a.struct++;
						} else if (b == net.minecraft.block.Blocks.SPAWNER) {
							a.spawner = true;
						}
						if (VILLAGE.contains(b)) a.village++;
						if (MINESHAFT.contains(b)) a.mineshaft++;
					}
				}
			}
		}
		if (a.surfaceMax == Integer.MIN_VALUE) {
			Heightmap hm = chunk.getHeightmap(Heightmap.Type.WORLD_SURFACE);
			int max = chunk.getBottomY();
			for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) max = Math.max(max, hm.get(x, z));
			a.surfaceMax = max;
		}
		// tunnels are only searched underground (sections that reach below the surface) and where air exists
		if (by < a.surfaceMax - 3 && sec.hasAny(BlockState::isAir)) tunnels(chunk, sectionIndex, a, bx, by, bz);
	}

	private void tunnels(WorldChunk chunk, int si, Acc a, int bx, int by, int bz) {
		ClientWorld w = MinecraftClient.getInstance().world;
		Heightmap hm = chunk.getHeightmap(Heightmap.Type.WORLD_SURFACE);
		BlockPos.Mutable m = new BlockPos.Mutable();
		for (int axis = 0; axis < 2; axis++) {
			for (int y = 0; y < 16; y++) {
				for (int line = 0; line < 16; line++) {
					int run = 0;
					for (int t = 0; t <= 16; t++) {
						boolean ok = false;
						if (t < 16) {
							int x = axis == 0 ? t : line;
							int z = axis == 0 ? line : t;
							int wy = by + y;
							if (wy < hm.get(x, z) - 3) ok = corridor(w, m, bx + x, wy, bz + z, axis);
						}
						if (ok) {
							run++;
						} else {
							if (run >= 8) {
								a.tunnelCells += run;
								int mid = t - run / 2;
								int mx = axis == 0 ? mid : line;
								int mz = axis == 0 ? line : mid;
								BlockPos p = new BlockPos(bx + mx, by + y, bz + mz);
								a.mark(p, a.markers.size() < 12);
							}
							run = 0;
						}
					}
				}
			}
		}
	}

	/** A perfectly enclosed 1x2 corridor cell: air feet+head, solid floor/ceiling/both walls. */
	private static boolean corridor(ClientWorld w, BlockPos.Mutable m, int x, int y, int z, int axis) {
		m.set(x, y, z);
		if (!w.getBlockState(m).isAir()) return false;
		m.set(x, y + 1, z);
		if (!w.getBlockState(m).isAir()) return false;
		m.set(x, y + 2, z);
		if (!w.getBlockState(m).isSolidBlock(w, m)) return false;
		m.set(x, y - 1, z);
		if (!w.getBlockState(m).isSolidBlock(w, m)) return false;
		int px = axis == 0 ? 0 : 1;
		int pz = axis == 0 ? 1 : 0;
		for (int h = 0; h < 2; h++) {
			m.set(x + px, y + h, z + pz);
			if (!w.getBlockState(m).isSolidBlock(w, m)) return false;
			m.set(x - px, y + h, z - pz);
			if (!w.getBlockState(m).isSolidBlock(w, m)) return false;
		}
		return true;
	}

	/** Called after the last section of the chunk; returns a site if the chunk looks player-made. */
	public Site finish(WorldChunk chunk) {
		Acc a = accs.remove(chunk.getPos().toLong());
		if (a == null) return null;
		int score = a.score;
		List<String> reasons = new ArrayList<>();
		for (Map.Entry<String, Integer> e : a.counts.entrySet()) reasons.add(e.getValue() + "x " + e.getKey());
		if (a.farm >= 8) {
			score += Math.min(a.farm, 24) / 4;
			reasons.add(Lang.pick("farm (" + a.farm + " farmland)", "مزرعه (" + a.farm + " زمین کشاورزی)"));
		}
		if (a.struct >= 30) {
			score += Math.min(a.struct, 150) / 25;
			reasons.add(Lang.pick("artificial building blocks (" + a.struct + ")", "بلوک‌های ساختمانی (" + a.struct + ")"));
		}
		if (a.tunnelCells >= 12) {
			score += a.tunnelCells >= 40 ? 6 : 4;
			reasons.add(Lang.pick("straight dug-out tunnels (" + a.tunnelCells + " blocks)", "تونل‌های مستقیم حفرشده (" + a.tunnelCells + " بلوک)"));
		}
		boolean village = a.village >= 6;
		boolean mineshaft = a.mineshaft >= 6;
		if (village) {
			score -= 7;
			reasons.add(Lang.pick("(looks like a village - discounted)", "(شبیه دهکده است - امتیاز کم شد)"));
		}
		if (mineshaft) {
			score -= 4;
			reasons.add(Lang.pick("(mineshaft signs - discounted)", "(نشانه‌های معدن متروکه - امتیاز کم شد)"));
		}
		if (a.spawner) score -= 2;
		boolean strong = a.counts.containsKey("ender chest") || a.counts.containsKey("shulker box") || a.counts.containsKey("beacon");
		if (score < (strong ? 5 : 7) || a.minX == Integer.MAX_VALUE) return null;
		Box box = new Box(a.minX - 1, a.minY - 1, a.minZ - 1, a.maxX + 2, a.maxY + 2, a.maxZ + 2);
		BlockPos center = BlockPos.ofFloored(box.getCenter());
		return new Site(center, box, score, String.join(", ", reasons), new ArrayList<>(a.markers));
	}
}
