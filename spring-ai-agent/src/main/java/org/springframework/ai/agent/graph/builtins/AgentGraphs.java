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

package org.springframework.ai.agent.graph.builtins;

import java.util.function.Function;
import java.util.function.Predicate;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.agent.model.StructuredResponse;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.core.ParameterizedTypeReference;

/**
 * Built-in {@link Graph graphs}, used as the graph of an agent or nested in it with
 * {@link AgentNodes#subgraph(String, Graph)}.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public final class AgentGraphs {

	private static final ParameterizedTypeReference<String> STRING_TYPE = ParameterizedTypeReference
		.forType(String.class);

	private AgentGraphs() {
	}

	/**
	 * A graph that sends its input to the model, executes the requested tool calls and
	 * sends back the results until the model answers without tool calls. Uses the model
	 * and tools of the agent it runs in, which must be configured with a model.
	 * @see #toolCallLoop(Class, Function, Class)
	 */
	public static Graph<String, String> toolCallLoop() {
		return toolCallLoop(STRING_TYPE, Function.identity(), STRING_TYPE);
	}

	/**
	 * Variant of {@link #toolCallLoop(ParameterizedTypeReference)} with a {@code Class}
	 * type.
	 */
	public static <T> Graph<String, T> toolCallLoop(Class<T> outputType) {
		return toolCallLoop(ParameterizedTypeReference.forType(outputType));
	}

	/**
	 * Variant of {@link #toolCallLoop()} answering with an instance of the given type,
	 * each model call asking for a structured answer of that type, unless it is
	 * {@code String}.
	 * @see ModelExecutionContext#callStructured(Message, ParameterizedTypeReference)
	 */
	public static <T> Graph<String, T> toolCallLoop(ParameterizedTypeReference<T> outputType) {
		return toolCallLoop(STRING_TYPE, Function.identity(), outputType);
	}

	/**
	 * Variant of
	 * {@link #toolCallLoop(ParameterizedTypeReference, ParameterizedTypeReference)} with
	 * {@code Class} types.
	 */
	public static <I, O> Graph<I, O> toolCallLoop(Class<I> inputType, Class<O> outputType) {
		return toolCallLoop(ParameterizedTypeReference.forType(inputType),
				ParameterizedTypeReference.forType(outputType));
	}

	/**
	 * Variant of
	 * {@link #toolCallLoop(ParameterizedTypeReference, Function, ParameterizedTypeReference)}
	 * with {@code Class} types.
	 */
	public static <I, O> Graph<I, O> toolCallLoop(Class<I> inputType, Function<I, String> prompt, Class<O> outputType) {
		return toolCallLoop(ParameterizedTypeReference.forType(inputType), prompt,
				ParameterizedTypeReference.forType(outputType));
	}

	/**
	 * Variant of
	 * {@link #toolCallLoop(ParameterizedTypeReference, Function, ParameterizedTypeReference)}
	 * sending a {@code String} input as is, and any other input serialized as JSON with
	 * {@link JsonMapper#shared() the shared Jackson mapper}.
	 * <p>
	 * The input being data, the instructions of the agent must describe the task, which
	 * makes this variant suited to the graph of a single-task agent, used in a larger
	 * workflow with {@link AgentNodes#subAgent(String, Agent) subAgent(..)}. For example:
	 *
	 * <pre class="code">
	 * Agent&lt;Trip, Forecast&gt; forecaster = ModelGraphAgent
	 *     .builder(AgentGraphs.toolCallLoop(Trip.class, Forecast.class), chatModel)
	 *     .instructions("Forecast the weather for each day of the trip given as JSON")
	 *     .build();
	 * </pre>
	 * <p>
	 * Nested with {@link AgentNodes#subgraph(String, Graph) subgraph(..)}, the graph
	 * shares the instructions of the enclosing agent, which describe its whole task:
	 * prefer then a variant with a prompt function describing the task of the step.
	 */
	public static <I, O> Graph<I, O> toolCallLoop(ParameterizedTypeReference<I> inputType,
			ParameterizedTypeReference<O> outputType) {
		return toolCallLoop(inputType, AgentGraphs::defaultPrompt, outputType);
	}

	/**
	 * Variant of {@link #toolCallLoop()} for business types: the graph sends the user
	 * message created by {@code prompt} from its input, and answers with an instance of
	 * the output type, each model call asking for a structured answer of that type,
	 * unless it is {@code String}.
	 * <p>
	 * The prompt describes the task to perform on the input, which makes this variant
	 * suited to a step nested with {@link AgentNodes#subgraph(String, Graph)
	 * subgraph(..)}, sharing the instructions of the enclosing agent.
	 * @param inputType the input type of the graph
	 * @param prompt the function creating the text of the user message from the input
	 * @param outputType the output type of the graph
	 * @see ModelExecutionContext#callStructured(Message, ParameterizedTypeReference)
	 */
	@SuppressWarnings("unchecked")
	public static <I, O> Graph<I, O> toolCallLoop(ParameterizedTypeReference<I> inputType, Function<I, String> prompt,
			ParameterizedTypeReference<O> outputType) {
		if (STRING_TYPE.equals(outputType)) {
			return (Graph<I, O>) textToolCallLoop(inputType, prompt);
		}
		var nodeSendInput = AgentNodes.callModelStructured("nodeSendInput", outputType);
		var nodeExecuteTool = AgentNodes.executeToolCalls("nodeExecuteTool");
		var nodeSendToolResult = AgentNodes.builder("nodeSendToolResult")
			.inputType(ToolResponseMessage.class)
			.outputType(nodeSendInput.getOutputType())
			.actionWithModel((toolResponseMessage, ctx) -> ctx.callStructured(toolResponseMessage, outputType))
			.build();

		return Graph.builder()
			.inputType(inputType)
			.outputType(outputType)
			.build(g -> g.transformingEdge(g.start, nodeSendInput, prompt)
				.edge(nodeSendInput, nodeExecuteTool, StructuredResponse::hasToolCalls,
						StructuredResponse::getToolCalls)
				.edge(nodeSendInput, g.end, Predicate.not(StructuredResponse::hasToolCalls), StructuredResponse::value)
				.edge(nodeExecuteTool, nodeSendToolResult)
				.edge(nodeSendToolResult, nodeExecuteTool, StructuredResponse::hasToolCalls,
						StructuredResponse::getToolCalls)
				.edge(nodeSendToolResult, g.end, Predicate.not(StructuredResponse::hasToolCalls),
						StructuredResponse::value));
	}

	private static <I> Graph<I, String> textToolCallLoop(ParameterizedTypeReference<I> inputType,
			Function<I, String> prompt) {
		var nodeSendInput = AgentNodes.callModel("nodeSendInput");
		var nodeExecuteTool = AgentNodes.executeToolCalls("nodeExecuteTool");
		var nodeSendToolResult = AgentNodes.sendToolResults("nodeSendToolResult");

		return Graph.builder()
			.inputType(inputType)
			.outputType(STRING_TYPE)
			.build(g -> g.transformingEdge(g.start, nodeSendInput, prompt)
				.edge(nodeSendInput, nodeExecuteTool, AssistantMessage::hasToolCalls, AssistantMessage::getToolCalls)
				.edge(nodeSendInput, g.end, Predicate.not(AssistantMessage::hasToolCalls), AgentGraphs::textOf)
				.edge(nodeExecuteTool, nodeSendToolResult)
				.edge(nodeSendToolResult, nodeExecuteTool, AssistantMessage::hasToolCalls,
						AssistantMessage::getToolCalls)
				.edge(nodeSendToolResult, g.end, Predicate.not(AssistantMessage::hasToolCalls), AgentGraphs::textOf));
	}

	private static String defaultPrompt(Object input) {
		return (input instanceof String text ? text : JsonMapper.shared().writeValueAsString(input));
	}

	private static String textOf(AssistantMessage assistantMessage) {
		String text = assistantMessage.getText();
		return (text != null ? text : "");
	}

}
