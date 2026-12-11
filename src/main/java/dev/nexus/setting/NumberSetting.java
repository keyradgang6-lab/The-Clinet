package dev.nexus.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

public class NumberSetting extends Setting<Double> {
	public final double min;
	public final double max;
	public final double step;

	public NumberSetting(String name, double def, double min, double max, double step) {
		super(name, def);
		this.min = min;
		this.max = max;
		this.step = step;
	}

	public double d() {
		return value;
	}

	public float f() {
		return value.floatValue();
	}

	public int i() {
		return (int) Math.round(value);
	}

	@Override
	public void set(Double v) {
		double x = Math.max(min, Math.min(max, v));
		if (step > 0) x = Math.round(x / step) * step;
		// kill floating point noise (0.30000000000000004)
		this.value = Math.round(x * 10000.0) / 10000.0;
	}

	public boolean isInteger() {
		return step >= 1.0 && step == Math.floor(step);
	}

	@Override
	public JsonElement save() {
		return new JsonPrimitive(value);
	}

	@Override
	public void load(JsonElement e) {
		if (e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber()) set(e.getAsDouble());
	}
}
