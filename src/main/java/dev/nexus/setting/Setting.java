package dev.nexus.setting;

import com.google.gson.JsonElement;

/** Base class of every configurable value that a module exposes in the ClickGUI. */
public abstract class Setting<T> {
	public final String name;
	protected T value;
	protected final T defaultValue;

	protected Setting(String name, T defaultValue) {
		this.name = name;
		this.value = defaultValue;
		this.defaultValue = defaultValue;
	}

	public T get() {
		return value;
	}

	public void set(T v) {
		this.value = v;
	}

	public void reset() {
		this.value = defaultValue;
	}

	public abstract JsonElement save();

	public abstract void load(JsonElement element);
}
