package dev.nexus.agent;

/** A long running autonomous task executed by the {@link AgentEngine}. */
public interface Goal {
	enum Result { RUNNING, DONE, FAILED }

	String title();

	/** Short, human readable progress line for the UI. */
	String status();

	void start(AgentEngine engine);

	/** Called every client tick (controls are collected in {@link Controls}). */
	Result tick(AgentEngine engine);

	void stop();
}
