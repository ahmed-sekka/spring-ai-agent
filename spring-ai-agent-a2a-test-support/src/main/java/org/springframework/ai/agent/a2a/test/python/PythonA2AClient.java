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

package org.springframework.ai.agent.a2a.test.python;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.MountableFile;

import org.springframework.ai.agent.a2a.test.server.A2AJsonRpcTestServer;

/**
 * A Python A2A client running in a container, talking to an {@link A2AJsonRpcTestServer}
 * running in the JVM. The container is started once, for all the runs. A run sends its
 * prompts and prints what it receives, which {@link Result} reads. The scenarios are:
 * <ul>
 * <li>{@code ask <prompt>...} sends each prompt, as the messages of one context;</li>
 * <li>{@code resume <prompt> <answer>} sends a prompt that interrupts the task with a
 * question, then resumes the task with the answer;</li>
 * <li>{@code cancel <prompt>} sends a prompt that keeps the task running, and cancels the
 * task once it is known.</li>
 * </ul>
 *
 * @author Ilayaperumal Gopinathan
 */
public final class PythonA2AClient implements AutoCloseable {

	private final GenericContainer<?> container;

	/**
	 * Start the container the client runs in, which stays up until it is closed so that
	 * all the runs of a test class share it. Each {@link #run run} is a new Python
	 * process.
	 */
	public PythonA2AClient() {
		this.container = new GenericContainer<>(PythonA2AImage.get())
			.withExtraHost("host.docker.internal", "host-gateway")
			.withCopyFileToContainer(MountableFile.forClasspathResource("python/a2a_client.py"), "/app/a2a_client.py")
			.withCommand("sleep", "infinity");
		this.container.start();
	}

	/**
	 * Run the client against the server with the given scenario, and its arguments, and
	 * wait for it to end.
	 * @throws IllegalStateException if the client fails
	 */
	public Result run(A2AJsonRpcTestServer server, String... scenario) {
		List<String> command = new ArrayList<>(
				List.of("python", "/app/a2a_client.py", "http://host.docker.internal:" + server.port()));
		command.addAll(List.of(scenario));
		try {
			ExecResult result = this.container.execInContainer(command.toArray(String[]::new));
			String logs = result.getStdout() + result.getStderr();
			if (result.getExitCode() != 0) {
				throw new IllegalStateException(
						"The Python client failed (exit " + result.getExitCode() + "):\n" + logs);
			}
			return new Result(logs);
		}
		catch (IOException ex) {
			throw new IllegalStateException("Cannot run the Python client", ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while running the Python client", ex);
		}
	}

	@Override
	public void close() {
		this.container.stop();
	}

	/**
	 * What a run of the client printed.
	 *
	 * @param logs the whole output
	 */
	public record Result(String logs) {

		/**
		 * The answers received, one per prompt that was answered.
		 */
		public List<String> answers() {
			return lines("ANSWER: ");
		}

		/**
		 * The question the task was interrupted with, or {@code null} if it was not.
		 */
		public @Nullable String question() {
			return lines("QUESTION: ").stream().findFirst().orElse(null);
		}

		/**
		 * The state of the task after the client cancelled it, or {@code null} if it did
		 * not.
		 */
		public @Nullable String canceled() {
			return lines("CANCELED: ").stream().findFirst().orElse(null);
		}

		private List<String> lines(String prefix) {
			return this.logs.lines()
				.filter(line -> line.startsWith(prefix))
				.map(line -> line.substring(prefix.length()))
				.toList();
		}

	}

}
