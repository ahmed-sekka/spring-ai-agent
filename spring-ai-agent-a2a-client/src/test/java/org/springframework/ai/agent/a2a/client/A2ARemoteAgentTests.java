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

package org.springframework.ai.agent.a2a.client;

import java.util.ArrayList;
import java.util.List;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Message.Role;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentRunResult;
import org.springframework.ai.agent.ExecutionContextPropagation;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.a2a.test.server.A2ATestServer;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.graph.Graph;
import org.springframework.core.ParameterizedTypeReference;

import static org.assertj.core.api.Assertions.assertThat;

public class A2ARemoteAgentTests {

	private final List<A2ATestServer> servers = new ArrayList<>();

	@AfterEach
	void stopServers() {
		this.servers.forEach(A2ATestServer::close);
	}

	private <I, O> Agent<I, List<O>> agentFor(AgentExecutor agentExecutor, boolean serverSupportsStreaming,
			ParameterizedTypeReference<I> inputType, ParameterizedTypeReference<O> outputElementType) {
		A2ATestServer server = new A2ATestServer(agentExecutor);
		this.servers.add(server);
		return A2ARemoteAgent.builder(A2ATestServer.inProcessCard(serverSupportsStreaming))
			.inputType(inputType)
			.outputElementType(outputElementType)
			.configureClient(server.inProcessTransport())
			.build();
	}

	@Test
	void trivial() throws Exception {
		AgentExecutor executor = (context, emitter) -> {
			// Initialize task if this is a new conversation
			if (context.getTask() == null) {
				emitter.submit();
			}
			emitter.startWork();
			// Return result as artifact
			emitter.addArtifact(List.of(new TextPart("the artifact")));
			emitter.complete();
		};

		Agent<String, List<String>> agent = agentFor(executor, false, ParameterizedTypeReference.forType(String.class),
				ParameterizedTypeReference.forType(String.class));

		AgentRunResult<List<String>> result = agent.run("hello", RunIdentification.random(), true).result();

		assertThat(result.output()).hasSize(1);
		assertThat(result.output().get(0)).isEqualTo("the artifact");

	}

	@Test
	void agentCanBeEmbedded() throws Exception {
		AgentExecutor executor = (context, emitter) -> {
			if (context.getTask() == null) {
				emitter
					.submit(Message.builder().role(Role.ROLE_AGENT).parts(new TextPart("message from server")).build());
			}
			emitter.startWork(
					Message.builder().role(Role.ROLE_AGENT).parts(new TextPart("another message from server")).build());
			// Return result as artifact
			emitter.addArtifact(List.of(new TextPart("artifact1")));
			emitter.addArtifact(List.of(new TextPart("artifact2")));
			emitter.addArtifact(List.of(new TextPart("artifact3")));
			emitter.addArtifact(List.of(new TextPart("artifact4")));
			emitter.addArtifact(List.of(new TextPart("artifact5")));
			emitter.complete(Message.builder()
				.role(Role.ROLE_AGENT)
				.parts(new TextPart("yet another message from server"))
				.build());
		};

		Agent<String, List<String>> agent = agentFor(executor, true, ParameterizedTypeReference.forType(String.class),
				ParameterizedTypeReference.forType(String.class));

		Graph<String, String> biggerGraph = Graph.sequence()
			.inputType(String.class)
			.then(AgentNodes.subAgent("a2a", agent, ExecutionContextPropagation.DELEGATED))
			.transform(list -> String.join(",", list))
			.outputType(String.class)
			.build();

		// Durability is configured on the top-level agent, not on the embedded one
		Agent<String, String> biggerAgent = GraphAgent.builder(biggerGraph).enable(new CheckpointFeature()).build();

		try (var run = biggerAgent.run("hello", RunIdentification.random(), true)) {
			AgentRunResult<String> result = run.result();
			AgentRunResultAssert.assertThat(result)
				.hasMessageTypes(MessageType.USER, MessageType.ASSISTANT)
				.hasMessageTexts("hello", "yet another message from server");
			AgentRunResultAssert.assertThat(result).hasOutput("artifact1,artifact2,artifact3,artifact4,artifact5");

		}

	}

}
