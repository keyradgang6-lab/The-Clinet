package dev.nexus.module;

import com.google.gson.JsonObject;
import dev.nexus.NexusClient;
import dev.nexus.config.NexusConfig;
import dev.nexus.module.impl.CombatModules;
import dev.nexus.module.impl.ExploitModules;
import dev.nexus.module.impl.HudModules;
import dev.nexus.module.impl.MiscModules;
import dev.nexus.module.impl.MovementModules;
import dev.nexus.module.impl.PlayerModules;
import dev.nexus.module.impl.RenderModules;
import dev.nexus.module.impl.WorldModules;
import dev.nexus.setting.Setting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.math.MatrixStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Registry + dispatcher for all modules. */
public final class ModuleManager {
	private final List<Module> modules = new ArrayList<>();
	private final Map<String, Module> byName = new LinkedHashMap<>();
	private final Map<Module, Boolean> keyDown = new HashMap<>();
	/** Modules saved as enabled: switched on when the first world is joined (options / player exist then). */
	private final List<Module> pending = new ArrayList<>();

	public void init() {
		add(CombatModules.all());
		add(MovementModules.all());
		add(RenderModules.all());
		add(PlayerModules.all());
		add(WorldModules.all());
		add(ExploitModules.all());
		add(MiscModules.all());
		add(HudModules.all());
		loadFromConfig();
		NexusClient.LOGGER.info("Nexus: registered {} modules", modules.size());
	}

	private void add(List<Module> list) {
		for (Module m : list) {
			if (byName.containsKey(m.name.toLowerCase())) {
				throw new IllegalStateException("Duplicate module name: " + m.name);
			}
			modules.add(m);
			byName.put(m.name.toLowerCase(), m);
		}
	}

	public List<Module> all() {
		return modules;
	}

	public List<Module> in(Category c) {
		List<Module> out = new ArrayList<>();
		for (Module m : modules) if (m.category == c) out.add(m);
		return out;
	}

	public Module byName(String name) {
		return byName.get(name.toLowerCase());
	}

	@SuppressWarnings("unchecked")
	public <T extends Module> T get(Class<T> type) {
		for (Module m : modules) if (m.getClass() == type) return (T) m;
		throw new IllegalArgumentException("Module not registered: " + type);
	}

	public boolean isOn(Class<? extends Module> type) {
		for (Module m : modules) if (m.getClass() == type) return m.isEnabled();
		return false;
	}

	public void disableAll() {
		for (Module m : modules) m.setEnabled(false);
	}

	// ------------------------------------------------------------- dispatching
	public void tick() {
		MinecraftClient mc = MinecraftClient.getInstance();
		pollKeybinds(mc);
		if (mc.player == null || mc.world == null) return;
		if (!pending.isEmpty()) {
			for (Module m : pending) m.setEnabled(true);
			pending.clear();
		}
		for (Module m : modules) {
			if (!m.isEnabled()) continue;
			try {
				m.onTick();
			} catch (Throwable t) {
				NexusClient.LOGGER.error("Module {} crashed in onTick - disabling it", m.name, t);
				m.setEnabled(false);
			}
		}
	}

	public void render3D(MatrixStack ms, float td) {
		for (Module m : modules) {
			if (!m.isEnabled()) continue;
			try {
				m.onRender3D(ms, td);
			} catch (Throwable t) {
				NexusClient.LOGGER.error("Module {} crashed in render3D - disabling it", m.name, t);
				m.setEnabled(false);
			}
		}
	}

	public void render2D(DrawContext ctx, float td) {
		for (Module m : modules) {
			if (!m.isEnabled()) continue;
			try {
				m.onRender2D(ctx, td);
			} catch (Throwable t) {
				NexusClient.LOGGER.error("Module {} crashed in render2D - disabling it", m.name, t);
				m.setEnabled(false);
			}
		}
	}

	private void pollKeybinds(MinecraftClient mc) {
		if (mc.currentScreen != null || mc.getWindow() == null) return;
		long handle = mc.getWindow().getHandle();
		for (Module m : modules) {
			if (m.keybind < 0) continue;
			boolean down = InputUtil.isKeyPressed(handle, m.keybind);
			boolean was = keyDown.getOrDefault(m, false);
			if (down && !was) m.toggle();
			keyDown.put(m, down);
		}
	}

	// ----------------------------------------------------------- persistence
	private void loadFromConfig() {
		JsonObject root = NexusConfig.get().modules;
		for (Module m : modules) {
			if (!root.has(m.name) || !root.get(m.name).isJsonObject()) continue;
			JsonObject o = root.getAsJsonObject(m.name);
			if (o.has("key")) m.keybind = o.get("key").getAsInt();
			if (o.has("list")) m.showInList = o.get("list").getAsBoolean();
			if (o.has("settings") && o.get("settings").isJsonObject()) {
				JsonObject so = o.getAsJsonObject("settings");
				for (Setting<?> s : m.settings) if (so.has(s.name)) s.load(so.get(s.name));
			}
			if (o.has("enabled") && o.get("enabled").getAsBoolean()) pending.add(m);
		}
	}

	public void saveToConfig() {
		JsonObject root = new JsonObject();
		for (Module m : modules) {
			JsonObject o = new JsonObject();
			o.addProperty("enabled", m.isEnabled());
			o.addProperty("key", m.keybind);
			o.addProperty("list", m.showInList);
			JsonObject so = new JsonObject();
			for (Setting<?> s : m.settings) so.add(s.name, s.save());
			o.add("settings", so);
			root.add(m.name, o);
		}
		NexusConfig.get().modules = root;
	}
}
