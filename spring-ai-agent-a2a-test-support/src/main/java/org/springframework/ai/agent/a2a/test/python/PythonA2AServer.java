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

import java.time.Duration;
import java.util.List;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.MountableFile;

/**
 * A Python A2A server running in a container, for a Spring AI A2A client to talk to. It
 * is deterministic, so that tests can assert exact answers, and understands these
 * prompts:
 * <ul>
 * <li>{@code remember <value>} stores the value for the context and answers {@code OK},
 * and {@code recall} answers the value stored for the context;</li>
 * <li>{@code what is <a> + <b>?} answers the sum;</li>
 * <li>{@code birthday <name>} interrupts the task with the question
 * {@code How old is <name> turning?}, and the next message of the task, the age, makes it
 * answer {@code <name> is <age>};</li>
 * <li>{@code wait} keeps the task running until it is cancelled, and {@code cancelled}
 * answers how many tasks the server was asked to cancel;</li>
 * <li>anything else is answered with {@code Hello, <prompt>}.</li>
 * </ul>
 *
 * @author Ilayaperumal Gopinathan
 */
public final class PythonA2AServer implements AutoCloseable {

	private static final int PORT = 9999;

	private final GenericContainer<?> container;

	private final AgentCard agentCard;

	/**
	 * Start the server and wait until it serves its agent card.
	 */
	public PythonA2AServer() {
		this.container = new GenericContainer<>(PythonA2AImage.get()).withExposedPorts(PORT)
			.withCopyFileToContainer(MountableFile.forClasspathResource("python/a2a_server.py"), "/app/a2a_server.py")
			.withCommand("python", "/app/a2a_server.py")
			.waitingFor(Wait.forHttp("/.well-known/agent-card.json").forPort(PORT))
			.withStartupTimeout(Duration.ofMinutes(3));
		this.container.start();
		String url = "http://" + this.container.getHost() + ":" + this.container.getMappedPort(PORT) + "/";
		// The card names the port inside the container: point it to the mapped one
		this.agentCard = AgentCard.builder(A2A.getAgentCard(url))
			.supportedInterfaces(List.of(new AgentInterface("JSONRPC", url)))
			.build();
	}

	/**
	 * The agent card of the server, with the URL clients outside of the container reach
	 * it at.
	 */
	public AgentCard agentCard() {
		return this.agentCard;
	}

	@Override
	public void close() {
		this.container.stop();
	}

}
