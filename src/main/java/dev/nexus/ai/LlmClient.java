package dev.nexus.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.nexus.NexusClient;
import dev.nexus.config.NexusConfig;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Optional OpenAI-compatible chat endpoint (OpenAI, OpenRouter, LM Studio, Ollama's /v1 API ...).
 * Disabled by default - the mod is fully functional offline with the built-in engine.
 */
public final class LlmClient {
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private LlmClient() {
	}

	public static boolean available() {
		NexusConfig c = NexusConfig.get();
		return c.llmEnabled && c.llmEndpoint != null && !c.llmEndpoint.isBlank();
	}

	/** Sends the conversation asynchronously; the future completes with the assistant text or fails. */
	public static CompletableFuture<String> ask(String system, List<Brain.Msg> history, String user) {
		NexusConfig c = NexusConfig.get();
		JsonArray messages = new JsonArray();
		JsonObject sys = new JsonObject();
		sys.addProperty("role", "system");
		sys.addProperty("content", system);
		messages.add(sys);
		int from = Math.max(0, history.size() - 8);
		for (int i = from; i < history.size(); i++) {
			Brain.Msg m = history.get(i);
			JsonObject o = new JsonObject();
			o.addProperty("role", m.user() ? "user" : "assistant");
			o.addProperty("content", m.text());
			messages.add(o);
		}
		JsonObject u = new JsonObject();
		u.addProperty("role", "user");
		u.addProperty("content", user);
		messages.add(u);

		JsonObject body = new JsonObject();
		body.addProperty("model", c.llmModel);
		body.add("messages", messages);
		body.addProperty("temperature", 0.4);

		HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create(c.llmEndpoint))
			.timeout(Duration.ofSeconds(45))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body.toString()));
		if (c.llmKey != null && !c.llmKey.isBlank()) rb.header("Authorization", "Bearer " + c.llmKey);

		return HTTP.sendAsync(rb.build(), HttpResponse.BodyHandlers.ofString()).thenApply(resp -> {
			if (resp.statusCode() / 100 != 2) {
				throw new IllegalStateException("HTTP " + resp.statusCode() + ": " + trim(resp.body()));
			}
			JsonObject json = JsonParser.parseString(resp.body()).getAsJsonObject();
			return json.getAsJsonArray("choices").get(0).getAsJsonObject().getAsJsonObject("message").get("content").getAsString().trim();
		}).whenComplete((r, ex) -> {
			if (ex != null) NexusClient.LOGGER.warn("LLM request failed: {}", ex.toString());
		});
	}

	private static String trim(String s) {
		return s.length() > 160 ? s.substring(0, 160) + "..." : s;
	}
}
