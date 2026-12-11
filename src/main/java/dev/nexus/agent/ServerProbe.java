package dev.nexus.agent;

import dev.nexus.NexusClient;
import net.minecraft.client.MinecraftClient;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Safely probes a server for useful commands. One command at a time, 7-11 seconds apart, a hard cap of
 * 8 commands per session and an automatic pause if the server answers with an anti-spam warning.
 * The result (which commands exist / are permitted) is kept in {@link #result}.
 */
public final class ServerProbe {
	private static final List<String> RECENT = new CopyOnWriteArrayList<>();
	private static final String[] NEGATIVE = {
		"unknown command", "unknown or incomplete", "no permission", "do not have permission", "don't have permission",
		"not have permission", "unbekannter befehl", "commande inconnue", "comando desconocido", "does not exist",
		"unknown subcommand", "نامعتبر", "دسترسی ندارید", "اجازه ندارید"
	};
	private static final String[] SPAM = {"spam", "too fast", "slow down", "cooldown", "please wait", "wait before"};

	public final Map<String, String> result = new LinkedHashMap<>();
	private final Deque<String> queue = new ArrayDeque<>();
	private final Random rnd = new Random();
	private long nextAt;
	private String waiting;
	private long waitingSince;
	private int mark;
	private boolean started;
	private boolean done;
	private int sent;

	/** Called for every chat / system message that arrives. */
	public static List<String> recent() {
		return new ArrayList<>(RECENT);
	}

	public static void onMessage(String text) {
		RECENT.add(text);
		while (RECENT.size() > 60) RECENT.remove(0);
	}

	public boolean isDone() {
		return done;
	}

	public void begin(boolean includeTeleports) {
		queue.clear();
		result.clear();
		queue.add("help");
		queue.add("rules");
		queue.add("stats");
		queue.add("balance");
		if (includeTeleports) {
			queue.add("warp");
			queue.add("spawn");
			queue.add("rtp");
		}
		started = true;
		done = false;
		sent = 0;
		waiting = null;
		nextAt = System.currentTimeMillis() + 3500;
	}

	public boolean supports(String cmd) {
		String r = result.get(cmd);
		return r != null && r.startsWith("ok");
	}

	/** @return a short status line when something happened, otherwise null */
	public String tick() {
		if (!started || done) return null;
		MinecraftClient mc = MinecraftClient.getInstance();
		if (mc.getNetworkHandler() == null) return null;
		long now = System.currentTimeMillis();

		if (waiting != null) {
			List<String> fresh = new ArrayList<>(RECENT.subList(Math.min(mark, RECENT.size()), RECENT.size()));
			boolean negative = false, spam = false, any = !fresh.isEmpty();
			for (String m : fresh) {
				String l = m.toLowerCase();
				for (String n : NEGATIVE) if (l.contains(n)) negative = true;
				for (String s : SPAM) if (l.contains(s)) spam = true;
			}
			if (now - waitingSince > 4000 || negative || spam) {
				String cmd = waiting;
				waiting = null;
				String status = negative ? "denied/unknown" : any ? "ok (answered)" : "no answer";
				result.put(cmd, status);
				nextAt = now + (spam ? 60000 : 7000 + rnd.nextInt(4000));
				if (queue.isEmpty()) done = true;
				return "/" + cmd + " -> " + status;
			}
			return null;
		}
		if (queue.isEmpty()) {
			done = true;
			return null;
		}
		if (now < nextAt || sent >= 8) {
			if (sent >= 8) done = true;
			return null;
		}
		String cmd = queue.poll();
		mark = RECENT.size();
		waiting = cmd;
		waitingSince = now;
		sent++;
		NexusClient.LOGGER.info("[Nexus agent] probing /{}", cmd);
		mc.getNetworkHandler().sendChatCommand(cmd);
		return null;
	}
}
