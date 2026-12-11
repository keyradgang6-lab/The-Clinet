package dev.nexus.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.nexus.NexusClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Persistent configuration (.minecraft/config/nexus.json). */
public final class NexusConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("nexus.json");
	private static NexusConfig instance = new NexusConfig();
	private static boolean dirty;
	private static long lastSave;

	// ---- general
	public String language = "en";

	// ---- optional LLM endpoint (OpenAI compatible /v1/chat/completions). Works fully offline when disabled.
	public boolean llmEnabled = false;
	public boolean llmPreferred = false;
	public String llmEndpoint = "https://api.openai.com/v1/chat/completions";
	public String llmKey = "";
	public String llmModel = "gpt-4o-mini";

	// ---- scanner
	/** Horizontal radius in chunks for the throttled scanner (clamped to the loaded view distance). */
	public int scanChunkRadius = 10;
	public int maxResults = 800;

	// ---- agent
	public boolean probeCommands = true;
	public boolean probeTeleportCommands = true;

	// ---- gui
	public Map<String, double[]> panels = new HashMap<>();
	public List<String> friends = new ArrayList<>();
	public JsonObject modules = new JsonObject();

	private NexusConfig() {
	}

	public static NexusConfig get() {
		return instance;
	}

	public static void markDirty() {
		dirty = true;
	}

	public static void load() {
		try {
			if (Files.exists(FILE)) {
				String json = Files.readString(FILE, StandardCharsets.UTF_8);
				NexusConfig loaded = GSON.fromJson(json, NexusConfig.class);
				if (loaded != null) instance = loaded;
			}
		} catch (Exception e) {
			NexusClient.LOGGER.error("Could not read nexus.json, using defaults", e);
		}
		if (instance.panels == null) instance.panels = new HashMap<>();
		if (instance.friends == null) instance.friends = new ArrayList<>();
		if (instance.modules == null) instance.modules = new JsonObject();
	}

	public static void save() {
		try {
			NexusClient.modules.saveToConfig();
			Files.createDirectories(FILE.getParent());
			Files.writeString(FILE, GSON.toJson(instance), StandardCharsets.UTF_8);
			dirty = false;
			lastSave = System.currentTimeMillis();
		} catch (IOException e) {
			NexusClient.LOGGER.error("Could not write nexus.json", e);
		}
	}

	/** Called every tick; writes at most every 10 seconds. */
	public static void autosave() {
		if (dirty && System.currentTimeMillis() - lastSave > 10_000) save();
	}
}
