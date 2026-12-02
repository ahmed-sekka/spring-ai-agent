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

package org.springframework.ai.agent.integration;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.spec.AgentCard;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.ai.agent.a2a.server.ConvertingAgent;
import org.springframework.ai.agent.a2a.test.agent.TestAgents;
import org.springframework.ai.agent.a2a.test.python.PythonA2A;
import org.springframework.ai.agent.a2a.test.python.PythonA2AClient;
import org.springframework.ai.agent.a2a.test.server.A2AJsonRpcTestServer;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Python A2A client, running in a container, talks to a Spring AI agent served as an
 * A2A server. The agents are deterministic, so the answers are asserted exactly. The
 * tests that need the client are skipped without Docker.
 *
 * @author Ilayaperumal Gopinathan
 * @see PythonClientToClaudeCodeAgentTests
 */
class PythonClientToSpringServerTests {

	private static PythonA2AClient client;

	@BeforeAll
	static void startPythonClient() {
		// Not all the tests need Docker
		if (PythonA2A.isDockerAvailable()) {
			client = new PythonA2AClient();
		}
	}

	@AfterAll
	static void stopPythonClient() {
		if (client != null) {
			client.close();
		}
	}

	@Test
	void agentCardDescribesTheAgent() throws Exception {
		try (A2AJsonRpcTestServer server = serve(TestAgents.birthdayAgent(), "localhost")) {
			AgentCard card = A2A.getAgentCard("http://localhost:" + server.port());

			assertThat(card.name()).isNotBlank();
			assertThat(card.supportedInterfaces()).isNotEmpty();
		}
	}

	@Test
	void pythonClientResumesAnInterruptedSpringAgent() throws Exception {
		Assumptions.assumeTrue(client != null, "Docker is not available");

		try (A2AJsonRpcTestServer server = serve(TestAgents.birthdayAgent(), "host.docker.internal")) {
			PythonA2AClient.Result result = client.run(server, "resume", "Ann", "42");

			assertThat(result.question()).isEqualTo("How old is Ann turning?");
			assertThat(result.answers()).containsExactly("Ann is 42");
		}
	}

	@Test
	void pythonClientCancelsARunningSpringAgent() throws Exception {
		Assumptions.assumeTrue(client != null, "Docker is not available");
		CountDownLatch interrupted = new CountDownLatch(1);

		try (A2AJsonRpcTestServer server = serve(TestAgents.blockingAgent(new CountDownLatch(1), interrupted),
				"host.docker.internal")) {
			PythonA2AClient.Result result = client.run(server, "cancel", "wait");

			assertThat(result.canceled()).isEqualTo("TASK_STATE_CANCELED");
			assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
		}
	}

	/**
	 * Serve the agent, which can be resumed if it interrupts itself.
	 */
	private static A2AJsonRpcTestServer serve(Agent<String, String> agent, String host) throws Exception {
		var served = ConvertingAgent.builder(agent).enable(new CheckpointFeature()).build();
		return new A2AJsonRpcTestServer(new AgentExecutorAdapter(served), host);
	}

}
