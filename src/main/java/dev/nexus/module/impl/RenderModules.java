package dev.nexus.module.impl;

import dev.nexus.ai.BaseDetector;
import dev.nexus.ai.NameResolver;
import dev.nexus.ai.Scanner;
import dev.nexus.module.Category;
import dev.nexus.module.Module;
import dev.nexus.render.BlockScan;
import dev.nexus.render.RenderUtil;
import dev.nexus.setting.BoolSetting;
import dev.nexus.setting.NumberSetting;
import dev.nexus.setting.StringSetting;
import dev.nexus.util.Util;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.BowItem;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.LightType;
import net.minecraft.world.RaycastContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

/** Render / ESP modules. All ESP is drawn through walls. */
public final class RenderModules {
	private RenderModules() {
	}

	public static List<Module> all() {
		return List.of(new Fullbright(), new Freecam(), new XRay(), new NetherESP(), new BlockESP(), new PlayerESP(), new MobESP(), new ItemESP(),
			new StorageESP(), new Tracers(), new BaseFinder(), new Search(), new Trajectories(), new HoleESP(), new MobSpawnESP(), new ChunkBorders(),
			new Waypoints(), new Breadcrumbs(), new NoWeather(), new NoBob(), new Zoom(), new FovChanger(), new TimeChanger(), new BlockHighlight(),
			new TargetESP(), new SpawnerESP(), new BedESP());
	}

	private static final net.minecraft.client.MinecraftClient MC = net.minecraft.client.MinecraftClient.getInstance();

	static Box lerpedBox(Entity e, float td) {
		Vec3d p = e.getLerpedPos(td);
		return e.getBoundingBox().offset(p.x - e.getX(), p.y - e.getY(), p.z - e.getZ());
	}

	static boolean isOre(BlockState s) {
		return BlockScan.isOre(s);
	}

	// ------------------------------------------------------------------------------------------------
	public static final class Fullbright extends Module {
		private int timer;

		public Fullbright() {
			super("Fullbright", Category.RENDER, "Makes everything fully bright (client-side night vision)");
		}

		@Override
		public void onTick() {
			if (timer-- <= 0 || !mc.player.hasStatusEffect(StatusEffects.NIGHT_VISION)) {
				mc.player.addStatusEffect(new StatusEffectInstance(StatusEffects.NIGHT_VISION, 1200, 0, false, false, false));
				timer = 100;
			}
		}

		@Override
		protected void onDisable() {
			if (mc.player != null) mc.player.removeStatusEffect(StatusEffects.NIGHT_VISION);
		}
	}

	public static final class Freecam extends Module {
		private final NumberSetting speed = num("Speed", 1.0, 0.2, 5.0, 0.1);
		private OtherClientPlayerEntity cam;

		public Freecam() {
			super("Freecam", Category.RENDER, "Leave your body and fly the camera around (movement keys control the camera)");
		}

		@Override
		protected void onEnable() {
			if (mc.player == null) return;
			cam = new OtherClientPlayerEntity(mc.world, mc.player.getGameProfile());
			cam.copyPositionAndRotation(mc.player);
			cam.noClip = true;
			mc.setCameraEntity(cam);
		}

		private boolean down(KeyBinding k) {
			return InputUtil.isKeyPressed(mc.getWindow().getHandle(), net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper.getBoundKeyOf(k).getCode());
		}

