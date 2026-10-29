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

import java.util.function.Predicate;

import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.agent.model.StructuredResponse;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.ResolvableType;

/**
 * Built-in {@link Graph graphs}, used as the graph of an agent or nested in it with
 * {@link AgentNodes#subgraph(String, Graph)}.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public final class AgentGraphs {

	private AgentGraphs() {
	}

	/**
	 * A graph that sends its input to the model, executes the requested tool calls and
	 * sends back the results until the model answers without tool calls. Uses the model
	 * and tools of the agent it runs in, which must be configured with a model.
	 */
	public static Graph<String, String> toolCallLoop() {
		var nodeSendInput = AgentNodes.callModel("nodeSendInput");
		var nodeExecuteTool = AgentNodes.executeToolCalls("nodeExecuteTool");
		var nodeSendToolResult = AgentNodes.sendToolResults("nodeSendToolResult");

		Graph<String, String> graph = Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.edge(g.start, nodeSendInput)
				.edge(nodeSendInput, nodeExecuteTool, AssistantMessage::hasToolCalls, AssistantMessage::getToolCalls)
				.edge(nodeSendInput, g.end, Predicate.not(AssistantMessage::hasToolCalls),
						assistantMessage -> assistantMessage.getText() == null ? "" : assistantMessage.getText())
				.edge(nodeExecuteTool, nodeSendToolResult)
				.edge(nodeSendToolResult, nodeExecuteTool, AssistantMessage::hasToolCalls,
						AssistantMessage::getToolCalls)
				.edge(nodeSendToolResult, g.end, Predicate.not(AssistantMessage::hasToolCalls),
						assistantMessage -> assistantMessage.getText() == null ? "" : assistantMessage.getText()));

		return graph;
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
	 * each model call asking for a structured answer of that type.
	 * @see ModelExecutionContext#callStructured(Message, ParameterizedTypeReference)
	 */
	public static <T> Graph<String, T> toolCallLoop(ParameterizedTypeReference<T> outputType) {
		var nodeSendInput = AgentNodes.callModelStructured("nodeSendInput", outputType);
		var nodeExecuteTool = AgentNodes.executeToolCalls("nodeExecuteTool");
		ParameterizedTypeReference<StructuredResponse<T>> responseType = ParameterizedTypeReference
			.forType(ResolvableType.forClassWithGenerics(StructuredResponse.class, ResolvableType.forType(outputType))
				.getType());
		var nodeSendToolResult = AgentNodes.builder("nodeSendToolResult")
			.inputType(ToolResponseMessage.class)
			.outputType(responseType)
			.actionWithModel((toolResponseMessage, ctx) -> ctx.callStructured(toolResponseMessage, outputType))
			.build();

		return Graph.builder()
			.inputType(String.class)
			.outputType(outputType)
			.build(g -> g.edge(g.start, nodeSendInput)
				.edge(nodeSendInput, nodeExecuteTool, StructuredResponse::hasToolCalls,
						StructuredResponse::getToolCalls)
				.edge(nodeSendInput, g.end, Predicate.not(StructuredResponse::hasToolCalls), StructuredResponse::value)
				.edge(nodeExecuteTool, nodeSendToolResult)
				.edge(nodeSendToolResult, nodeExecuteTool, StructuredResponse::hasToolCalls,
						StructuredResponse::getToolCalls)
				.edge(nodeSendToolResult, g.end, Predicate.not(StructuredResponse::hasToolCalls),
						StructuredResponse::value));

	}

}
