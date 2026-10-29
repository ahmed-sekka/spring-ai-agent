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
import org.junit.jupiter.api.Test
import org.springframework.core.ParameterizedTypeReference

/**
 * Tests for [Graph] Kotlin extensions.
 *
 * @author Sebastien Deleuze
 */
class GraphExtensionsTests {

	@Test
	fun `inputType and outputType with simple types`() {
		val graph = Graph.builder()
			.inputType<String>()
			.outputType<String>()
			.build { g -> g.edge(g.start, g.end) }

		assertThat(graph.inputType).isEqualTo(object : ParameterizedTypeReference<String>() {})
		assertThat(graph.outputType).isEqualTo(object : ParameterizedTypeReference<String>() {})
	}

	@Test
	fun `inputType and outputType with generic types`() {
		val graph = Graph.builder()
			.inputType<List<String>>()
			.outputType<List<String>>()
			.build { g -> g.edge(g.start, g.end) }

		assertThat(graph.inputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(graph.outputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(graph.inputType).isNotEqualTo(object : ParameterizedTypeReference<List<Int>>() {})
	}

	@Test
	fun `sequence inputType and outputType with simple types`() {
		val graph: Graph<String, Int> = Graph.sequence()
			.inputType<String>()
			.transform { it.length }
			.outputType()
			.build()

		assertThat(graph.inputType).isEqualTo(object : ParameterizedTypeReference<String>() {})
		assertThat(graph.outputType).isEqualTo(object : ParameterizedTypeReference<Int>() {})
	}

	@Test
	fun `sequence inputType and outputType with generic types`() {
		val graph: Graph<List<String>, List<Int>> = Graph.sequence()
			.inputType<List<String>>()
			.transform { words -> words.map { it.length } }
			.outputType()
			.build()

		assertThat(graph.inputType).isEqualTo(object : ParameterizedTypeReference<List<String>>() {})
		assertThat(graph.outputType).isEqualTo(object : ParameterizedTypeReference<List<Int>>() {})
		assertThat(graph.outputType).isNotEqualTo(object : ParameterizedTypeReference<List<String>>() {})
	}

}