		@Override
		public void onTick() {
			if (cam == null) return;
			boolean f = down(mc.options.forwardKey), b = down(mc.options.backKey), l = down(mc.options.leftKey), r = down(mc.options.rightKey);
			boolean up = down(mc.options.jumpKey), dn = down(mc.options.sneakKey);
			// the real player must stay still
			if (mc.currentScreen == null) {
				mc.options.forwardKey.setPressed(false);
				mc.options.backKey.setPressed(false);
				mc.options.leftKey.setPressed(false);
				mc.options.rightKey.setPressed(false);
				mc.options.jumpKey.setPressed(false);
				mc.options.sneakKey.setPressed(false);
			}
			cam.prevX = cam.getX();
			cam.prevY = cam.getY();
			cam.prevZ = cam.getZ();
			cam.lastRenderX = cam.getX();
			cam.lastRenderY = cam.getY();
			cam.lastRenderZ = cam.getZ();
			cam.prevYaw = cam.getYaw();
			cam.prevPitch = cam.getPitch();
			cam.setYaw(mc.player.getYaw());
			cam.setPitch(mc.player.getPitch());
			double yaw = Math.toRadians(cam.getYaw());
			double fwd = (f ? 1 : 0) - (b ? 1 : 0), side = (l ? 1 : 0) - (r ? 1 : 0);
			double dx = -Math.sin(yaw) * fwd + Math.cos(yaw) * side;
			double dz = Math.cos(yaw) * fwd + Math.sin(yaw) * side;
			double dy = (up ? 1 : 0) - (dn ? 1 : 0);
			double s = speed.d();
			cam.setPosition(cam.getX() + dx * s, cam.getY() + dy * s, cam.getZ() + dz * s);
		}

		@Override
		protected void onDisable() {
			if (mc.player != null) mc.setCameraEntity(mc.player);
			cam = null;
		}
	}

	public static final class XRay extends Module {
		private final NumberSetting radius = num("Radius", 32, 8, 96, 1);
		private final BoolSetting exposed = bool("Only Visible", true);
		private final NumberSetting proximity = num("Max Distance", 4, 0, 16, 1);
		private final BoolSetting tracers = bool("Tracers", false);
		private final BoolSetting fill = bool("Fill", true);
		private final StringSetting blocks = str("Blocks", "");
		private final BlockScan scan = new BlockScan(RenderModules::isOre);
		private String lastFilter = "";

		public XRay() {
			super("XRay", Category.RENDER, "Ore ESP that works with anti-XRay servers: shows real exposed ores and everything the server reveals near you (Overworld + Nether)");
		}

		@Override
		protected void onEnable() {
			scan.clear();
		}

		@Override
		public void onTick() {
			String f = blocks.get().trim();
			if (!f.equals(lastFilter)) {
				lastFilter = f;
				scan.setPredicate(f.isEmpty() ? RenderModules::isOre : NameResolver.resolveList(blocks.list()));
			}
			scan.radius = radius.i();
			scan.exposedOnly = exposed.on();
			scan.proximity = proximity.i();
			scan.interval = 20;
			scan.tick();
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			int n = 0;
			for (BlockPos p : scan.results) {
				int c = BlockScan.oreColor(mc.world.getBlockState(p));
				RenderUtil.block(p, c, fill.on());
				if (tracers.on() && n++ < 40) RenderUtil.tracer(Vec3d.ofCenter(p), c);
			}
		}

		@Override
		protected void onDisable() {
			scan.clear();
		}
	}

	public static final class NetherESP extends Module {
		private final NumberSetting radius = num("Radius", 48, 8, 96, 1);
		private final BoolSetting tracers = bool("Tracers", true);
		private final BlockScan scan = new BlockScan(s -> s.isOf(Blocks.ANCIENT_DEBRIS) || s.isOf(Blocks.NETHER_QUARTZ_ORE) || s.isOf(Blocks.NETHER_GOLD_ORE));

		public NetherESP() {
			super("NetherESP", Category.RENDER, "Highlights Ancient Debris, Nether Quartz and Nether Gold");
		}

		@Override
		public void onTick() {
			scan.radius = radius.i();
			scan.exposedOnly = true;
			scan.proximity = 5;
			scan.tick();
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			int n = 0;
			for (BlockPos p : scan.results) {
				int c = BlockScan.oreColor(mc.world.getBlockState(p));
				RenderUtil.block(p, c, true);
				if (tracers.on() && n++ < 30) RenderUtil.tracer(Vec3d.ofCenter(p), c);
			}
		}

		@Override
		protected void onDisable() {
			scan.clear();
		}
	}

