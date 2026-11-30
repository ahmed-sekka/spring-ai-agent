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

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.conversation.ConversationEvent.MessageEvent;
import org.springframework.ai.agent.model.ModelCallInterceptor;
import org.springframework.ai.agent.model.ModelEvent.ModelCallCompletedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelCallFailedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelCallStartedEvent;
import org.springframework.ai.agent.model.ModelEvent.ModelFrameEvent;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.ai.chat.model.frame.ChatModelFrames;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;
import org.springframework.util.Assert;

/**
 * Advisor that applies {@link ModelCallInterceptor model interceptors} and publishes
 * model events for each round of a {@link ChatClientAgent} turn.
 *
 * <p>
 * Runs inside the tool loop. Streamed frames are published as they arrive, while model
 * interceptors and the advisors calling this one receive the aggregated response. The
 * input messages of the turn are appended to the conversation once the first model round
 * completes, which publishes their {@link MessageEvent}s.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public class ModelEventsAdvisor implements CallAdvisor, StreamAdvisor {

	/**
	 * The order of this advisor, inside the tool loop.
	 */
	public static final int DEFAULT_ORDER = Ordered.LOWEST_PRECEDENCE - 1000;

	private final ExecutionContext context;

	private final AtomicReference<List<Message>> pendingInput;

	/**
	 * Create an advisor publishing the model events of the given context, through its
	 * pipeline.
	 */
	public ModelEventsAdvisor(ExecutionContext context) {
		this(context, List.of());
	}

	/**
	 * Variant of {@link #ModelEventsAdvisor(ExecutionContext)} with the input messages of
	 * the turn, appended to the conversation once the first model round completes.
	 */
	ModelEventsAdvisor(ExecutionContext context, List<Message> input) {
		this.context = context;
		this.pendingInput = new AtomicReference<>(List.copyOf(input));
	}

	@Override
	public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
		// A chain can only proceed once, while an interceptor can proceed several times
		return advise(request, advisedRequest -> chain.copy(this).nextCall(advisedRequest), false);
	}

	@Override
	public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
		// The round is consumed on the subscribing thread, with the Reactor Context of
		// the subscriber, like the observation of the client parenting the model one
		return Flux.deferContextual(contextView -> Flux.just(advise(request, advisedRequest -> {
			ChatResponse aggregated = ChatModelFrames.consume(
					ChatModelFrames.from(chain.copy(this)
						.nextStream(advisedRequest)
						.mapNotNull(ChatClientResponse::chatResponse)
						.contextWrite(contextView)),
					frame -> this.context.getPipeline().publish(new ModelFrameEvent(this.context.getPath(), frame)));
			return ChatClientResponse.builder().chatResponse(aggregated).context(advisedRequest.context()).build();
		}, true)));
	}

	/**
	 * Run one model round through the interceptors of the run.
	 * @param proceed the rest of the chain
	 * @param streaming whether the round is streamed
	 */
	private ChatClientResponse advise(ChatClientRequest request,
			Function<ChatClientRequest, ChatClientResponse> proceed, boolean streaming) {
		String path = this.context.getPath();
		Prompt prompt = request.prompt();
		this.context.getPipeline().publish(new ModelCallStartedEvent(path, prompt));
		AtomicReference<@Nullable ChatClientResponse> proceeded = new AtomicReference<>();
		ChatResponse chatResponse;
		try {
			chatResponse = this.context.getPipeline().intercept(ModelCallInterceptor.class, (advisedPrompt, ctx) -> {
				ChatClientResponse response = proceed.apply(request.mutate().prompt(advisedPrompt).build());
				proceeded.set(response);
				ChatResponse proceededResponse = response.chatResponse();
				Assert.state(proceededResponse != null, "The model call returned no ChatResponse");
				return proceededResponse;
			}).proceed(prompt, this.context);
		}
		catch (RuntimeException ex) {
			this.context.getPipeline().publish(new ModelCallFailedEvent(path, prompt, ex));
			throw ex;
		}
		this.context.addToUsage(chatResponse.getMetadata().getUsage());
		ChatClientResponse response = proceeded.get();
		if (!streaming || response == null) {
			// Not streamed, or an interceptor provided the response without proceeding,
			// or after a failed model call
			for (ChatModelFrame frame : ChatModelFrames.from(chatResponse)) {
				if (frame instanceof ChatModelFrame.Content content) {
					this.context.getPipeline().publish(new ModelFrameEvent(path, content));
				}
			}
		}
		this.context.getPipeline().publish(new ModelCallCompletedEvent(path, prompt, chatResponse));
		appendPendingInput();
		if (response == null) {
			return ChatClientResponse.builder().chatResponse(chatResponse).context(request.context()).build();
		}
		return (response.chatResponse() == chatResponse ? response
				: response.mutate().chatResponse(chatResponse).build());
	}

	/**
	 * Append the input messages of the turn to the conversation, if not appended yet, for
	 * instance when an advisor responded without calling this one.
	 */
	void appendPendingInput() {
		List<Message> input = this.pendingInput.getAndSet(List.of());
		if (!input.isEmpty()) {
			this.context.getConversation().appendMessages(this.context, input);
		}
	}

	@Override
	public String getName() {
		return "agent-model-events";
	}

	@Override
	public int getOrder() {
		return DEFAULT_ORDER;
	}

}
