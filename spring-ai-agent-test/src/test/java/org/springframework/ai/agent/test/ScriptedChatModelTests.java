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

package org.springframework.ai.agent.test;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * Tests for {@link ScriptedChatModel}.
 *
 * @author Sebastien Deleuze
 */
class ScriptedChatModelTests {

	@Test
	void replies() {
		ScriptedChatModel model = new ScriptedChatModel().reply("first").reply(new AssistantMessage("second"));
		assertThat(model.call(new Prompt("one")).getResult().getOutput().getText()).isEqualTo("first");
		assertThat(model.call(new Prompt("two")).getResult().getOutput().getText()).isEqualTo("second");
		assertThat(model.getPrompts()).extracting(Prompt::getContents).containsExactly("one", "two");
		assertThat(model.lastPrompt().getContents()).isEqualTo("two");
	}

	@Test
	void replyWithToolCall() {
		ScriptedChatModel model = new ScriptedChatModel().replyWithToolCall("getWeather", "{\"city\":\"Paris\"}");
		AssistantMessage output = model.call(new Prompt("weather")).getResult().getOutput();
		assertThat(output.getToolCalls()).singleElement().satisfies(toolCall -> {
			assertThat(toolCall.name()).isEqualTo("getWeather");
			assertThat(toolCall.arguments()).isEqualTo("{\"city\":\"Paris\"}");
		});
	}

	@Test
	void usage() {
		ScriptedChatModel model = new ScriptedChatModel().usage(3, 5).reply("Hello");
		ChatResponse response = model.call(new Prompt("Hi"));
		assertThat(response.getMetadata().getUsage().getPromptTokens()).isEqualTo(3);
		assertThat(response.getMetadata().getUsage().getCompletionTokens()).isEqualTo(5);
	}

	@Test
	void failure() {
		ScriptedChatModel model = new ScriptedChatModel().failure("Boom");
		assertThatIllegalStateException().isThrownBy(() -> model.call(new Prompt("Hi"))).withMessage("Boom");
	}

	@Test
	void noMoreReplies() {
		ScriptedChatModel model = new ScriptedChatModel();
		assertThatIllegalStateException().isThrownBy(() -> model.call(new Prompt("Hi")))
			.withMessageStartingWith("No more scripted replies");
	}

	@Test
	void streamSplitsTextPerWordWithToolCallsAndUsageOnLastChunk() {
		AssistantMessage reply = AssistantMessage.builder()
			.content("Hello big world")
			.properties(Map.of())
			.toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "getWeather", "{}")))
			.build();
		ScriptedChatModel model = new ScriptedChatModel().usage(3, 5).reply(reply);
		List<ChatResponse> chunks = model.stream(new Prompt("Hi")).collectList().block();
		assertThat(chunks).extracting(chunk -> chunk.getResult().getOutput().getText())
			.containsExactly("Hello", " big", " world");
		assertThat(chunks.get(0).getResult().getOutput().getToolCalls()).isEmpty();
		assertThat(chunks.get(0).getMetadata().getUsage().getTotalTokens()).isZero();
		assertThat(chunks.get(2).getResult().getOutput().getToolCalls()).hasSize(1);
		assertThat(chunks.get(2).getMetadata().getUsage().getTotalTokens()).isEqualTo(8);
	}

}
