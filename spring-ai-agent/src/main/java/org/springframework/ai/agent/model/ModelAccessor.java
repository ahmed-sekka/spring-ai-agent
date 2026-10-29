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

package org.springframework.ai.agent.model;

import io.spring.streamsource.Source;
import reactor.core.publisher.Flux;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ModelExecutionContext;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.frame.ChatModelFrame;
import org.springframework.ai.chat.model.frame.ChatModelFrames;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.streamsource.SourceAdapter;

/**
 * Strategy performing the model calls of a {@link ModelExecutionContext}.
 * <p>
 * Implementations can wrap a {@link ChatModel} (see {@link SimpleModelAccessor}), or
 * switch models per call, for example based on the
 * {@link ExecutionContext#getAttribute(AttributeKey) attributes} of the context of the
 * call.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public interface ModelAccessor {

	// ImageModel getImageModel()

	/**
	 * Call the model with the given prompt and return its whole response.
	 * @param prompt the prompt sent to the model
	 * @param context the context of the agent calling the model
	 */
	ChatResponse call(Prompt prompt, ExecutionContext context);

	/**
	 * Streaming variant of {@link #call(Prompt, ExecutionContext)}, used when an agent
	 * {@link Agent#run(Object) run} streams. Unsupported by default.
	 * <p>
	 * The returned frames are zero or more {@link ChatModelFrame.TextDelta} and
	 * {@link ChatModelFrame.ReasoningDelta}, then a {@link ChatModelFrame.TextComplete},
	 * {@link ChatModelFrame.ReasoningComplete} or {@link ChatModelFrame.ToolCallComplete}
	 * for each text, reasoning or tool call of the whole response, then exactly one
	 * {@link ChatModelFrame.End} holding this response. Use
	 * {@link ChatModelFrames#from(Flux)} to create them from the responses of a
	 * {@link ChatModel#stream(Prompt) streamed} {@link ChatModel} call, and
	 * {@link SourceAdapter#toSource(org.reactivestreams.Publisher)} to adapt them to a
	 * {@link Source}, closed by the caller once it has read them.
	 * @param prompt the prompt sent to the model
	 * @param context the context of the agent calling the model
	 * @throws UnsupportedOperationException if this accessor does not support streaming
	 */
	default Source<ChatModelFrame> stream(Prompt prompt, ExecutionContext context) {
		throw new UnsupportedOperationException(getClass().getName() + " does not support streaming");
	}

	/**
	 * The default options of the model calls, combined with the tools of the agent. Empty
	 * by default.
	 */
	default ChatOptions getDefaultOptions() {
		return ToolCallingChatOptions.builder().build();
	}

}
