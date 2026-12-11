package dev.nexus.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.Arrays;
import java.util.List;

public class ModeSetting extends Setting<String> {
	public final List<String> options;

	public ModeSetting(String name, String def, String... options) {
		super(name, def);
		this.options = Arrays.asList(options);
	}

	public boolean is(String s) {
		return value.equalsIgnoreCase(s);
	}

	public void cycle(int dir) {
		int idx = options.indexOf(value);
		idx = Math.floorMod(idx + dir, options.size());
		value = options.get(idx);
	}

	@Override
	public JsonElement save() {
		return new JsonPrimitive(value);
	}

	@Override
	public void load(JsonElement e) {
		if (e != null && e.isJsonPrimitive() && options.contains(e.getAsString())) value = e.getAsString();
	}
}
