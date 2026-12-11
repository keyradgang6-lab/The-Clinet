package dev.nexus.ai;

import dev.nexus.NexusClient;
import dev.nexus.config.ScanLimits;
import dev.nexus.render.Notifications;
import dev.nexus.render.RenderUtil;
import dev.nexus.util.Lang;
import dev.nexus.util.Util;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Non-blocking, chunk-safe world scanner. It only reads chunks that are already loaded (never forces
 * chunk loading), walks them nearest-first, works in small time slices ({@link ScanLimits#TICK_BUDGET_NANOS}
 * per tick) and skips whole sections through the palette check. Results are highlighted in red.
 *
 * <p>The session budgets {@link ScanLimits#BLOCK_SEARCH_LIMIT} / {@link ScanLimits#BASE_SEARCH_LIMIT}
 * are the logical limits of inspected blocks per session.
 */
public final class Scanner {
	public static final Scanner I = new Scanner();

	private NameResolver.Query query;
	private boolean active;
	private final List<BlockPos> hits = new ArrayList<>();
	private final Set<Long> hitSet = new HashSet<>();
	private final List<BaseDetector.Site> sites = new ArrayList<>();
	private final BaseDetector baseDetector = new BaseDetector();

	private List<WorldChunk> queue;
	private int qi;
	private int sectionIdx;
	private long checked;
	private int restTicks;
	private int validateTimer;
	private long lastNotify;
	private int lastNotifiedCount;
	private int passes;

	public boolean isActive() {
		return active;
	}

	public NameResolver.Query query() {
		return query;
	}

	public List<BlockPos> hits() {
		return hits;
	}

	public List<BaseDetector.Site> sites() {
		return sites;
	}

	public long checked() {
		return checked;
	}

	public int passes() {
		return passes;
	}

	public void start(NameResolver.Query q) {
		stop();
		query = q;
		active = true;
		hits.clear();
		hitSet.clear();
		sites.clear();
		baseDetector.reset();
		queue = null;
		checked = 0;
		restTicks = 0;
		passes = 0;
		lastNotify = 0;
		lastNotifiedCount = 0;
		Notifications.push(Lang.pick("Scanner started", "اسکنر شروع شد"),
			Lang.pick("Searching for: ", "در حال جستجو: ") + q.label(), Notifications.INFO);
	}

	public void stop() {
		active = false;
		queue = null;
	}

	public void clear() {
		stop();
		hits.clear();
		hitSet.clear();
		sites.clear();
		query = null;
	}

	private long limit() {
		return query != null && query.base() ? ScanLimits.BASE_SEARCH_LIMIT : ScanLimits.BLOCK_SEARCH_LIMIT;
	}

	public void tick() {
		if (!active || !Util.inGame()) return;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (checked >= limit()) {
			stop();
			Notifications.push(Lang.pick("Scan budget reached", "سقف اسکن تمام شد"), Lang.pick("Scanner stopped by itself.", "اسکنر خودکار متوقف شد."), Notifications.WARN);
			return;
		}
		if (++validateTimer >= 40) {
			validateTimer = 0;
			validate(mc.world);
		}
		if (queue == null) {
			if (restTicks > 0) {
				restTicks--;
				return;
			}
			buildQueue(mc);
		}
		long end = System.nanoTime() + ScanLimits.TICK_BUDGET_NANOS;
		int before = hits.size();
		int sitesBefore = sites.size();
		while (qi < queue.size()) {
			WorldChunk chunk = queue.get(qi);
			ChunkSection[] secs = chunk.getSectionArray();
			if (sectionIdx >= secs.length) {
				if (query.base()) {
					BaseDetector.Site s = baseDetector.finish(chunk);
					if (s != null) addSite(s);
				}
				qi++;
				sectionIdx = 0;
				continue;
			}
			scanSection(chunk, sectionIdx++);
			if (System.nanoTime() > end) break;
		}
		if (qi >= queue.size()) {
			queue = null;
			passes++;
			restTicks = ScanLimits.RESCAN_INTERVAL_TICKS;
			if (passes == 1 && hits.isEmpty() && sites.isEmpty()) {
				Notifications.push(Lang.pick("Nothing found (yet)", "هنوز چیزی پیدا نشد"),
					Lang.pick("No match in the loaded chunks around you. I keep scanning while you move.", "در چانک‌های لود شده چیزی پیدا نشد. هنگام حرکت به اسکن ادامه می‌دهم."), Notifications.INFO);
				Brain.say(Brain.Mode.FINDER, Lang.pick("Nothing matching in the loaded area. Move around (or fly) - I keep scanning new chunks automatically.",
					"در ناحیه لود شده چیزی پیدا نشد. حرکت کن - چانک‌های جدید را خودکار اسکن می‌کنم."));
			}
		}
		if (hits.size() > before || sites.size() > sitesBefore) announce(mc);
	}

	private void buildQueue(MinecraftClient mc) {
		ClientPlayerEntity p = mc.player;
		int view = mc.options.getClampedViewDistance();
		int r = Math.max(2, Math.min(NexusClient.config().scanChunkRadius, view));
		int pcx = p.getBlockX() >> 4, pcz = p.getBlockZ() >> 4;
		List<WorldChunk> list = new ArrayList<>();
		for (int cx = pcx - r; cx <= pcx + r; cx++) {
			for (int cz = pcz - r; cz <= pcz + r; cz++) {
				WorldChunk c = mc.world.getChunkManager().getWorldChunk(cx, cz);
				if (c != null) list.add(c);
			}
		}
		list.sort((a, b) -> Integer.compare(dist(a, pcx, pcz), dist(b, pcx, pcz)));
		queue = list;
		qi = 0;
		sectionIdx = 0;
		baseDetector.reset();
	}

	private static int dist(WorldChunk c, int pcx, int pcz) {
		int dx = c.getPos().x - pcx, dz = c.getPos().z - pcz;
		return dx * dx + dz * dz;
	}

	private void scanSection(WorldChunk chunk, int idx) {
		if (query.base()) {
			baseDetector.analyzeSection(chunk, idx);
			checked += 4096;
			return;
		}
		ChunkSection sec = chunk.getSectionArray()[idx];
		checked += 4096;
		Predicate<BlockState> pred = query.test();
		if (sec == null || sec.isEmpty() || !sec.hasAny(pred)) return;
		int bx = chunk.getPos().getStartX();
		int bz = chunk.getPos().getStartZ();
		int by = (chunk.getBottomSectionCoord() + idx) << 4;
		int max = NexusClient.config().maxResults;
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					if (!pred.test(sec.getBlockState(x, y, z))) continue;
					BlockPos p = new BlockPos(bx + x, by + y, bz + z);
					if (hits.size() < max && hitSet.add(p.asLong())) hits.add(p);
				}
			}
		}
	}

	private void addSite(BaseDetector.Site s) {
		for (int i = 0; i < sites.size(); i++) {
			BaseDetector.Site o = sites.get(i);
			if (o.center().getSquaredDistance(s.center()) < 40 * 40) {
				if (s.score() > o.score()) sites.set(i, s);
				return;
			}
		}
		sites.add(s);
	}

	private void validate(ClientWorld w) {
		if (query == null || query.base()) return;
		hits.removeIf(p -> {
			boolean keep = !w.getChunkManager().isChunkLoaded(p.getX() >> 4, p.getZ() >> 4) || query.test().test(w.getBlockState(p));
			if (!keep) hitSet.remove(p.asLong());
			return !keep;
		});
	}

	private void announce(MinecraftClient mc) {
		long now = System.currentTimeMillis();
		if (now - lastNotify < 3500) return;
		ClientPlayerEntity p = mc.player;
		if (query.base()) {
			if (sites.size() <= lastNotifiedCount) return;
			lastNotifiedCount = sites.size();
			BaseDetector.Site best = sites.get(sites.size() - 1);
			for (BaseDetector.Site s : sites) if (p.getBlockPos().getSquaredDistance(s.center()) < p.getBlockPos().getSquaredDistance(best.center())) best = s;
			int dist = (int) Math.sqrt(p.getBlockPos().getSquaredDistance(best.center()));
			String coords = best.center().getX() + " " + best.center().getY() + " " + best.center().getZ();
			Notifications.push(Lang.pick("Possible BASE found!", "بیس پیدا شد!"),
				coords + "  (" + dist + "m)\n" + best.reasons(), Notifications.FOUND, best.center(), true);
			Brain.say(Brain.Mode.FINDER, Lang.pick("Possible player base at ", "احتمال وجود بیس بازیکن در ") + coords + " (" + dist + "m, score " + best.score() + ").\n"
				+ Lang.pick("Signs: ", "نشانه‌ها: ") + best.reasons() + "\n" + Advisor.tip("base", true));
			lastNotify = now;
			return;
		}
		if (hits.size() <= lastNotifiedCount) return;
		lastNotifiedCount = hits.size();
		BlockPos best = null;
		double bd = Double.MAX_VALUE;
		for (BlockPos h : hits) {
			double d = p.squaredDistanceTo(h.getX() + 0.5, h.getY() + 0.5, h.getZ() + 0.5);
			if (d < bd) {
				bd = d;
				best = h;
			}
		}
		if (best == null) return;
		String coords = best.getX() + " " + best.getY() + " " + best.getZ();
		Notifications.push(Lang.pick("Found: ", "پیدا شد: ") + query.label() + " x" + hits.size(),
			Lang.pick("Nearest: ", "نزدیک‌ترین: ") + coords + "  (" + (int) Math.sqrt(bd) + "m)", Notifications.FOUND, best, true);
		Brain.say(Brain.Mode.FINDER, Lang.pick("Found ", "پیدا شد: ") + hits.size() + "x " + query.label() + Lang.pick(". Nearest at ", ". نزدیک‌ترین در ") + coords
			+ " (" + (int) Math.sqrt(bd) + "m).\n" + Advisor.tip(query.label(), false));
		lastNotify = now;
	}

	// ----------------------------------------------------------------- render
	public void render() {
		if (!active && hits.isEmpty() && sites.isEmpty()) return;
		Vec3d cam = RenderUtil.cameraPos;
		List<BlockPos> sorted = new ArrayList<>(hits);
		sorted.sort((a, b) -> Double.compare(a.getSquaredDistance(cam), b.getSquaredDistance(cam)));
		int n = 0;
		for (BlockPos p : sorted) {
			RenderUtil.block(p, RenderUtil.RED, true);
			if (n < 10) RenderUtil.tracer(Vec3d.ofCenter(p), RenderUtil.RED);
			if (++n >= 700) break;
		}
		for (BaseDetector.Site s : sites) {
			RenderUtil.box(s.box(), RenderUtil.RED, true);
			for (BlockPos m : s.markers()) RenderUtil.block(m, RenderUtil.RED, true);
			RenderUtil.tracer(Vec3d.ofCenter(s.center()), RenderUtil.RED);
		}
	}
}