	public static final class BlockESP extends Module {
		private final StringSetting blocks = str("Blocks", "diamond_ore, spawner");
		private final NumberSetting radius = num("Radius", 32, 8, 96, 1);
		private final BoolSetting tracers = bool("Tracers", false);
		private final BlockScan scan = new BlockScan(s -> false);
		private String last = null;

		public BlockESP() {
			super("BlockESP", Category.RENDER, "Highlights any blocks you list (comma separated, English or Persian names)");
		}

		@Override
		public void onTick() {
			if (!blocks.get().equals(last)) {
				last = blocks.get();
				scan.setPredicate(NameResolver.resolveList(blocks.list()));
			}
			scan.radius = radius.i();
			scan.tick();
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			int n = 0;
			for (BlockPos p : scan.results) {
				RenderUtil.block(p, RenderUtil.RED, true);
				if (tracers.on() && n++ < 30) RenderUtil.tracer(Vec3d.ofCenter(p), RenderUtil.RED);
			}
		}

		@Override
		protected void onDisable() {
			scan.clear();
		}
	}

	public static final class PlayerESP extends Module {
		private final BoolSetting fill = bool("Fill", false);

		public PlayerESP() {
			super("PlayerESP", Category.RENDER, "Boxes around other players (friends are green)");
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (PlayerEntity p : mc.world.getPlayers()) {
				if (p == mc.player || p == mc.getCameraEntity()) continue;
				RenderUtil.box(lerpedBox(p, td), Util.isFriend(p) ? RenderUtil.GREEN : RenderUtil.RED, fill.on());
			}
		}
	}

	public static final class MobESP extends Module {
		private final BoolSetting animals = bool("Animals", false);

		public MobESP() {
			super("MobESP", Category.RENDER, "Boxes around hostile mobs (and optionally animals)");
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (Entity e : mc.world.getEntities()) {
				if (!(e instanceof LivingEntity) || e instanceof PlayerEntity) continue;
				if (Util.isHostile(e)) RenderUtil.box(lerpedBox(e, td), RenderUtil.ORANGE, false);
				else if (animals.on()) RenderUtil.box(lerpedBox(e, td), RenderUtil.GREEN, false);
			}
		}
	}

	public static final class ItemESP extends Module {
		public ItemESP() {
			super("ItemESP", Category.RENDER, "Boxes around dropped items");
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (Entity e : mc.world.getEntities()) if (e instanceof ItemEntity) RenderUtil.box(lerpedBox(e, td), RenderUtil.YELLOW, true);
		}
	}

	public static final class StorageESP extends Module {
		private final NumberSetting radius = num("Radius", 48, 8, 128, 1);
		private final BlockScan scan = new BlockScan(s -> {
			Block b = s.getBlock();
			return b == Blocks.CHEST || b == Blocks.TRAPPED_CHEST || b == Blocks.ENDER_CHEST || b == Blocks.BARREL || b instanceof ShulkerBoxBlock
				|| b == Blocks.HOPPER || b == Blocks.DISPENSER || b == Blocks.DROPPER;
		});

		public StorageESP() {
			super("StorageESP", Category.RENDER, "Highlights chests, ender chests, barrels, shulker boxes and hoppers");
		}

		@Override
		public void onTick() {
			scan.radius = radius.i();
			scan.tick();
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (BlockPos p : scan.results) {
				Block b = mc.world.getBlockState(p).getBlock();
				int c = b == Blocks.ENDER_CHEST ? RenderUtil.PURPLE : b instanceof ShulkerBoxBlock ? 0xFFFF70D0 : b == Blocks.TRAPPED_CHEST ? RenderUtil.RED
					: b == Blocks.BARREL ? 0xFFB07A3A : b == Blocks.CHEST ? RenderUtil.ORANGE : RenderUtil.CYAN;
				RenderUtil.block(p, c, true);
			}
		}

		@Override
		protected void onDisable() {
			scan.clear();
		}
	}

