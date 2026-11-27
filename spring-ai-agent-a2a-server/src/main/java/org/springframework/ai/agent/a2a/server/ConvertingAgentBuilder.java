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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;

import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.DataPart;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.TextPart;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.agent.AbstractAgentBuilder;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.core.ResolvableType;
import org.springframework.util.Assert;

/**
 * Builder of {@link ConvertingAgent}.
 * <p>
 * Without an explicit {@link #inputConverter input converter}, a single {@link TextPart}
 * is converted to a {@code String} and a single {@link DataPart} is converted to the
 * input type of the delegate. Without an explicit {@link #outputConverter output
 * converter}, a {@code String} becomes an artifact with a single {@link TextPart}, a
 * {@code List} becomes one artifact per element and any other value becomes an artifact
 * with a single {@link DataPart}.
 *
 * @param <I> the input type of the delegate
 * @param <O> the output type of the delegate
 * @author Eric Bottard
 * @author Ilayaperumal Gopinathan
 */
public class ConvertingAgentBuilder<I, O> extends AbstractAgentBuilder<ConvertingAgentBuilder<I, O>> {

	private static final JsonMapper JSON_MAPPER = new JsonMapper();

	final Agent<I, O> delegate;

	private @Nullable BiFunction<List<Part<?>>, ExecutionContext, I> inputConverter;

	private @Nullable BiFunction<O, ExecutionContext, List<Artifact>> outputConverter;

	ConvertingAgentBuilder(Agent<I, O> delegate) {
		Assert.notNull(delegate, "delegate must not be null");
		this.delegate = delegate;
	}

	/**
	 * Set how the parts of the incoming message are converted to the input of the
	 * delegate.
	 */
	public ConvertingAgentBuilder<I, O> inputConverter(BiFunction<List<Part<?>>, ExecutionContext, I> inputConverter) {
		Assert.notNull(inputConverter, "inputConverter must not be null");
		this.inputConverter = inputConverter;
		return self();
	}

	/**
	 * Set how the output of the delegate is converted to artifacts.
	 */
	public ConvertingAgentBuilder<I, O> outputConverter(
			BiFunction<O, ExecutionContext, List<Artifact>> outputConverter) {
		Assert.notNull(outputConverter, "outputConverter must not be null");
		this.outputConverter = outputConverter;
		return self();
	}

	/**
	 * Set how each element of the output of the delegate is converted to an artifact.
	 * This is only valid if the delegate returns a {@code List}.
	 */
	@SuppressWarnings("unchecked")
	public <E> ConvertingAgentBuilder<I, O> outputElementConverter(
			BiFunction<E, ExecutionContext, Artifact> outputElementConverter) {
		Assert.notNull(outputElementConverter, "outputElementConverter must not be null");
		return outputConverter((out, context) -> {
			Assert.state(out instanceof List, "outputElementConverter requires the delegate to return a List");
			return ((List<E>) out).stream().map(e -> outputElementConverter.apply(e, context)).toList();
		});
	}

	public Agent<List<Part<?>>, List<Artifact>> build() {
		return new ConvertingAgent<>(this);
	}

	BiFunction<List<Part<?>>, ExecutionContext, I> inputConverter() {
		return (this.inputConverter != null) ? this.inputConverter : this::defaultInputConverter;
	}

	BiFunction<O, ExecutionContext, List<Artifact>> outputConverter() {
		return (this.outputConverter != null) ? this.outputConverter : this::defaultOutputConverter;
	}

	@SuppressWarnings("unchecked")
	private I defaultInputConverter(List<Part<?>> parts, ExecutionContext context) {
		if (parts.size() != 1) {
			// Provide your own inputConverter logic to support these cases
			throw new UnsupportedOperationException(
					"Default conversion only supports a single part, got %d".formatted(parts.size()));
		}
		Part<?> part = parts.get(0);
		ResolvableType inputType = ResolvableType.forType(this.delegate.getInputType());
		if (part instanceof TextPart textPart && String.class.equals(inputType.resolve())) {
			return (I) textPart.text();
		}
		else if (part instanceof DataPart dataPart) {
			return JSON_MAPPER.convertValue(dataPart.data(), JSON_MAPPER.constructType(inputType.getType()));
		}
		else {
			throw new UnsupportedOperationException(
					"Unsupported conversion of %s to %s".formatted(part.getClass().getSimpleName(), inputType));
		}
	}

	private List<Artifact> defaultOutputConverter(O output, ExecutionContext context) {
		if (output instanceof List<?> list) {
			List<Artifact> result = new ArrayList<>(list.size());
			for (Object element : list) {
				result.add(artifact(element));
			}
			return result;
		}
		return List.of(artifact(output));
	}

	private static Artifact artifact(Object value) {
		Part<?> part;
		if (value instanceof CharSequence s) {
			part = new TextPart(s.toString());
		}
		else {
			var jsonStructure = JSON_MAPPER.convertValue(value, Object.class);
			part = new DataPart(jsonStructure);
		}
		return Artifact.builder().artifactId(UUID.randomUUID().toString()).parts(part).build();
	}

}
