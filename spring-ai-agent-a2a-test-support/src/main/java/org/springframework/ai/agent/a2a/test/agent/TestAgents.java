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

package org.springframework.ai.agent.a2a.test.agent;

import java.util.Map;
import java.util.concurrent.CountDownLatch;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.serialization.SerializableStorage.Key;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.core.ParameterizedTypeReference;

/**
 * Small deterministic agents for the A2A tests, to serve or to call.
 *
 * @author Ilayaperumal Gopinathan
 */
public final class TestAgents {

	private TestAgents() {
	}

	/**
	 * An agent answering the input from a function of the input and the context.
	 */
	public static Agent<String, String> agent(String name, Behavior behavior) {
		return new AbstractAgent<>(name, name, new ParameterizedTypeReference<String>() {
		}, new ParameterizedTypeReference<String>() {
		}, Map.of(), ExecutionPipeline.builder().build()) {
			@Override
			protected String execute(String input, ExecutionContext context) {
				return behavior.apply(input, context);
			}
		};
	}

	/**
	 * An agent blocking until its thread is interrupted, which it records.
	 */
	public static Agent<String, String> blockingAgent(CountDownLatch started, CountDownLatch interrupted) {
		return agent("blocking", (input, context) -> {
			started.countDown();
			try {
				Thread.sleep(60_000);
			}
			catch (InterruptedException ex) {
				interrupted.countDown();
				Thread.currentThread().interrupt();
			}
			return "never delivered";
		});
	}

	/**
	 * Remembers a name, asks for its new age, then answers with both. A node has to
	 * complete before the interruption for a checkpoint to exist.
	 */
	public static Agent<String, String> birthdayAgent() {
		Key<String> name = Key.of("name", String.class);
		Node<String, String> remember = AgentNodes.builder("remember")
			.inputType(String.class)
			.outputType(String.class)
			.action((input, ctx) -> {
				ctx.getStorage().set(name, input);
				return input;
			})
			.build();
		// The answer is a String, which is what an A2A message carries by default
		Node<String, String> age = AgentNodes.interrupt("age", String.class, String.class,
				input -> "How old is %s turning?".formatted(input));
		Node<String, String> answer = AgentNodes.builder("answer")
			.inputType(String.class)
			.outputType(String.class)
			.action((years, ctx) -> "%s is %s".formatted(ctx.getStorage().get(name), years))
			.build();
		return GraphAgent.builder(Graph.sequence(remember).then(age).then(answer).build()).build();
	}

	/**
	 * How an agent answers its input.
	 */
	@FunctionalInterface
	public interface Behavior {

		/**
		 * Answer the input.
		 */
		String apply(String input, ExecutionContext context);

	}

}
