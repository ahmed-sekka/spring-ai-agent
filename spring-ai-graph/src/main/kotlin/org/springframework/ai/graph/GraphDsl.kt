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

import java.util.function.Function
import java.util.function.Predicate

/**
 * Kotlin DSL for building a [Graph] with its nodes and edges, leveraging Kotlin reified
 * type parameters to capture the input and output types of the graph and of its nodes,
 * generic types such as `List<String>` included.
 *
 * ```kotlin
 * val graph = graph<String, Int> {
 *     val trim = node<String, String>("trim") { it.trim() }
 *     val length = node<String, Int>("length") { it.length }
 *     start then trim then length then end
 * }
 * ```
 *
 * Use [Graph.sequence] for a linear graph converting values between its steps.
 *
 * @author Sebastien Deleuze
 * @param I the input type of the graph
 * @param O the output type of the graph
 * @see GraphDsl
 */
inline fun <reified I : Any, reified O : Any> graph(crossinline dsl: GraphDsl<I, O>.() -> Unit): Graph<I, O> =
	Graph.builder().inputType<I>().outputType<O>().build { GraphDsl(it).dsl() }

/**
 * Base class of the Kotlin DSLs declaring the nodes of a [Graph] and wiring its edges,
 * like [GraphDsl]. Subclasses can create nodes needing a context of the type they know
 * the graph will run with.
 *
 * A node belongs to the graph once it is wired with an edge. Nodes created elsewhere,
 * like built-in ones, can be wired as well. Like with [Graph.GraphBuilder], the outgoing
 * edges of a node are tested in the order they were added, and cycles are allowed.
 *
 * @author Sebastien Deleuze
 * @param I the input type of the graph
 * @param O the output type of the graph
 */
abstract class AbstractGraphDsl<I : Any, O : Any>(private val builder: Graph.GraphBuilder<I, O>) {

	/**
	 * The input pseudo-node of the graph, emitting its input.
	 */
	val start: Node<I, I>
		get() = builder.start

	/**
	 * The output pseudo-node of the graph, consuming its output.
	 */
	val end: Node<O, O>
		get() = builder.end

	/**
	 * Create a node named [name] whose [action] needs no context.
	 * @param T the input type of the node
	 * @param R the output type of the node
	 */
	inline fun <reified T : Any, reified R : Any> node(name: String, noinline action: (T) -> R): Node<T, R> =
		Node.builder(name).inputType<T>().outputType<R>().action(action).build()

	/**
	 * Add an unconditional edge from this node to [to], and return [to] so that edges
	 * can be chained, like `start then trim then length then end`.
	 */
	infix fun <T : Any, R : Any> Node<*, T>.then(to: Node<T, R>): Node<T, R> {
		builder.edge(this, to)
		return to
	}

	/**
	 * Add an edge from [from] to [to], only taken when the output of [from] matches
	 * [condition], if any.
	 */
	fun <T : Any> edge(from: Node<*, T>, to: Node<T, *>, condition: ((T) -> Boolean)? = null) {
		builder.conditionalEdge(from, to, condition?.let { Predicate(it) })
	}

	/**
	 * Add an edge from [from] to [to], converting the output of [from] to the input of
	 * [to] with [transformer], and only taken when the output of [from] matches
	 * [condition], if any.
	 */
	fun <F : Any, T : Any> transformingEdge(from: Node<*, F>, to: Node<T, *>, condition: ((F) -> Boolean)? = null,
			transformer: (F) -> T) {
		builder.edge(from, to, condition?.let { Predicate(it) }, Function(transformer))
	}

}

/**
 * Kotlin DSL to declare the nodes of a [Graph] and wire its edges, provided by [graph].
 *
 * @author Sebastien Deleuze
 * @param I the input type of the graph
 * @param O the output type of the graph
 */
class GraphDsl<I : Any, O : Any>(builder: Graph.GraphBuilder<I, O>) : AbstractGraphDsl<I, O>(builder) {

	/**
	 * Create a node named [name] whose [action] needs a context of type [C], provided by
	 * the code running the graph.
	 * @param T the input type of the node
	 * @param R the output type of the node
	 * @param C the type of context the node needs
	 */
	inline fun <reified T : Any, reified R : Any, reified C : Any> node(name: String,
			noinline action: (T, C) -> R): Node<T, R> =
		Node.builder(name).inputType<T>().outputType<R>().action(C::class.java, action).build()

}