	public static final class Tracers extends Module {
		private final BoolSetting players = bool("Players", true);
		private final BoolSetting mobs = bool("Mobs", false);
		private final BoolSetting animals = bool("Animals", false);

		public Tracers() {
			super("Tracers", Category.RENDER, "Draws lines from your crosshair to entities");
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (Entity e : mc.world.getEntities()) {
				if (e == mc.player || e == mc.getCameraEntity() || !(e instanceof LivingEntity)) continue;
				boolean show = e instanceof PlayerEntity ? players.on() : Util.isHostile(e) ? mobs.on() : animals.on();
				if (!show) continue;
				int c = e instanceof PlayerEntity ? (Util.isFriend(e) ? RenderUtil.GREEN : RenderUtil.RED) : Util.isHostile(e) ? RenderUtil.ORANGE : RenderUtil.CYAN;
				Vec3d p = e.getLerpedPos(td).add(0, e.getHeight() / 2, 0);
				RenderUtil.tracer(p, c);
			}
		}
	}

	public static final class BaseFinder extends Module {
		public BaseFinder() {
			super("BaseFinder", Category.RENDER, "Scans loaded chunks for player bases (chests, ender chests, beds, farms, straight tunnels) and marks them red");
		}

		@Override
		protected void onEnable() {
			Scanner.I.start(new NameResolver.Query("base", s -> false, true));
		}

		@Override
		protected void onDisable() {
			if (Scanner.I.query() != null && Scanner.I.query().base()) Scanner.I.clear();
		}
	}

	public static final class Search extends Module {
		private final StringSetting blocks = str("Blocks", "diamond ore");
		private String last = "";

		public Search() {
			super("Search", Category.RENDER, "Finds the block you type here and highlights it in red (same engine as the AI finder)");
		}

		@Override
		public void onTick() {
			if (blocks.get().equals(last)) return;
			last = blocks.get();
			NameResolver.Query q = NameResolver.resolve(last);
			if (q != null) Scanner.I.start(q);
		}

		@Override
		protected void onDisable() {
			Scanner.I.clear();
			last = "";
		}
	}

	public static final class Trajectories extends Module {
		public Trajectories() {
			super("Trajectories", Category.RENDER, "Shows where arrows, pearls, snowballs and potions will land");
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			ItemStack s = mc.player.getMainHandStack();
			double speed, gravity;
			if (s.getItem() instanceof BowItem) {
				if (!mc.player.isUsingItem()) return;
				speed = BowItem.getPullProgress(mc.player.getItemUseTime()) * 3.0;
				gravity = 0.05;
			} else if (s.getItem() instanceof CrossbowItem) {
				speed = 3.15;
				gravity = 0.05;
			} else if (s.isOf(Items.ENDER_PEARL) || s.isOf(Items.SNOWBALL) || s.isOf(Items.EGG)) {
				speed = 1.5;
				gravity = 0.03;
			} else if (s.isOf(Items.SPLASH_POTION) || s.isOf(Items.LINGERING_POTION) || s.isOf(Items.EXPERIENCE_BOTTLE)) {
				speed = 0.5;
				gravity = 0.05;
			} else if (s.isOf(Items.TRIDENT)) {
				speed = 2.5;
				gravity = 0.05;
			} else return;
			Vec3d look = Vec3d.fromPolar(mc.player.getPitch(td), mc.player.getYaw(td));
			Vec3d pos = mc.player.getEyePos().add(look.multiply(0.3)).subtract(0, 0.1, 0);
			Vec3d vel = look.multiply(speed);
			for (int i = 0; i < 160; i++) {
				Vec3d next = pos.add(vel);
				BlockHitResult hit = mc.world.raycast(new RaycastContext(pos, next, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, mc.player));
				if (hit.getType() == HitResult.Type.BLOCK) {
					RenderUtil.line(pos, hit.getPos(), RenderUtil.CYAN);
					RenderUtil.box(new Box(hit.getPos().x - 0.2, hit.getPos().y - 0.2, hit.getPos().z - 0.2, hit.getPos().x + 0.2, hit.getPos().y + 0.2, hit.getPos().z + 0.2), RenderUtil.RED, true);
					return;
				}
				RenderUtil.line(pos, next, RenderUtil.CYAN);
				pos = next;
				vel = vel.multiply(0.99).subtract(0, gravity, 0);
			}
		}
	}

