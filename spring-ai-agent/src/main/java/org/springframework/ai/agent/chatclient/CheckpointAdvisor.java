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

package org.springframework.ai.agent.chatclient;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunException;
import org.springframework.ai.agent.conversation.ConversationEvent.MessageEvent;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage.ToolResponse;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.model.tool.ToolExecutionResult;

/**
 * Per request advisor running inside the {@link ToolCallingAdvisor} loop, that appends
 * each completed tool round (the assistant message requesting tool calls, then the tool
 * responses) to the {@link ExecutionContext#getConversation() conversation}, publishes
 * its messages as {@link MessageEvent}s, then reports the turn progress to the
 * {@link TurnHook}s and with a {@link TurnProgressedEvent}.
 * <p>
 * A conversation ending with tool responses is a valid point to resume the turn from:
 * sending it to the model continues the tool loop without executing again the tools of
 * the previous rounds. Requires the conversation history of the
 * {@link ToolCallingAdvisor} to be enabled, which is the default.
 * <p>
 * A round ending the loop, whose tools return their result directly, is not followed by
 * another request: {@link #completeTurn(ChatResponse)} appends it from the response of
 * the turn instead.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class CheckpointAdvisor implements CallAdvisor, StreamAdvisor {

	/**
	 * Inside the tool loop, before {@link ModelEventsAdvisor}.
	 */
	public static final int DEFAULT_ORDER = ModelEventsAdvisor.DEFAULT_ORDER - 1;

	private final ExecutionContext context;

	private final String step;

	private int previousSize = -1;

	/**
	 * The assistant message requesting tool calls of the last model round, if any, set on
	 * the {@code boundedElastic} threads of the later rounds when streaming.
	 */
	private final AtomicReference<@Nullable AssistantMessage> toolCallRequest = new AtomicReference<>();

	CheckpointAdvisor(ExecutionContext context, String step) {
		this.context = context;
		this.step = step;
	}

	@Override
	public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
		checkpoint(request);
		ChatClientResponse response = chain.nextCall(request);
		recordToolCallRequest(response);
		return response;
	}

	@Override
	public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
		return Flux.defer(() -> {
			checkpoint(request);
			return chain.nextStream(request).doOnNext(this::recordToolCallRequest);
		});
	}

	/**
	 * Append the last tool round of the turn if its tools returned their result directly
	 * to the client, the responses of the tools being the generations of the response of
	 * the turn.
	 * @param response the response of the turn
	 */
	void completeTurn(ChatResponse response) {
		AssistantMessage request = this.toolCallRequest.getAndSet(null);
		List<Generation> generations = response.getResults();
		if (request == null || generations.isEmpty()
				|| !generations.stream().allMatch(CheckpointAdvisor::isReturnDirect)) {
			return;
		}
		List<ToolResponse> responses = new ArrayList<>();
		for (Generation generation : generations) {
			String id = generation.getMetadata().getOrDefault(ToolExecutionResult.METADATA_TOOL_ID, "");
			String name = generation.getMetadata().getOrDefault(ToolExecutionResult.METADATA_TOOL_NAME, "");
			String data = generation.getOutput().getText();
			responses.add(new ToolResponse(id, name, (data != null ? data : "")));
		}
		appendRound(List.of(request, ToolResponseMessage.builder().responses(responses).build()));
	}

	private static boolean isReturnDirect(Generation generation) {
		return ToolExecutionResult.FINISH_REASON.equals(generation.getMetadata().getFinishReason());
	}

	private void recordToolCallRequest(ChatClientResponse response) {
		ChatResponse chatResponse = response.chatResponse();
		Generation result = (chatResponse != null ? chatResponse.getResult() : null);
		this.toolCallRequest.set(result != null && result.getOutput().hasToolCalls() ? result.getOutput() : null);
	}

	private void checkpoint(ChatClientRequest request) {
		List<Message> history = request.prompt().getInstructions();
		if (this.previousSize >= 0 && history.size() > this.previousSize
				&& history.get(history.size() - 1) instanceof ToolResponseMessage) {
			appendRound(history.subList(this.previousSize, history.size()));
		}
		this.previousSize = history.size();
	}

	private void appendRound(List<Message> round) {
		String path = this.context.getPath();
		this.context.getConversation().appendMessages(round);
		for (Message message : round) {
			this.context.getPipeline().publish(new MessageEvent(path, message));
		}
		reportTurnProgress(path);
	}

	private void reportTurnProgress(String path) {
		ExecutionPipeline pipeline = this.context.getPipeline();
		pipeline.invokeHooks(TurnHook.class, hook -> {
			try {
				hook.onTurnProgress(this.step, this.context);
			}
			catch (InteractionRequiredException ex) {
				throw new RunException(this.context.getRunId(), ex);
			}
		});
		pipeline.publish(new TurnProgressedEvent(path, this.step));
	}

	@Override
	public String getName() {
		return "agent-checkpoint";
	}

	@Override
	public int getOrder() {
		return DEFAULT_ORDER;
	}

}
