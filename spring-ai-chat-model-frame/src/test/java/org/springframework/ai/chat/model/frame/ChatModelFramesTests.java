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

package org.springframework.ai.chat.model.frame;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.MessagePart;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.messages.part.StreamingParts;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.frame.ChatModelFrame.Complete;
import org.springframework.ai.chat.model.frame.ChatModelFrame.Content;
import org.springframework.ai.chat.model.frame.ChatModelFrame.Delta;
import org.springframework.ai.chat.model.frame.ChatModelFrame.End;
import org.springframework.ai.chat.model.frame.ChatModelFrame.ReasoningComplete;
import org.springframework.ai.chat.model.frame.ChatModelFrame.ReasoningDelta;
import org.springframework.ai.chat.model.frame.ChatModelFrame.TextComplete;
import org.springframework.ai.chat.model.frame.ChatModelFrame.TextDelta;
import org.springframework.ai.chat.model.frame.ChatModelFrame.ToolCallComplete;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link ChatModelFrames}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class ChatModelFramesTests {

	@Test
	void legacyTextChunksAreDeltasThenOneCompleteText() {
		List<ChatModelFrame> frames = frames(response(TextPart.of("Sunny")), response(TextPart.of(" in")),
				response(TextPart.of(" Paris")));

		assertThat(frames).hasSize(5)
			.startsWith(new TextDelta("Sunny"), new TextDelta(" in"), new TextDelta(" Paris"),
					new TextComplete("Sunny in Paris"));
		assertThat(text(frames)).isEqualTo("Sunny in Paris");
	}

	@Test
	void completePartAfterDeltasIsNotADelta() {
		List<ChatModelFrame> frames = frames(response(StreamingParts.partial(TextPart.of("Sun"), 0)),
				response(StreamingParts.partial(TextPart.of("ny"), 0)),
				response(StreamingParts.complete(TextPart.of("Sunny"), 0)));

		assertThat(frames).hasSize(4).startsWith(new TextDelta("Sun"), new TextDelta("ny"), new TextComplete("Sunny"));
		assertThat(text(frames)).isEqualTo("Sunny");
	}

	@Test
	void completeOnlyPartIsADeltaThenACompleteText() {
		List<ChatModelFrame> frames = frames(response(StreamingParts.complete(TextPart.of("Sunny"), 0)),
				response(StreamingParts.partial(TextPart.of(""), 1)));

		assertThat(frames).hasSize(3).startsWith(new TextDelta("Sunny"), new TextComplete("Sunny"));
		assertThat(text(frames)).isEqualTo("Sunny");
	}

	@Test
	void completeOnlyPartsOfSuccessiveResponsesWithoutIdAreEmitted() {
		List<ChatModelFrame> frames = frames(response(StreamingParts.complete(TextPart.of("Sunny"), 0)),
				response(StreamingParts.complete(TextPart.of(" in Paris"), 0)));

		assertThat(frames).hasSize(5)
			.startsWith(new TextDelta("Sunny"), new TextDelta(" in Paris"), new TextComplete("Sunny"),
					new TextComplete(" in Paris"));
		assertThat(text(frames)).isEqualTo("Sunny in Paris");
	}

	@Test
	void reasoningPartsAreReasoningDeltasThenOneCompleteReasoning() {
		List<ChatModelFrame> frames = frames(response(StreamingParts.partial(ReasoningPart.of("Let me"), 0)),
				response(StreamingParts.partial(ReasoningPart.of(" think"), 0)),
				response(StreamingParts.partial(TextPart.of("Sunny"), 1)));

		assertThat(frames).hasSize(6)
			.startsWith(new ReasoningDelta("Let me", null), new ReasoningDelta(" think", null), new TextDelta("Sunny"),
					new ReasoningComplete("Let me think", null), new TextComplete("Sunny"));
		assertThat(response(frames).getResult().getOutput().getReasoning()).singleElement()
			.extracting(ReasoningPart::text)
			.isEqualTo("Let me think");
	}

	@Test
	void toolCallsAreOnlyEmittedComplete() {
		List<ChatModelFrame> frames = frames(
				response(StreamingParts.partial(
						ToolCallPart.of(new AssistantMessage.ToolCall("1", "function", "getWeather", "{\"city\"")), 0)),
				response(StreamingParts.partial(
						ToolCallPart.of(new AssistantMessage.ToolCall("1", "function", "getWeather", ":\"Paris\"}")),
						0)),
				response(StreamingParts.complete(
						ToolCallPart
							.of(new AssistantMessage.ToolCall("1", "function", "getWeather", "{\"city\":\"Paris\"}")),
						0)));

		assertThat(frames).hasSize(2);
		assertThat(frames.get(0)).isEqualTo(new ToolCallComplete(
				new AssistantMessage.ToolCall("1", "function", "getWeather", "{\"city\":\"Paris\"}")));
		assertThat(frames.get(1)).isInstanceOf(End.class);
	}

	@Test
	void emptyStreamHasOnlyAnEndWithAnEmptyResponse() {
		List<ChatModelFrame> frames = frames();

		assertThat(frames).hasSize(1);
		assertThat(text(frames)).isEmpty();
	}

	@Test
	void wholeResponseFramesAreComplete() {
		AssistantMessage.ToolCall toolCall = new AssistantMessage.ToolCall("1", "function", "getWeather", "{}");
		ChatResponse response = response(ReasoningPart.of("Let me think"), TextPart.of("Checking"),
				ToolCallPart.of(toolCall));

		assertThat(ChatModelFrames.from(response)).containsExactly(new ReasoningComplete("Let me think", null),
				new TextComplete("Checking"), new ToolCallComplete(toolCall), new End(response));
	}

	@Test
	void consumeGivesTheFramesButTheEndAndReturnsTheResponse() {
		List<Content> consumed = new ArrayList<>();
		ChatResponse response = ChatModelFrames.consume(
				ChatModelFrames.from(Flux.just(response(TextPart.of("Sunny")), response(TextPart.of(" in Paris")))),
				consumed::add);

		assertThat(consumed).containsExactly(new TextDelta("Sunny"), new TextDelta(" in Paris"),
				new TextComplete("Sunny in Paris"));
		assertThat(response.getResult().getOutput().getText()).isEqualTo("Sunny in Paris");
	}

	/**
	 * Repeated since it depends on the timing between the thread of the model and the
	 * consumer: a few percents of the responses were empty.
	 */
	@Test
	void responseStreamedFromAnotherThreadIsNotLost() {
		List<ChatResponse> chunks = Collections.nCopies(40, response(TextPart.of("Sunny ")));
		for (int i = 0; i < 5000; i++) {
			ChatResponse response = ChatModelFrames
				.consume(ChatModelFrames.from(Flux.fromIterable(chunks).publishOn(Schedulers.boundedElastic())));

			assertThat(response.getResult().getOutput().getText()).isEqualTo("Sunny ".repeat(40));
		}
	}

	@Test
	void streamedFramesAreDeltasThenCompletesThenEnd() {
		List<ChatModelFrame> frames = frames(response(TextPart.of("Sunny")), response(TextPart.of(" in Paris")));

		assertThat(frames).extracting(frame -> frame.getClass().getInterfaces()[0])
			.containsExactly(Delta.class, Delta.class, Complete.class, ChatModelFrame.class);
	}

	private static ChatResponse response(MessagePart... parts) {
		return new ChatResponse(List.of(new Generation(AssistantMessage.builder().parts(List.of(parts)).build())));
	}

	private static List<ChatModelFrame> frames(ChatResponse... responses) {
		List<ChatModelFrame> frames = ChatModelFrames.from(Flux.just(responses)).collectList().block();
		assertThat(frames).isNotNull().last().isInstanceOf(End.class);
		return frames;
	}

	private static ChatResponse response(List<ChatModelFrame> frames) {
		return ChatModelFrames.consume(Flux.fromIterable(frames));
	}

	private static String text(List<ChatModelFrame> frames) {
		return response(frames).getResult().getOutput().getText();
	}

}
