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

package org.springframework.ai.graph

import org.springframework.core.ParameterizedTypeReference

/**
 * Extension for [Graph.PartialBuilder.inputType] providing an `inputType<Foo>()` variant
 * leveraging Kotlin reified type parameters, which allows capturing generic types such
 * as `inputType<List<String>>()`. It returns a [GraphPartialBuilderWithInputType], which provides an
 * `outputType<Foo>()` variant as well.
 *
 * @author Sebastien Deleuze
 */
inline fun <reified I : Any> Graph.PartialBuilder.inputType(): GraphPartialBuilderWithInputType<I> =
	GraphPartialBuilderWithInputType(inputType(object : ParameterizedTypeReference<I>() {}))

/**
 * Kotlin wrapper of [Graph.PartialBuilderWithInputType], returned by the `inputType<Foo>()` extension.
 *
 * Kotlin does not support partially specified type arguments, so an extension function
 * of Graph.PartialBuilderWithInputType would have to declare the input type as a second type parameter, leading
 * to `outputType<_, Foo>()`. Declaring `outputType` as a member of this wrapper allows
 * `outputType<Foo>()`, leveraging Kotlin reified type parameters to capture generic types
 * such as `outputType<List<String>>()`.
 *
 * @author Sebastien Deleuze
 */
class GraphPartialBuilderWithInputType<I : Any>(@PublishedApi internal val delegate: Graph.PartialBuilderWithInputType<I>) {

	inline fun <reified O : Any> outputType(): Graph.PartialBuilderWithOutputType<I, O> =
		delegate.outputType(object : ParameterizedTypeReference<O>() {})

	fun <O : Any> outputType(clazz: Class<O>): Graph.PartialBuilderWithOutputType<I, O> = delegate.outputType(clazz)

	fun <O : Any> outputType(type: ParameterizedTypeReference<O>): Graph.PartialBuilderWithOutputType<I, O> = delegate.outputType(type)

}

/**
 * Extension for [Graph.SequencePartialBuilder.inputType] providing an `inputType<Foo>()`
 * variant leveraging Kotlin reified type parameters, which allows capturing generic types
 * such as `inputType<List<String>>()`.
 *
 * @author Sebastien Deleuze
 */
inline fun <reified I : Any> Graph.SequencePartialBuilder.inputType(): Graph.SequenceBuilder<I, I> =
	inputType(object : ParameterizedTypeReference<I>() {})

/**
 * Extension for [Graph.TransformedSequenceBuilder.outputType] providing an `outputType()`
 * variant leveraging Kotlin reified type parameters: the output type is the result type
 * of the conversion inferred by the compiler, generic types such as `List<String>`
 * included.
 *
 * @author Sebastien Deleuze
 */
inline fun <I : Any, reified O : Any> Graph.TransformedSequenceBuilder<I, O>.outputType(): Graph.SequenceBuilder<I, O> =
	outputType(object : ParameterizedTypeReference<O>() {})
