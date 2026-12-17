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

package org.springframework.ai.agent.a2a.server.autoconfigure;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.EventKind;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Message.Role;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TextPart;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.a2a.server.ConvertingAgent;
import org.springframework.core.ParameterizedTypeReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link AdvertisedAgent}.
 *
 * @author Ilayaperumal Gopinathan
 */
class AdvertisedAgentTests {

	private final ExecutorService executorService = Executors.newCachedThreadPool();

	private final AgentCard card = cardBuilder()
		.supportedInterfaces(List.of(new AgentInterface("JSONRPC", "http://localhost:8080/")))
		.build();

	@AfterEach
	void shutdown() {
		this.executorService.shutdownNow();
	}

	@Test
	void anAgentOfDomainTypesIsConvertedWithTheDefaults() throws Exception {
		AtomicReference<Object> received = new AtomicReference<>();
		Agent<String, String> springAiAgent = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, input -> {
			received.set(input);
			return input.toUpperCase();
		});

		Task task = send(AdvertisedAgent.of(this.card, springAiAgent, this.executorService), "hello");

		assertThat(received).hasValue("hello");
		assertThat(task.artifacts()).singleElement()
			.satisfies(artifact -> assertThat(artifact.parts()).containsExactly(new TextPart("HELLO")));
	}

	@Test
	void anAgentAlreadyExposingA2ATypesIsNotWrapped() throws Exception {
		AtomicReference<Object> received = new AtomicReference<>();
		Artifact reply = Artifact.builder().artifactId("mine").parts(new TextPart("as is")).build();
		Agent<List<Part<?>>, List<Artifact>> springAiAgent = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, input -> {
			received.set(input);
			return List.of(reply);
		});

		Task task = send(AdvertisedAgent.of(this.card, springAiAgent, this.executorService), "hello");

		assertThat(received.get()).isEqualTo(List.of(new TextPart("hello")));
		assertThat(task.artifacts()).containsExactly(reply);
	}

	@Test
	void aConvertingAgentKeepsItsOwnConverters() throws Exception {
		Agent<String, String> delegate = agent(new ParameterizedTypeReference<>() {
		}, new ParameterizedTypeReference<>() {
		}, Function.identity());
		Agent<List<Part<?>>, List<Artifact>> converting = ConvertingAgent.builder(delegate)
			.outputConverter((output, context) -> List
				.of(Artifact.builder().artifactId("custom").parts(new TextPart("<" + output + ">")).build()))
			.build();

		Task task = send(AdvertisedAgent.of(this.card, converting, this.executorService), "hello");

		assertThat(task.artifacts()).singleElement()
			.satisfies(artifact -> assertThat(artifact.parts()).containsExactly(new TextPart("<hello>")));
	}

	private static Task send(AdvertisedAgent agent, String text) throws Exception {
		Message message = Message.builder().role(Role.ROLE_USER).messageId("m1").parts(new TextPart(text)).build();
		EventKind reply = agent.requestHandler()
			.onMessageSend(new MessageSendParams(message, null, null),
					new ServerCallContext(UnauthenticatedUser.INSTANCE, Map.of(), Set.of()));
		return (Task) reply;
	}

	private static <I, O> Agent<I, O> agent(ParameterizedTypeReference<I> in, ParameterizedTypeReference<O> out,
			Function<I, O> fn) {
		return new AbstractAgent<>("name", "description", in, out, Map.of(), ExecutionPipeline.builder().build()) {
			@Override
			protected O execute(I input, ExecutionContext context) {
				return fn.apply(input);
			}
		};
	}

	private static AgentCard.Builder cardBuilder() {
		return AgentCard.builder()
			.name("test-agent")
			.description("Agent under test")
			.version("1.0")
			.capabilities(AgentCapabilities.builder().streaming(true).build())
			.defaultInputModes(List.of("text"))
			.defaultOutputModes(List.of("text"))
			.skills(List.of());
	}

}
