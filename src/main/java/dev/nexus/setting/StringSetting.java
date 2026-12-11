package dev.nexus.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;

/** Free text setting (e.g. the comma separated block list of the Auto Miner). */
public class StringSetting extends Setting<String> {
	public StringSetting(String name, String def) {
		super(name, def);
	}

	/** Splits a "a, b ; c" style list into trimmed lower-case tokens. */
	public List<String> list() {
		List<String> out = new ArrayList<>();
		for (String s : value.split("[,;\\n]")) {
			String t = s.trim().toLowerCase();
			if (!t.isEmpty()) out.add(t);
		}
		return out;
	}

	@Override
	public JsonElement save() {
		return new JsonPrimitive(value);
	}

	@Override
	public void load(JsonElement e) {
		if (e != null && e.isJsonPrimitive()) value = e.getAsString();
	}
}
