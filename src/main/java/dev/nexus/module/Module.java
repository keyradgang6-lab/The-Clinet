package dev.nexus.module;

import dev.nexus.NexusClient;
import dev.nexus.config.NexusConfig;
import dev.nexus.setting.BoolSetting;
import dev.nexus.setting.ModeSetting;
import dev.nexus.setting.NumberSetting;
import dev.nexus.setting.Setting;
import dev.nexus.setting.StringSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Base class of every feature. A module owns its settings and reacts to the hooks below.
 * Hooks are only called while the module is enabled and a world is loaded.
 */
public abstract class Module {
	protected static final MinecraftClient mc = MinecraftClient.getInstance();

	public final String name;
	public final String description;
	public final Category category;
	public final List<Setting<?>> settings = new ArrayList<>();

	private boolean enabled;
	/** GLFW key code, -1 = unbound. */
	public int keybind = -1;
	public boolean showInList = true;
	/** Smooth 0..1 animation value used by the ClickGUI. */
	public float guiAnim;
	public boolean guiExpanded;

	protected Module(String name, Category category, String description) {
		this.name = name;
		this.category = category;
		this.description = description;
	}

	// ------------------------------------------------------------------ state
	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean value) {
		if (enabled == value) return;
		enabled = value;
		try {
			if (value) onEnable();
			else onDisable();
		} catch (Throwable t) {
			NexusClient.LOGGER.error("Module {} failed during {}", name, value ? "enable" : "disable", t);
		}
		NexusConfig.markDirty();
		if (dev.nexus.module.impl.MiscModules.ToggleToasts.active && this.category != Category.HUD) {
			dev.nexus.render.Notifications.push(name, value ? "ON" : "OFF", value ? dev.nexus.render.Notifications.OK : dev.nexus.render.Notifications.INFO);
		}
	}

	public void toggle() {
		setEnabled(!enabled);
	}

	protected boolean ready() {
		return mc.player != null && mc.world != null;
	}

	// ------------------------------------------------------------------ hooks
	protected void onEnable() {
	}

	protected void onDisable() {
	}

	public void onTick() {
	}

	public void onRender3D(MatrixStack matrices, float tickDelta) {
	}

	public void onRender2D(DrawContext context, float tickDelta) {
	}

	/** Optional text appended in the HUD array list. */
	public String hudInfo() {
		return null;
	}

	// --------------------------------------------------------------- settings
	protected BoolSetting bool(String n, boolean def) {
		BoolSetting s = new BoolSetting(n, def);
		settings.add(s);
		return s;
	}

	protected NumberSetting num(String n, double def, double min, double max, double step) {
		NumberSetting s = new NumberSetting(n, def, min, max, step);
		settings.add(s);
		return s;
	}

	protected ModeSetting mode(String n, String def, String... options) {
		ModeSetting s = new ModeSetting(n, def, options);
		settings.add(s);
		return s;
	}

	protected StringSetting str(String n, String def) {
		StringSetting s = new StringSetting(n, def);
		settings.add(s);
		return s;
	}
}
