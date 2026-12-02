/*
 * Copyright 2023-present the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.springframework.ai.agent.a2a.test.claude;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.core.ParameterizedTypeReference;

/**
 * An agent answering with the local {@code claude} CLI, run once per input as
 * {@code claude -p <input> --output-format json}. The session of the run is a Claude
 * session, so that the messages of one session see each other. Serve it with
 * {@code ConvertingAgent} to get a claude-a2a like A2A server.
 * <p>
 * Interrupting the thread of the run, which is how an agent run is cancelled, kills the
 * process.
 *
 * @author Ilayaperumal Gopinathan
 */
public final class ClaudeCodeAgent extends AbstractAgent<String, String> {

	private final String executable;

	private final @Nullable Path workingDirectory;

	private final List<String> arguments;

	private final Duration timeout;

	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	/**
	 * The sessions already known to Claude, which are resumed instead of created.
	 */
	private final Set<String> startedSessions = ConcurrentHashMap.newKeySet();

	private ClaudeCodeAgent(Builder builder) {
		super("claude", "Answers with the local claude CLI", new ParameterizedTypeReference<String>() {
		}, new ParameterizedTypeReference<String>() {
		}, Map.of(), ExecutionPipeline.builder().build());
		this.executable = builder.executable;
		this.workingDirectory = builder.workingDirectory;
		this.arguments = List.copyOf(builder.arguments);
		this.timeout = builder.timeout;
	}

	/**
	 * Create a builder, for the {@code claude} command by default.
	 */
	public static Builder builder() {
		return new Builder();
	}

	/**
	 * Whether the {@code claude} command can be run, so that tests can be skipped without
	 * it.
	 */
	public static boolean isInstalled() {
		try {
			return new ProcessBuilder("claude", "--version").redirectErrorStream(true).start().waitFor() == 0;
		}
		catch (IOException ex) {
			return false;
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	@Override
	protected String execute(String input, ExecutionContext context) {
		String session = context.getRunId().sessionId();
		boolean resume = !this.startedSessions.add(session);
		String claudeSession = UUID.nameUUIDFromBytes(session.getBytes(StandardCharsets.UTF_8)).toString();

		List<String> command = new ArrayList<>();
		command.add(this.executable);
		command.addAll(List.of(resume ? "--resume" : "--session-id", claudeSession));
		command.addAll(this.arguments);
		command.addAll(List.of("-p", input, "--output-format", "json"));

		context.getConversation().appendMessages(context, List.of(new UserMessage(input)));
		String answer;
		try {
			answer = run(command);
		}
		catch (RuntimeException ex) {
			if (!resume) {
				this.startedSessions.remove(session);
			}
			throw ex;
		}
		context.getConversation().appendMessages(context, List.of(new AssistantMessage(answer)));
		return answer;
	}

	private String run(List<String> command) {
		ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
		if (this.workingDirectory != null) {
			builder.directory(this.workingDirectory.toFile());
		}
		Process process;
		try {
			process = builder.start();
			// claude waits for input on a stdin that stays open
			process.getOutputStream().close();
		}
		catch (IOException ex) {
			throw new IllegalStateException("Cannot run '" + this.executable + "'", ex);
		}
		CompletableFuture<String> output = CompletableFuture.supplyAsync(() -> {
			try {
				return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			}
			catch (IOException ex) {
				return "";
			}
		});
		try {
			if (!process.waitFor(this.timeout.toMillis(), TimeUnit.MILLISECONDS)) {
				throw new IllegalStateException("claude did not answer within " + this.timeout);
			}
			return parse(process.exitValue(), output.join());
		}
		catch (InterruptedException ex) {
			// The run is cancelled, so what we throw is not looked at
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while waiting for claude", ex);
		}
		finally {
			process.destroyForcibly();
		}
	}

	/**
	 * The result is the last JSON line: the CLI may print warnings before it.
	 */
	private String parse(int exitValue, String output) {
		String json = output.lines()
			.filter(line -> line.startsWith("{"))
			.reduce((first, second) -> second)
			.orElse(null);
		JsonNode node = (json != null) ? this.jsonMapper.readTree(json) : null;
		if (exitValue != 0 || node == null || node.path("is_error").asBoolean() || !node.has("result")) {
			throw new IllegalStateException("claude failed (exit " + exitValue + "): " + output.strip());
		}
		return node.get("result").asString();
	}

	/**
	 * Builder of a {@link ClaudeCodeAgent}.
	 */
	public static final class Builder {

		private String executable = "claude";

		private @Nullable Path workingDirectory;

		private final List<String> arguments = new ArrayList<>();

		private Duration timeout = Duration.ofMinutes(2);

		private Builder() {
		}

		/**
		 * The command to run, {@code claude} by default.
		 */
		public Builder executable(String executable) {
			this.executable = executable;
			return this;
		}

		/**
		 * The directory the command runs in, the one of the JVM by default.
		 */
		public Builder workingDirectory(Path workingDirectory) {
			this.workingDirectory = workingDirectory;
			return this;
		}

		/**
		 * An additional argument of the command, like {@code --model}.
		 */
		public Builder argument(String argument) {
			this.arguments.add(argument);
			return this;
		}

		/**
		 * How long to wait for an answer, two minutes by default.
		 */
		public Builder timeout(Duration timeout) {
			this.timeout = timeout;
			return this;
		}

		public ClaudeCodeAgent build() {
			return new ClaudeCodeAgent(this);
		}

	}

}
