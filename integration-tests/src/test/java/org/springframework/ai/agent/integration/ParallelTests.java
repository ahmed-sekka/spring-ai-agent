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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import io.spring.streamsource.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.AgentRun;
import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.graph.GraphAgent;
import org.springframework.ai.agent.graph.GraphWalker;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.NodeEvent.NodeStartedEvent;
import org.springframework.ai.agent.graph.SelectionPolicy;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.graph.builtins.ToolCallLoop;
import org.springframework.ai.agent.model.ModelEvent.ModelCallStartedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelFrameEvent;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.AssistantMessage.ToolCall;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.core.ParameterizedTypeReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Running several steps at once, then joining them, with
 * {@link AgentNodes#parallel(String, List, SelectionPolicy)}:
 * <ul>
 * <li>an orchestrator runs two research subagents at once, then summarizes their
 * answers,</li>
 * <li>a graph based agent asks its model for two reviews at once, then for a verdict on
 * both, the streamed deltas of the reviews being told apart by their paths.</li>
 * </ul>
 *
 * @author Sebastien Deleuze
 */
@Timeout(10)
class ParallelTests {

	@Test
	void researchSubagentsRunAtOnceThenTheirAnswersAreSummarized() {
		CountDownLatch bothResearching = new CountDownLatch(2);
		WeatherTools weatherTools = new WeatherTools();
		Agent<String, String> paris = researcher("Paris", bothResearching, weatherTools);
		Agent<String, String> lyon = researcher("Lyon", bothResearching, weatherTools);
		Node<String, List<String>> research = AgentNodes.parallel("research",
				List.of(AgentNodes.subAgent("paris", paris), AgentNodes.subAgent("lyon", lyon)), SelectionPolicy.all());
		Node<List<String>, String> summary = AgentNodes.builder("summary")
			.inputType(new ParameterizedTypeReference<List<String>>() {
			})
			.outputType(String.class)
			.action(answers -> String.join(" and ", answers))
			.build();
		List<String> nodePaths = new CopyOnWriteArrayList<>();
		List<String> modelCallPaths = new CopyOnWriteArrayList<>();
		// The orchestrator has no model: model calls only happen inside the subagents
		Agent<String, String> orchestrator = GraphAgent.builder(Graph.sequence(research).then(summary).build())
			.attribute(GraphWalker.MAX_ITERATIONS, ctx -> 20)
			.listener(AgentListener.of(NodeStartedEvent.class, event -> nodePaths.add(event.path() + event.node())))
			.listener(AgentListener.of(ModelCallStartedEvent.class, event -> modelCallPaths.add(event.path())))
			.build();

		assertThat(orchestrator.result("Weather?").output()).isEqualTo("Sunny in Paris and Sunny in Lyon");
		assertThat(weatherTools.invocations).hasValue(2);
		assertThat(nodePaths).filteredOn(path -> path.startsWith("research[paris]/"))
			.containsExactly("research[paris]/paris", "research[paris]/paris/nodeSendInput",
					"research[paris]/paris/nodeExecuteTool", "research[paris]/paris/nodeSendToolResult");
		assertThat(nodePaths).startsWith("research").endsWith("summary");
		assertThat(modelCallPaths).containsExactlyInAnyOrder("research[paris]/paris/", "research[paris]/paris/",
				"research[lyon]/lyon/", "research[lyon]/lyon/");
	}

	@Test
	void reviewsRunAtOnceThenTheFinalModelCallSeesThemInDeclarationOrder() throws Exception {
		CountDownLatch bothReviewing = new CountDownLatch(2);
		ScriptedChatModel chatModel = new ScriptedChatModel()
			.replyWhen("Security review", barrier(bothReviewing, "No injection found"))
			.replyWhen("Style review", barrier(bothReviewing, "Naming is consistent"))
			.reply("Ready to merge");
		Node<String, List<String>> reviews = AgentNodes.parallel("reviews",
				List.of(review("security", "Security review"), review("style", "Style review")), SelectionPolicy.all());
		Node<List<String>, String> verdict = AgentNodes.builder("verdict")
			.inputType(new ParameterizedTypeReference<List<String>>() {
			})
			.outputType(String.class)
			.actionWithModel(
					(answers, ctx) -> ctx.call(new UserMessage("Verdict on: " + String.join("; ", answers))).getText())
			.build();
		Agent<String, String> agent = ModelGraphAgent.builder(Graph.sequence(reviews).then(verdict).build(), chatModel)
			.build();
		List<AgentEvent> events = new ArrayList<>();

		try (AgentRun<String> run = agent.run("the change", RunIdentification.random(), true)) {
			Source<AgentEvent> source = run.events();
			while (source.receiveNext()) {
				events.add(source.next());
			}
		}

		assertThat(events.get(events.size() - 1)).isInstanceOfSatisfying(RunCompletedEvent.class,
				event -> assertThat(event.output()).isEqualTo("Ready to merge"));
		// The conversations of the branches are not merged back
		assertThat(chatModel.lastPrompt().getInstructions()).extracting(Message::getText)
			.containsExactly("Verdict on: No injection found; Naming is consistent");
		// Deltas of each branch, told apart by their paths
		assertThat(events).filteredOn(ModelFrameEvent.class::isInstance)
			.extracting(AgentEvent::path)
			.containsOnly("reviews[security]/", "reviews[style]/", "");
	}

	/**
	 * A research agent calling the weather tool for its city once the other researcher is
	 * researching too, then answering.
	 */
	private static Agent<String, String> researcher(String city, CountDownLatch bothResearching,
			WeatherTools weatherTools) {
		AssistantMessage toolCall = AssistantMessage.builder()
			.content("")
			.properties(Map.of())
			.toolCalls(List.of(new ToolCall("call-" + city, "function", "getWeather", "{\"city\":\"" + city + "\"}")))
			.build();
		ScriptedChatModel chatModel = new ScriptedChatModel().replyWhen("Weather", () -> {
			bothResearching.countDown();
			await(bothResearching, 5);
			return toolCall;
		}).reply("Sunny in " + city);
		return ModelGraphAgent.builder(ToolCallLoop.create(), chatModel).tools(weatherTools).build();
	}

	private static Node<String, String> review(String name, String request) {
		return AgentNodes.builder(name)
			.inputType(String.class)
			.outputType(String.class)
			.actionWithModel((change, ctx) -> ctx.call(new UserMessage(request + " of " + change)).getText())
			.build();
	}

	/**
	 * A reply given once {@code barrier} is reached by all the branches, so only if they
	 * run at once.
	 */
	private static Supplier<AssistantMessage> barrier(CountDownLatch barrier, String text) {
		return () -> {
			barrier.countDown();
			await(barrier, 5);
			return new AssistantMessage(text);
		};
	}

	private static void await(CountDownLatch latch, int seconds) {
		try {
			if (!latch.await(seconds, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Timeout: the branches do not run at once");
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

}
