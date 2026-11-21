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

import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.tools.ToolCallInterceptor;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallCompletedEvent;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallFailedEvent;
import org.springframework.ai.agent.tools.ToolEvent.ToolCallStartedEvent;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

/**
 * A {@link ToolCallback} that runs the call it delegates to through the
 * {@link ToolCallInterceptor}s of a run, and publishes its tool events. The delegate is
 * called with the arguments the interceptors proceed with, a tool name changed by an
 * interceptor being ignored.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
final class InterceptedToolCallback implements ToolCallback {

	private static final JsonMapper ARGUMENTS_MAPPER = JsonMapper.builder()
		.enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
		.enable(JsonNodeFeature.WRITE_PROPERTIES_SORTED)
		.build();

	private final ToolCallback delegate;

	private final ExecutionContext context;

	InterceptedToolCallback(ToolCallback delegate, ExecutionContext context) {
		this.delegate = delegate;
		this.context = context;
	}

	@Override
	public ToolDefinition getToolDefinition() {
		return this.delegate.getToolDefinition();
	}

	@Override
	public ToolMetadata getToolMetadata() {
		return this.delegate.getToolMetadata();
	}

	@Override
	public String call(String toolInput) {
		return call(toolInput, null);
	}

	@Override
	public String call(String toolInput, @Nullable ToolContext toolContext) {
		String name = getToolDefinition().name();
		String path = this.context.getPath();
		this.context.getPipeline().publish(new ToolCallStartedEvent(path, name, toolInput));
		String result;
		try {
			result = this.context.withInterruptionPoint(interruptionPoint(name, toolInput),
					() -> this.context.getPipeline()
						.intercept(ToolCallInterceptor.class,
								(toolName, arguments, ctx) -> this.delegate.call(arguments, toolContext))
						.proceed(name, toolInput, this.context));
		}
		catch (RuntimeException ex) {
			this.context.getPipeline().publish(new ToolCallFailedEvent(path, name, toolInput, ex));
			throw ex;
		}
		this.context.getPipeline().publish(new ToolCallCompletedEvent(path, name, toolInput, result));
		return result;
	}

	/**
	 * Return the name of the interruption point of a tool call, identified by its tool
	 * name and arguments since its id is not available. The model is called again on
	 * resume, so JSON arguments are normalized, ignoring whitespace and object property
	 * order, while other arguments are kept as-is.
	 */
	static String interruptionPoint(String name, String arguments) {
		return name + "(" + normalize(arguments) + ")";
	}

	private static String normalize(String arguments) {
		try {
			return ARGUMENTS_MAPPER.writeValueAsString(ARGUMENTS_MAPPER.readValue(arguments, JsonNode.class));
		}
		catch (JacksonException ex) {
			// Keep non-JSON arguments as-is and let the tool handle malformed input.
			return arguments;
		}
	}

}
