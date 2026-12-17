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

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AttributeAccessor;
import org.springframework.ai.agent.AttributeKey;
import org.springframework.ai.agent.chatclient.ChatClientAgent;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.builtins.ToolCallLoop;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.agent.tools.AttributeAwareToolCallback;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.definition.ToolDefinition;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for the {@link ToolContext} and the attributes given to tools.
 *
 * @author Sebastien Deleuze
 */
class ToolContextTests {

	private static final AttributeKey<String> CALLER = AttributeKey.of("caller", String.class);

	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void toolContextIsSerializableAndAttributesAreGivenAfterInterceptors(boolean chatClient) {
		List<String> calls = new CopyOnWriteArrayList<>();
		AttributeAwareToolCallback tool = new AttributeAwareToolCallback() {

			@Override
			public ToolDefinition getToolDefinition() {
				return ToolDefinition.builder().name("inspect").description("Inspect").inputSchema("{}").build();
			}

			@Override
			public String call(String input, @Nullable ToolContext toolContext, AttributeAccessor attributes) {
				assertThat(toolContext).isNotNull();
				calls.add(JsonMapper.shared().writeValueAsString(toolContext.getContext()));
				calls.add(attributes.getAttribute(CALLER));
				return "ok";
			}

		};
		ToolCallInterceptor interceptor = (jp, name, arguments, context) -> {
			context.setAttribute(CALLER, "alice");
			return jp.proceed(name, arguments, context);
		};
		ScriptedChatModel model = new ScriptedChatModel().replyWithToolCall("inspect", "{}").reply("done");
		Agent<String, String> agent = chatClient ? ChatClientAgent.builder(
				ChatClient.builder(model).defaultTools(tool).defaultToolContext(Map.of("application", "value")).build())
			.interceptor(interceptor)
			.build()
				: ModelGraphAgent.builder(ToolCallLoop.create(), model)
					.toolCallbacks(tool)
					.interceptor(interceptor)
					.build();

		assertThat(agent.result("hello").output()).isEqualTo("done");
		assertThat(calls).containsExactly(chatClient ? "{\"application\":\"value\"}" : "{}", "alice");
	}

}
