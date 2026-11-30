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

package org.springframework.ai.graph;

import org.springframework.core.ParameterizedTypeReference;

/**
 * Base implementation for classes that accept an input type and produce an output type.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 * @param <I> the input type
 * @param <O> the output type
 */
public abstract class BaseTransformation<I, O> {

	private final ParameterizedTypeReference<I> inputType;

	private final ParameterizedTypeReference<O> outputType;

	/**
	 * Create a transformation with the given input and output types.
	 */
	protected BaseTransformation(ParameterizedTypeReference<I> inputType, ParameterizedTypeReference<O> outputType) {
		this.inputType = inputType;
		this.outputType = outputType;
	}

	/**
	 * Return the type of input this transformation consumes.
	 */
	public ParameterizedTypeReference<I> getInputType() {
		return this.inputType;
	}

	/**
	 * Return the type of output this transformation produces.
	 */
	public ParameterizedTypeReference<O> getOutputType() {
		return this.outputType;
	}

}
