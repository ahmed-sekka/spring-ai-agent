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

package org.springframework.ai.agent.a2a.client;

import java.util.List;
import java.util.function.BiFunction;

import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.Part;
import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ResumeState;
import org.springframework.ai.agent.a2a.client.A2ARemoteAgentBuilder.PartialBuilderWithClient;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.util.Assert;

/**
 * An {@link org.springframework.ai.agent.Agent} that calls a remote A2A agent with domain
 * types. The input is converted to the parts of a message, and the resulting artifacts
 * are converted back to the output type.
 * <p>
 * The conversion is achieved via two conversion (bi)functions. It is important to note
 * that the input converter function is not typed with {@code I} but rather with
 * {@code Object} because it is used not only to convert input, but also any resume value
 * (whose type can be different from {@code I}).
 *
 * @param <I> the input type of the agent
 * @param <O> the output type of the agent
 * @author Ilayaperumal Gopinathan
 * @author Eric Bottard
 */
public class A2ARemoteAgent<I, O> extends AbstractAgent<I, O> {

	private final A2ANativeRemoteAgent nativeAgent;

	private final BiFunction<Object, ExecutionContext, List<Part<?>>> inputConverter;

	private final BiFunction<List<Artifact>, ExecutionContext, O> outputConverter;

	A2ARemoteAgent(A2ARemoteAgentBuilder<I, O> builder, A2ANativeRemoteAgent nativeAgent,
			BiFunction<Object, ExecutionContext, List<Part<?>>> inputConverter,
			BiFunction<List<Artifact>, ExecutionContext, O> outputConverter) {
		super(builder, builder.inputType, builder.outputType);
		this.inputConverter = inputConverter;
		this.outputConverter = outputConverter;
		this.nativeAgent = nativeAgent;
	}

	/**
	 * Start building an agent calling the remote agent of the given agent card.
	 */
	public static PartialBuilderWithClient builder(AgentCard agentCard) {
		return new PartialBuilderWithClient(agentCard);
	}

	@Override
	public @Nullable String getName() {
		return this.nativeAgent.getName();
	}

	@Override
	public @Nullable String getDescription() {
		return this.nativeAgent.getDescription();
	}

	@Override
	protected O execute(I input, ExecutionContext context) {
		List<Part<?>> parts = this.inputConverter.apply(input, context);
		List<Artifact> artifacts = this.nativeAgent.execute(parts, context);
		return this.outputConverter.apply(artifacts, context);
	}

	@Override
	protected O resume(ExecutionContext context) {
		context.restoreResumeState(ResumeState.class);
		Object answer = context.consumeResumeValue(ParameterizedTypeReference.forType(Object.class));
		Assert.state(answer != null, "No value to resume the remote agent with");

		List<Part<?>> parts = this.inputConverter.apply(answer, context);
		// calling the protected resumeWithParts() method is important
		// We don't want to call nativeAgent.resume() b/c we're doing the resumeState
		// consumption ourselves
		List<Artifact> artifacts = this.nativeAgent.resumeWithParts(parts, context);
		return this.outputConverter.apply(artifacts, context);
	}

}