	public static final class HoleESP extends Module {
		private final NumberSetting radius = num("Radius", 8, 3, 16, 1);
		private final List<BlockPos> bedrock = new ArrayList<>();
		private final List<BlockPos> other = new ArrayList<>();
		private int timer;

		public HoleESP() {
			super("HoleESP", Category.RENDER, "Shows safe 1x1 holes (bedrock = green, other = yellow)");
		}

		@Override
		public void onTick() {
			if (timer-- > 0) return;
			timer = 10;
			bedrock.clear();
			other.clear();
			int r = radius.i();
			BlockPos c = mc.player.getBlockPos();
			for (BlockPos p : BlockPos.iterate(c.add(-r, -4, -r), c.add(r, 4, r))) {
				if (!mc.world.getBlockState(p).isAir() || !mc.world.getBlockState(p.up()).isAir()) continue;
				Block floor = mc.world.getBlockState(p.down()).getBlock();
				if (floor != Blocks.BEDROCK && floor != Blocks.OBSIDIAN) continue;
				boolean ok = true;
				boolean allBedrock = floor == Blocks.BEDROCK;
				for (Direction d : Direction.Type.HORIZONTAL) {
					Block b = mc.world.getBlockState(p.offset(d)).getBlock();
					if (b != Blocks.BEDROCK && b != Blocks.OBSIDIAN) ok = false;
					if (b != Blocks.BEDROCK) allBedrock = false;
				}
				if (ok) (allBedrock ? bedrock : other).add(p.toImmutable());
			}
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (BlockPos p : bedrock) RenderUtil.box(new Box(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 0.1, p.getZ() + 1), RenderUtil.GREEN, true);
			for (BlockPos p : other) RenderUtil.box(new Box(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 0.1, p.getZ() + 1), RenderUtil.YELLOW, true);
		}
	}

	public static final class MobSpawnESP extends Module {
		private final NumberSetting radius = num("Radius", 10, 4, 20, 1);
		private final List<BlockPos> dark = new ArrayList<>();
		private final List<BlockPos> night = new ArrayList<>();
		private int timer;

		public MobSpawnESP() {
			super("MobSpawnESP", Category.RENDER, "Marks places where hostile mobs can spawn (red = always, yellow = at night)");
		}

		@Override
		public void onTick() {
			if (timer-- > 0) return;
			timer = 20;
			dark.clear();
			night.clear();
			int r = radius.i();
			BlockPos c = mc.player.getBlockPos();
			for (BlockPos p : BlockPos.iterate(c.add(-r, -5, -r), c.add(r, 5, r))) {
				if (!mc.world.getBlockState(p).isAir() || !mc.world.getBlockState(p.up()).isAir()) continue;
				if (!mc.world.getBlockState(p.down()).isSideSolidFullSquare(mc.world, p.down(), Direction.UP)) continue;
				int block = mc.world.getLightLevel(LightType.BLOCK, p);
				if (block > 0) continue;
				int sky = mc.world.getLightLevel(LightType.SKY, p);
				(sky <= 0 ? dark : night).add(p.toImmutable());
			}
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (BlockPos p : dark) RenderUtil.box(new Box(p.getX() + 0.2, p.getY(), p.getZ() + 0.2, p.getX() + 0.8, p.getY() + 0.05, p.getZ() + 0.8), RenderUtil.RED, true);
			for (BlockPos p : night) RenderUtil.box(new Box(p.getX() + 0.2, p.getY(), p.getZ() + 0.2, p.getX() + 0.8, p.getY() + 0.05, p.getZ() + 0.8), RenderUtil.YELLOW, true);
		}
	}

