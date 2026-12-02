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

import java.time.Duration;

import org.a2aproject.sdk.spec.AgentCard;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentRun;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.a2a.client.A2AClientEvent;
import org.springframework.ai.agent.a2a.client.A2ARemoteAgent;
import org.springframework.ai.agent.a2a.test.python.PythonA2A;
import org.springframework.ai.agent.a2a.test.python.PythonA2AServer;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * A Spring AI A2A client talks to a Python A2A server running in a container. The server
 * is deterministic, so the answers are asserted exactly. Skipped without Docker.
 *
 * @author Ilayaperumal Gopinathan
 */
class SpringClientToPythonServerTests {

	private static PythonA2AServer python;

	private static AgentCard card;

	@BeforeAll
	static void startPythonServer() {
		Assumptions.assumeTrue(PythonA2A.isDockerAvailable(), "Docker is not available");

		python = new PythonA2AServer();
		card = python.agentCard();
	}

	@AfterAll
	static void stopPythonServer() {
		if (python != null) {
			python.close();
		}
	}

	private static Agent<String, String> agent() {
		return A2ARemoteAgent.builder(card)
			.inputType(String.class)
			.outputType(String.class)
			.enable(new CheckpointFeature())
			.build();
	}

	@Test
	void agentCardDescribesTheAgent() {
		assertThat(card.name()).isNotBlank();
		assertThat(card.supportedInterfaces()).isNotEmpty();
	}

	@Test
	void springClientGetsTheAnswerOfAPythonAgent() {
		assertThat(agent().result("world", RunIdentification.random()).output()).isEqualTo("Hello, world");
	}

	@Test
	void springClientGetsTheAnswerToAQuestion() {
		assertThat(agent().result("what is 2 + 2?", RunIdentification.random()).output()).isEqualTo("4");
	}

	@Test
	void pythonServerRemembersTheSessionAcrossTwoMessages() {
		Agent<String, String> agent = agent();
		RunIdentification session = RunIdentification.forSession("session-" + System.nanoTime());

		agent.result("remember 42", session);

		assertThat(agent.result("recall", session).output()).isEqualTo("42");
	}

	@ParameterizedTest(name = "clientStreaming={0}")
	@ValueSource(booleans = { false, true })
	void springClientResumesAnInterruptedPythonAgent(boolean clientStreaming) throws Exception {
		Agent<String, String> agent = agent();
		RunIdentification runId = RunIdentification.random();

		InteractionRequiredException interruption = assertThatExceptionOfType(InteractionRequiredException.class)
			.isThrownBy(() -> agent.run("birthday Ann", runId, clientStreaming).result())
			.actual();
		assertThat(interruption.getPayload()).isEqualTo("How old is Ann turning?");

		assertThat(agent.resumeRun(runId, "42", clientStreaming).result().output()).isEqualTo("Ann is 42");
	}

	@Test
	void cancellingTheSpringClientRunCancelsThePythonTask() throws Exception {
		Agent<String, String> agent = agent();
		int before = cancelledTasks();

		try (AgentRun<String> run = agent.run("wait", RunIdentification.random(), true)) {
			// The client learns the id of the task from the events it receives
			var events = run.events();
			boolean taskKnown = false;
			while (!taskKnown && events.receiveNext()) {
				taskKnown = events.next() instanceof A2AClientEvent;
			}
			assertThat(taskKnown).isTrue();

			run.cancel();

			long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
			while (cancelledTasks() == before && System.nanoTime() < deadline) {
				Thread.sleep(100);
			}
			assertThat(cancelledTasks()).isEqualTo(before + 1);
		}
	}

	/**
	 * The number of tasks the Python server was asked to cancel.
	 */
	private static int cancelledTasks() {
		return Integer.parseInt(agent().result("cancelled", RunIdentification.random()).output());
	}

}
