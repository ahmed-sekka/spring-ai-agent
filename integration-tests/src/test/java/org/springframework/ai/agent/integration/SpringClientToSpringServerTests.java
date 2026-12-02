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

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.Part;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentRun;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.a2a.client.A2AClientEvent;
import org.springframework.ai.agent.a2a.client.A2ARemoteAgent;
import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.ai.agent.a2a.server.ConvertingAgent;
import org.springframework.ai.agent.a2a.test.agent.TestAgents;
import org.springframework.ai.agent.a2a.test.server.A2AJsonRpcTestServer;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.CheckpointStore;
import org.springframework.ai.agent.checkpoint.InMemoryCheckpointStore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A Spring AI A2A client talks to a Spring AI agent served as an A2A server, over HTTP
 * and JSON-RPC, in one JVM. The agents are deterministic and the tests need neither
 * Docker nor a model.
 *
 * @author Ilayaperumal Gopinathan
 */
class SpringClientToSpringServerTests {

	@ParameterizedTest(name = "clientStreaming={0}")
	@ValueSource(booleans = { false, true })
	void clientGetsTheAnswerOfTheServedAgent(boolean clientStreaming) throws Exception {
		Agent<String, String> hello = TestAgents.agent("hello", (input, context) -> "Hello, " + input);

		try (A2AJsonRpcTestServer server = serve(ConvertingAgent.builder(hello).build())) {
			String answer = client(server, null).run("world", RunIdentification.random(), clientStreaming)
				.result()
				.output();

			assertThat(answer).isEqualTo("Hello, world");
		}
	}

	@ParameterizedTest(name = "clientStreaming={0}")
	@ValueSource(booleans = { false, true })
	void clientResumesAnInterruptedAgent(boolean clientStreaming) throws Exception {
		CheckpointStore serverCheckpoints = new InMemoryCheckpointStore();
		CheckpointStore clientCheckpoints = new InMemoryCheckpointStore();

		try (A2AJsonRpcTestServer server = serve(ConvertingAgent.builder(TestAgents.birthdayAgent())
			.enable(new CheckpointFeature(serverCheckpoints))
			.build())) {
			Agent<String, String> client = client(server, clientCheckpoints);
			RunIdentification runId = RunIdentification.random();

			InteractionRequiredException interruption = assertThatExceptionOfType(InteractionRequiredException.class)
				.isThrownBy(() -> client.run("Ann", runId, clientStreaming).result())
				.actual();
			assertThat(interruption.getPayload()).isEqualTo("How old is Ann turning?");
			assertThat(interruption.getRunId()).isEqualTo(runId);

			String answer = client.resumeRun(runId, "42", clientStreaming).result().output();
			// The name, stored before the interruption, was restored by the server
			assertThat(answer).isEqualTo("Ann is 42");
		}
	}

	@Test
	void resumingATaskUnknownToTheServerFails() throws Exception {
		CheckpointStore serverCheckpoints = new InMemoryCheckpointStore();
		CheckpointStore clientCheckpoints = new InMemoryCheckpointStore();
		RunIdentification runId = RunIdentification.random();

		try (A2AJsonRpcTestServer server = serve(ConvertingAgent.builder(TestAgents.birthdayAgent())
			.enable(new CheckpointFeature(serverCheckpoints))
			.build())) {
			assertThatExceptionOfType(InteractionRequiredException.class)
				.isThrownBy(() -> client(server, clientCheckpoints).run("Ann", runId, true).result());
		}

		// A new server, with an empty task store: it does not know the task, whatever
		// checkpoints it shares with the first one
		try (A2AJsonRpcTestServer server = serve(ConvertingAgent.builder(TestAgents.birthdayAgent())
			.enable(new CheckpointFeature(serverCheckpoints))
			.build())) {
			assertThatThrownBy(() -> client(server, clientCheckpoints).resumeRun(runId, "42", true).result())
				.isInstanceOf(RunException.class);
		}
	}

	@Test
	void cancellingTheClientRunInterruptsTheServedAgent() throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch interrupted = new CountDownLatch(1);
		Agent<String, String> blocking = TestAgents.blockingAgent(started, interrupted);

		try (A2AJsonRpcTestServer server = serve(ConvertingAgent.builder(blocking).build());
				AgentRun<String> run = client(server, null).run("wait", RunIdentification.random(), true)) {
			assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
			// The client learns the id of the task from the events it receives
			var events = run.events();
			boolean taskKnown = false;
			while (!taskKnown && events.receiveNext()) {
				taskKnown = events.next() instanceof A2AClientEvent;
			}
			assertThat(taskKnown).isTrue();

			run.cancel();

			assertThat(interrupted.await(10, TimeUnit.SECONDS)).isTrue();
		}
	}

	@ParameterizedTest(name = "clientStreaming={0}")
	@ValueSource(booleans = { false, true })
	void failureOfTheServedAgentFailsTheClientRun(boolean clientStreaming) throws Exception {
		AtomicInteger calls = new AtomicInteger();
		Agent<String, String> failing = TestAgents.agent("failing", (input, context) -> {
			calls.incrementAndGet();
			throw new IllegalStateException("boom");
		});

		try (A2AJsonRpcTestServer server = serve(ConvertingAgent.builder(failing).build())) {
			Agent<String, String> client = client(server, null);

			assertThatThrownBy(() -> client.run("hi", RunIdentification.random(), clientStreaming).result())
				.isInstanceOf(RunException.class);
			assertThat(calls).hasValue(1);
		}
	}

	private static A2AJsonRpcTestServer serve(Agent<List<Part<?>>, List<Artifact>> served) throws Exception {
		return new A2AJsonRpcTestServer(new AgentExecutorAdapter(served), "localhost");
	}

	private static Agent<String, String> client(A2AJsonRpcTestServer server, CheckpointStore checkpointStore) {
		var builder = A2ARemoteAgent.builder(A2A.getAgentCard("http://localhost:" + server.port()))
			.inputType(String.class)
			.outputType(String.class);
		if (checkpointStore != null) {
			builder.enable(new CheckpointFeature(checkpointStore));
		}
		return builder.build();
	}

}
