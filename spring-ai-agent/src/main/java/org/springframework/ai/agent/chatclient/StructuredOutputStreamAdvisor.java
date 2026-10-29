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

import java.util.HashMap;
import java.util.Map;

import reactor.core.publisher.Flux;

import org.springframework.ai.chat.client.ChatClientAttributes;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ChatModelCallAdvisor;
import org.springframework.ai.chat.client.advisor.ChatModelStreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.StructuredOutputConverter;
import org.springframework.ai.model.tool.StructuredOutputChatOptions;
import org.springframework.core.Ordered;

/**
 * Per request advisor asking the model of each streamed round for a structured output,
 * since a streamed {@code ChatClient} request has no {@code entity(..)} variant, and
 * {@link ChatModelStreamAdvisor}, unlike {@link ChatModelCallAdvisor}, does not add the
 * format instructions.
 * <p>
 * Sets the format, and the JSON schema when native structured output is enabled, in the
 * request context, then augments the prompt like {@link ChatModelCallAdvisor} does: with
 * the native schema if the options support it, otherwise with the format appended to the
 * last user message. Ordered just before {@link ChatModelStreamAdvisor}, so the advisors
 * of the client and {@link ModelEventsAdvisor} see the request without the format, as in
 * call mode.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class StructuredOutputStreamAdvisor implements StreamAdvisor {

	public static final int DEFAULT_ORDER = Ordered.LOWEST_PRECEDENCE - 1;

	private final StructuredOutputConverter<?> converter;

	StructuredOutputStreamAdvisor(StructuredOutputConverter<?> converter) {
		this.converter = converter;
	}

	@Override
	public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
		return Flux.defer(() -> chain.nextStream(augment(request)));
	}

	private ChatClientRequest augment(ChatClientRequest request) {
		Map<String, Object> context = new HashMap<>(request.context());
		String format = this.converter.getFormat();
		context.put(ChatClientAttributes.OUTPUT_FORMAT.getKey(), format);
		Prompt prompt = request.prompt();
		if (Boolean.TRUE.equals(context.get(ChatClientAttributes.STRUCTURED_OUTPUT_NATIVE.getKey()))) {
			String schema = this.converter.getJsonSchema();
			context.put(ChatClientAttributes.STRUCTURED_OUTPUT_SCHEMA.getKey(), schema);
			if (prompt.getOptions() instanceof StructuredOutputChatOptions options) {
				return ChatClientRequest.builder()
					.prompt(prompt.mutate().chatOptions(options.mutate().outputSchema(schema).build()).build())
					.context(context)
					.build();
			}
		}
		Prompt augmented = prompt.augmentUserMessage(userMessage -> userMessage.mutate()
			.text(userMessage.getText() + System.lineSeparator() + format)
			.build());
		return ChatClientRequest.builder().prompt(augmented).context(context).build();
	}

	@Override
	public String getName() {
		return "agent-structured-output-stream";
	}

	@Override
	public int getOrder() {
		return DEFAULT_ORDER;
	}

}