	public static final class ChunkBorders extends Module {
		public ChunkBorders() {
			super("ChunkBorders", Category.RENDER, "Draws the borders of the current chunk and its 16-block sections");
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			int cx = mc.player.getBlockX() >> 4, cz = mc.player.getBlockZ() >> 4;
			double x0 = cx * 16, z0 = cz * 16;
			int bottom = mc.world.getBottomY(), top = mc.world.getTopY();
			RenderUtil.box(new Box(x0, bottom, z0, x0 + 16, top, z0 + 16), RenderUtil.YELLOW, false);
			int py = mc.player.getBlockY();
			for (int y = Math.max(bottom, ((py - 24) >> 4) << 4); y <= Math.min(top, py + 24); y += 16) {
				RenderUtil.box(new Box(x0, y, z0, x0 + 16, y, z0 + 16), 0xFF8080FF, false);
			}
		}
	}

	public static final class Waypoints extends Module {
		private final StringSetting points = str("Points", "");
		private final BoolSetting addHere = bool("Add Here", false);
		private final BoolSetting tracers = bool("Tracers", true);

		public Waypoints() {
			super("Waypoints", Category.RENDER, "Stores positions (toggle Add Here) and draws beacons + lines to them. Format: name:x,y,z;name:x,y,z");
		}

		@Override
		public void onTick() {
			if (addHere.on()) {
				addHere.set(false);
				BlockPos p = mc.player.getBlockPos();
				String cur = points.get();
				int n = cur.isEmpty() ? 1 : cur.split(";").length + 1;
				points.set((cur.isEmpty() ? "" : cur + ";") + "wp" + n + ":" + p.getX() + "," + p.getY() + "," + p.getZ());
				dev.nexus.render.Notifications.push("Waypoint saved", "wp" + n + " at " + p.toShortString(), dev.nexus.render.Notifications.OK);
			}
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (String entry : points.get().split(";")) {
				String[] kv = entry.split(":");
				if (kv.length != 2) continue;
				String[] xyz = kv[1].split(",");
				if (xyz.length != 3) continue;
				try {
					BlockPos p = new BlockPos(Integer.parseInt(xyz[0].trim()), Integer.parseInt(xyz[1].trim()), Integer.parseInt(xyz[2].trim()));
					RenderUtil.box(new Box(p.getX(), p.getY(), p.getZ(), p.getX() + 1, p.getY() + 40, p.getZ() + 1), RenderUtil.PURPLE, true);
					if (tracers.on()) RenderUtil.tracer(Vec3d.ofCenter(p), RenderUtil.PURPLE);
				} catch (NumberFormatException ignored) {
				}
			}
		}
	}

	public static final class Breadcrumbs extends Module {
		private final Deque<Vec3d> trail = new ArrayDeque<>();
		private int timer;

		public Breadcrumbs() {
			super("Breadcrumbs", Category.RENDER, "Draws the path you walked so you can find your way back");
		}

		@Override
		public void onTick() {
			if (timer++ % 4 == 0) {
				trail.add(mc.player.getPos());
				while (trail.size() > 500) trail.removeFirst();
			}
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			Vec3d prev = null;
			for (Vec3d p : trail) {
				if (prev != null) RenderUtil.line(prev, p, RenderUtil.CYAN);
				prev = p;
			}
		}

		@Override
		protected void onDisable() {
			trail.clear();
		}
	}

	public static final class NoWeather extends Module {
		public NoWeather() {
			super("NoWeather", Category.RENDER, "Removes rain and thunder visuals");
		}

		@Override
		public void onTick() {
			mc.world.setRainGradient(0f);
			mc.world.setThunderGradient(0f);
		}
	}

	public static final class NoBob extends Module {
		private boolean old;

		public NoBob() {
			super("NoBob", Category.RENDER, "Disables the view bobbing while walking");
		}

		@Override
		protected void onEnable() {
			old = mc.options.getBobView().getValue();
			mc.options.getBobView().setValue(false);
		}

