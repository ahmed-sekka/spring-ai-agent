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

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatIllegalStateException
import org.junit.jupiter.api.Test
import org.springframework.core.ParameterizedTypeReference

/**
 * Tests for [graph] and [GraphDsl].
 *
 * @author Sebastien Deleuze
 */
class GraphDslTests {

	@Test
	fun `input and output types with simple types`() {
		val graph = graph<String, String> {
			start then end
		}

		assertThat(graph.inputType).isEqualTo(object : ParameterizedTypeReference<String>() {})
		assertThat(graph.outputType).isEqualTo(object : ParameterizedTypeReference<String>() {})
	}

	@Test
	fun `input and output types with generic types`() {
		val graph = graph<List<String>, List<String>> {
			start then end
		}

		assertThat(graph.inputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(graph.outputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(graph.inputType).isNotEqualTo(object : ParameterizedTypeReference<List<Int>>() {})
	}

	@Test
	fun `nodes without context`() {
		lateinit var split: Node<String, List<String>>
		graph<String, List<String>> {
			split = node("split") { it.split(" ") }
			start then split then end
		}

		assertThat(split.name).isEqualTo("split")
		assertThat(split.inputType).isEqualTo(object : ParameterizedTypeReference<String>() {})
		assertThat(split.outputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(split.contextType).isEqualTo(Any::class.java)
		assertThat(split.execute("a b", Any())).containsExactly("a", "b")
	}

	@Test
	fun `nodes with context`() {
		lateinit var greet: Node<String, String>
		val graph = graph<String, String> {
			val upper = node<String, String, CharSequence>("upper") { name, _ -> name.uppercase() }
			greet = node<String, String, StringBuilder>("greet") { name, sb -> sb.append(name).toString() }
			start then upper then greet then end
		}

		assertThat(greet.contextType).isEqualTo(StringBuilder::class.java)
		assertThat(greet.execute("Bob", StringBuilder("Hi "))).isEqualTo("Hi Bob")
		assertThat(graph.contextType).isEqualTo(StringBuilder::class.java)
	}

	@Test
	fun `nodes with incompatible contexts`() {
		assertThatIllegalStateException().isThrownBy {
			graph<String, String> {
				val first = node<String, String, StringBuilder>("first") { s, _ -> s }
				val second = node<String, String, Number>("second") { s, _ -> s }
				start then first then second then end
			}
		}.withMessageContaining("incompatible context types")
	}

	@Test
	fun `nodes with the same name`() {
		assertThatIllegalStateException().isThrownBy {
			graph<String, String> {
				start then node("trim") { it.trim() } then node("trim") { it.trim() } then end
			}
		}.withMessageContaining("already contains a node named 'trim'")
	}

	@Test
	fun `chained edges`() {
		lateinit var trim: Node<String, String>
		lateinit var length: Node<String, Int>
		val graph = graph<String, Int> {
			trim = node("trim") { it.trim() }
			length = node("length") { it.length }
			start then trim then length then end
		}

		assertThat(graph.nodes).containsExactlyInAnyOrder(graph.startNode, trim, length, graph.endNode)
		assertThat(graph.resolveOutgoingEdge(graph.startNode, " a ").destination).isSameAs(trim)
		assertThat(graph.resolveOutgoingEdge(trim, "a").destination).isSameAs(length)
		assertThat(graph.resolveOutgoingEdge(length, 1).destination).isSameAs(graph.endNode)
	}

	@Test
	fun `node created outside of the DSL`() {
		val length = Node.builder("length").inputType<String>().outputType<Int>().action { it.length }.build()
		val graph = graph<String, Int> {
			start then length then end
		}

		assertThat(graph.requireNode("length")).isSameAs(length)
	}

	@Test
	fun `conditional edges tested in insertion order`() {
		lateinit var trim: Node<String, String>
		val graph = graph<String, String> {
			trim = node("trim") { it.trim() }
			edge(start, trim) { it.isNotBlank() }
			edge(start, end)
			trim then end
		}

		assertThat(graph.resolveOutgoingEdge(graph.startNode, " a ").destination).isSameAs(trim)
		assertThat(graph.resolveOutgoingEdge(graph.startNode, "  ").destination).isSameAs(graph.endNode)
	}

	@Test
	fun `transforming edges`() {
		lateinit var trim: Node<String, String>
		lateinit var length: Node<String, Int>
		val graph = graph<Int, Int> {
			trim = node("trim") { it.trim() }
			length = node("length") { it.length }
			transformingEdge(start, trim, condition = { it > 0 }) { "  ".repeat(it) + "x" }
			transformingEdge(start, length) { "-".repeat(-it) }
			transformingEdge(trim, end) { it.length }
			length then end
		}

		val positive = graph.resolveOutgoingEdge(graph.startNode, 2)
		assertThat(positive.destination).isSameAs(trim)
		assertThat(positive.transformer.apply(2)).isEqualTo("    x")
		val negative = graph.resolveOutgoingEdge(graph.startNode, -3)
		assertThat(negative.destination).isSameAs(length)
		assertThat(negative.transformer.apply(-3)).isEqualTo("---")
		assertThat(graph.resolveOutgoingEdge(trim, "abc").transformer.apply("abc")).isEqualTo(3)
	}

	@Test
	fun `cycle`() {
		lateinit var decrement: Node<Int, Int>
		val graph = graph<Int, Int> {
			decrement = node("decrement") { it - 1 }
			start then decrement
			edge(decrement, decrement) { it > 0 }
			decrement then end
		}

		assertThat(graph.resolveOutgoingEdge(decrement, 1).destination).isSameAs(decrement)
		assertThat(graph.resolveOutgoingEdge(decrement, 0).destination).isSameAs(graph.endNode)
	}

	@Test
	fun `edge to the start node`() {
		assertThatIllegalStateException().isThrownBy {
			graph<String, String> {
				node<String, String>("trim") { it.trim() } then start
			}
		}.withMessageContaining("Edge to the start node")
	}

}
