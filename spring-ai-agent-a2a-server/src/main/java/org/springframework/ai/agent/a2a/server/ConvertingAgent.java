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

package org.springframework.ai.agent.a2a.server;

import java.util.List;
import java.util.function.BiFunction;

import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.Part;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.core.ParameterizedTypeReference;

/**
 * An {@link Agent} that exposes an agent working with domain types as an A2A agent: the
 * parts of the incoming message are converted to the input of the delegate, and its
 * output is converted to artifacts.
 * <p>
 * Conversions are done with the {@link ConvertingAgentBuilder#inputConverter() input
 * converter} and the {@link ConvertingAgentBuilder#outputConverter() output converter} of
 * the builder, which have simple defaults.
 * <p>
 * Resumability of a {@link ConvertingAgent} is currently not supported.
 *
 * @param <I> the input type of the delegate
 * @param <O> the output type of the delegate
 * @author Eric Bottard
 * @author Ilayaperumal Gopinathan
 * @see #builder(Agent)
 */
public class ConvertingAgent<I, O> extends AbstractAgent<List<Part<?>>, List<Artifact>> {

	private static final ParameterizedTypeReference<List<Part<?>>> PARTS_TYPE_REF = new ParameterizedTypeReference<>() {
	};

	private static final ParameterizedTypeReference<List<Artifact>> ARTIFACTS_TYPE_REF = new ParameterizedTypeReference<>() {
	};

	private final Agent<I, O> delegate;

	private final BiFunction<List<Part<?>>, ExecutionContext, I> inputConverter;

	private final BiFunction<O, ExecutionContext, List<Artifact>> outputConverter;

	ConvertingAgent(ConvertingAgentBuilder<I, O> builder) {
		super(builder, PARTS_TYPE_REF, ARTIFACTS_TYPE_REF);
		this.delegate = builder.delegate;
		this.inputConverter = builder.inputConverter();
		this.outputConverter = builder.outputConverter();
	}

	public static <I1, O1> ConvertingAgentBuilder<I1, O1> builder(Agent<I1, O1> delegate) {
		return new ConvertingAgentBuilder<>(delegate);
	}

	@Override
	protected List<Artifact> execute(List<Part<?>> input, ExecutionContext context) {
		I in = this.inputConverter.apply(input, context);
		O out = this.delegate.result(in, context.getRunId()).output();
		return this.outputConverter.apply(out, context);
	}

	// TODO: currently not supported. Update class Javadoc if this evolves
	@Override
	protected List<Artifact> resume(ExecutionContext context) {
		return super.resume(context);
	}

}