		@Override
		protected void onDisable() {
			mc.options.getBobView().setValue(old);
		}
	}

	public static final class Zoom extends Module {
		private final NumberSetting level = num("Amount", 30, 30, 60, 1);
		private int old;

		public Zoom() {
			super("Zoom", Category.RENDER, "Zooms the camera in (lower value = more zoom)");
		}

		@Override
		protected void onEnable() {
			old = mc.options.getFov().getValue();
		}

		@Override
		public void onTick() {
			mc.options.getFov().setValue(level.i());
		}

		@Override
		protected void onDisable() {
			mc.options.getFov().setValue(old == 0 ? 70 : old);
		}
	}

	public static final class FovChanger extends Module {
		private final NumberSetting fov = num("Amount", 100, 30, 110, 1);
		private int old;

		public FovChanger() {
			super("FovChanger", Category.RENDER, "Sets a custom field of view");
		}

		@Override
		protected void onEnable() {
			old = mc.options.getFov().getValue();
		}

		@Override
		public void onTick() {
			mc.options.getFov().setValue(fov.i());
		}

		@Override
		protected void onDisable() {
			mc.options.getFov().setValue(old == 0 ? 70 : old);
		}
	}

	public static final class TimeChanger extends Module {
		private final NumberSetting time = num("Amount", 6000, 0, 24000, 250);

		public TimeChanger() {
			super("TimeChanger", Category.RENDER, "Changes the time of day on your screen (client-side only)");
		}

		@Override
		public void onTick() {
			mc.world.setTimeOfDay(time.i());
		}
	}

	public static final class BlockHighlight extends Module {
		public BlockHighlight() {
			super("BlockHighlight", Category.RENDER, "Outlines the block you are looking at");
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			if (mc.crosshairTarget instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK) RenderUtil.block(h.getBlockPos(), RenderUtil.CYAN, true);
		}
	}

	public static final class TargetESP extends Module {
		public TargetESP() {
			super("TargetESP", Category.RENDER, "Highlights the closest enemy in red");
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			LivingEntity t = Util.nearest(24, e -> Util.isTarget(e, true, true, false));
			if (t != null) {
				RenderUtil.box(lerpedBox(t, td), RenderUtil.RED, true);
				RenderUtil.tracer(t.getLerpedPos(td).add(0, t.getHeight() / 2, 0), RenderUtil.RED);
			}
		}
	}

	public static final class SpawnerESP extends Module {
		private final NumberSetting radius = num("Radius", 64, 16, 128, 1);
		private final BlockScan scan = new BlockScan(s -> s.isOf(Blocks.SPAWNER) || s.isOf(Blocks.TRIAL_SPAWNER));

		public SpawnerESP() {
			super("SpawnerESP", Category.RENDER, "Highlights monster spawners (and trial spawners) in red");
		}

		@Override
		public void onTick() {
			scan.radius = radius.i();
			scan.tick();
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (BlockPos p : scan.results) {
				RenderUtil.block(p, RenderUtil.RED, true);
				RenderUtil.tracer(Vec3d.ofCenter(p), RenderUtil.RED);
			}
		}

		@Override
		protected void onDisable() {
			scan.clear();
		}
	}

	public static final class BedESP extends Module {
		private final NumberSetting radius = num("Radius", 48, 16, 128, 1);
		private final BlockScan scan = new BlockScan(s -> s.isIn(BlockTags.BEDS));

		public BedESP() {
			super("BedESP", Category.RENDER, "Highlights beds (a sign of a nearby base or village)");
		}

		@Override
		public void onTick() {
			scan.radius = radius.i();
			scan.tick();
		}

		@Override
		public void onRender3D(MatrixStack ms, float td) {
			for (BlockPos p : scan.results) RenderUtil.block(p, 0xFFFF5070, true);
		}

		@Override
		protected void onDisable() {
			scan.clear();
		}
	}

	static boolean unused(BaseDetector d, Predicate<BlockState> p, MathHelper h) {
		return d == null && p == null && h == null;
	}
}
