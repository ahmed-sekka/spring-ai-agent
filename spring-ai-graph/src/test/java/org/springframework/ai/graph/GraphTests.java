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

import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

import org.junit.jupiter.api.Test;

import org.springframework.core.ParameterizedTypeReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * The graph library is agnostic of the context given to nodes: these tests use plain JDK
 * types as contexts.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class GraphTests {

	@Test
	void nodeExecutesWithTheContextTypeItNeeds() {
		Node<String, String> node = Node.builder("node")
			.inputType(String.class)
			.outputType(String.class)
			.action(StringBuilder.class, (s, sb) -> sb.append(s).toString())
			.build();

		assertThat(node.getContextType()).isEqualTo(StringBuilder.class);
		assertThat(node.execute("b", new StringBuilder("a"))).isEqualTo("ab");
		assertThatIllegalArgumentException().isThrownBy(() -> node.execute("b", "not a StringBuilder"))
			.withMessageContaining("Node 'node'");
	}

	@Test
	void nodeResumesWithoutInputWithItsRequiredContext() {
		Node<String, Integer> node = Node.builder("node")
			.inputType(String.class)
			.outputType(Integer.class)
			.action(CharSequence.class, (input, context) -> input.length())
			.resumeAction(StringBuilder.class, StringBuilder::length)
			.build();

		assertThat(node.getContextType()).isEqualTo(StringBuilder.class);
		assertThat(node.execute("abc", new StringBuilder("hello"))).isEqualTo(3);
		assertThat(node.resume(new StringBuilder("hello"))).isEqualTo(5);
		assertThatIllegalArgumentException().isThrownBy(() -> node.resume("not a StringBuilder"))
			.withMessageContaining("Node 'node'");
	}

	@Test
	void nodeWithoutResumeActionCannotResume() {
		Node<String, Integer> node = Node.builder("node")
			.inputType(String.class)
			.outputType(Integer.class)
			.action(String::length)
			.build();

		assertThatIllegalStateException().isThrownBy(() -> node.resume(new Object()))
			.withMessage("Node 'node' has no resume action");
	}

	@Test
	void incompatibleResumeContextTypeIsRejected() {
		assertThatIllegalStateException()
			.isThrownBy(() -> Node.builder("node")
				.inputType(String.class)
				.outputType(Integer.class)
				.action(String.class, (input, context) -> input.length())
				.resumeAction(StringBuilder.class, StringBuilder::length))
			.withMessageContaining("Node 'node': incompatible context types");
	}

	@Test
	void nodeWithoutContext() {
		Node<String, Integer> node = Node.builder("node")
			.inputType(String.class)
			.outputType(Integer.class)
			.action(String::length)
			.build();

		assertThat(node.getContextType()).isEqualTo(Object.class);
		assertThat(node.execute("abc", new Object())).isEqualTo(3);
	}

	@Test
	void graphContextTypeIsTheMostSpecificOne() {
		Node<String, String> first = Node.builder("first")
			.inputType(String.class)
			.outputType(String.class)
			.action(CharSequence.class, (s, cs) -> s)
			.build();
		Node<String, String> second = Node.builder("second")
			.inputType(String.class)
			.outputType(String.class)
			.action(String.class, (s, string) -> s)
			.requireContext(Comparable.class)
			.build();
		Graph<String, String> graph = Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.edge(g.start, first).edge(first, second).edge(second, g.end));

		assertThat(second.getContextType()).isEqualTo(String.class);
		assertThat(graph.getContextType()).isEqualTo(String.class);
	}

	@Test
	void incompatibleContextTypesAreRejected() {
		Node<String, String> first = Node.builder("first")
			.inputType(String.class)
			.outputType(String.class)
			.action(String.class, (s, string) -> s)
			.build();
		Node<String, String> second = Node.builder("second")
			.inputType(String.class)
			.outputType(String.class)
			.action(List.class, (s, list) -> s)
			.build();

		assertThatIllegalStateException()
			.isThrownBy(() -> Graph.builder()
				.inputType(String.class)
				.outputType(String.class)
				.build(g -> g.edge(g.start, first).edge(first, second).edge(second, g.end)))
			.withMessageContaining("Node 'second': incompatible context types");
		assertThatIllegalStateException()
			.isThrownBy(() -> Node.builder("third")
				.inputType(String.class)
				.outputType(String.class)
				.action(String.class, (s, string) -> s)
				.requireContext(List.class))
			.withMessageContaining("Node 'third': incompatible context types");
	}

	@Test
	void sequenceInfersTheTypesOfTheGraphFromItsNodes() {
		Node<String, String> trim = Node.builder("trim")
			.inputType(String.class)
			.outputType(String.class)
			.action(String::trim)
			.build();
		Node<String, Integer> length = Node.builder("length")
			.inputType(String.class)
			.outputType(Integer.class)
			.action(String::length)
			.build();

		Graph<String, Integer> graph = Graph.sequence(trim).then(length).build();

		assertThat(graph.getInputType().getType()).isEqualTo(String.class);
		assertThat(graph.getOutputType().getType()).isEqualTo(Integer.class);
		assertThat(graph.getNodes()).contains(trim, length);
		assertThat(walk(graph, "  hello  ")).isEqualTo(5);
	}

	@Test
	void sequenceTransformsTheValuesBetweenItsSteps() {
		Node<String, String> greet = Node.builder("greet")
			.inputType(String.class)
			.outputType(String.class)
			.action(name -> "Hello " + name)
			.build();
		Node<Integer, Integer> twice = Node.builder("twice")
			.inputType(Integer.class)
			.outputType(Integer.class)
			.action(i -> i * 2)
			.build();

		Graph<Integer, List<String>> graph = Graph.sequence()
			.inputType(Integer.class)
			.transform(i -> "#" + i)
			.then(greet)
			.transform(String::length)
			.then(twice)
			.transform(i -> i + 1)
			.transform(i -> List.of("length", String.valueOf(i)))
			.outputType(new ParameterizedTypeReference<>() {
			})
			.build();

		assertThat(graph.getInputType().getType()).isEqualTo(Integer.class);
		assertThat(graph.getOutputType()).isEqualTo(new ParameterizedTypeReference<List<String>>() {
		});
		// "Hello #42" has 9 characters
		assertThat(walk(graph, 42)).isEqualTo(List.of("length", "19"));
	}

	@Test
	void sequenceWithoutNode() {
		Graph<String, Integer> graph = Graph.sequence()
			.inputType(String.class)
			.transform(String::length)
			.outputType(Integer.class)
			.build();

		assertThat(graph.getNodes()).containsExactlyInAnyOrder(graph.getStartNode(), graph.getEndNode());
		assertThat(walk(graph, "abc")).isEqualTo(3);
	}

	@Test
	void sequenceRejectsANodeAddedTwice() {
		Node<String, String> same = Node.builder("same")
			.inputType(String.class)
			.outputType(String.class)
			.action(s -> s)
			.build();

		assertThatIllegalStateException().isThrownBy(() -> Graph.sequence(same).then(same))
			.withMessageContaining("Node 'same' is already in the sequence");
	}

	@Test
	void sequenceRejectsANodeWithTheSameNameAsAnother() {
		Node<String, String> first = Node.builder("same")
			.inputType(String.class)
			.outputType(String.class)
			.action(s -> s)
			.build();
		Node<String, String> second = Node.builder("same")
			.inputType(String.class)
			.outputType(String.class)
			.action(s -> s)
			.build();

		assertThatIllegalStateException().isThrownBy(() -> Graph.sequence(first).then(second))
			.withMessageContaining("Sequence already contains another node named 'same'");
	}

	@Test
	void builderRejectsTwoNodesWithTheSameName() {
		Node<String, String> first = identity("same");
		Node<String, String> second = identity("same");

		assertThatIllegalStateException()
			.isThrownBy(() -> Graph.builder()
				.inputType(String.class)
				.outputType(String.class)
				.build(g -> g.edge(g.start, first).edge(first, second).edge(second, g.end)))
			.withMessage("Graph already contains a node named 'same'");
	}

	@Test
	void builderRejectsEdgesLeavingTheEndOrEnteringTheStart() {
		Node<String, String> node = identity("node");

		assertThatIllegalStateException()
			.isThrownBy(() -> Graph.builder()
				.inputType(String.class)
				.outputType(String.class)
				.build(g -> g.edge(g.start, node).edge(node, g.end).edge(g.end, node)))
			.withMessage("Edge from the end node, trying to go back to 'node'");
		assertThatIllegalStateException()
			.isThrownBy(() -> Graph.builder()
				.inputType(String.class)
				.outputType(String.class)
				.build(g -> g.edge(g.start, node).edge(node, g.start)))
			.withMessage("Edge to the start node, trying to go back from 'node'");
	}

	@Test
	void firstOutgoingEdgeAcceptingTheValueIsTaken() {
		Node<String, String> lower = Node.builder("lower")
			.inputType(String.class)
			.outputType(String.class)
			.action(s -> s.toLowerCase(Locale.ROOT))
			.build();
		Node<String, String> upper = Node.builder("upper")
			.inputType(String.class)
			.outputType(String.class)
			.action(s -> s.toUpperCase(Locale.ROOT))
			.build();
		Graph<String, String> graph = Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.conditionalEdge(g.start, lower, s -> s.startsWith("a"))
				.conditionalEdge(g.start, upper, s -> s.length() > 1)
				.edge(lower, g.end)
				.edge(upper, g.end));

		// Both conditions accept "aB": the edge added first wins
		assertThat(walk(graph, "aB")).isEqualTo("ab");
		assertThat(walk(graph, "bC")).isEqualTo("BC");
		assertThatIllegalStateException().isThrownBy(() -> walk(graph, "b"))
			.withMessage("Could not transition out of " + graph.getStartNode().getName());
	}

	@Test
	void nodeCanBeSharedBetweenGraphs() {
		Node<String, String> upper = Node.builder("upper")
			.inputType(String.class)
			.outputType(String.class)
			.action(s -> s.toUpperCase(Locale.ROOT))
			.build();
		Node<String, String> exclaim = Node.builder("exclaim")
			.inputType(String.class)
			.outputType(String.class)
			.action(s -> s + "!")
			.build();

		Graph<String, String> first = Graph.sequence(upper).build();
		Graph<String, String> second = Graph.sequence(upper).then(exclaim).build();

		assertThat(walk(first, "a")).isEqualTo("A");
		assertThat(walk(second, "a")).isEqualTo("A!");
	}

	@Test
	void requireNode() {
		Node<String, String> node = identity("node");
		Graph<String, String> graph = Graph.sequence(node).build();

		assertThat(graph.requireNode("node")).isSameAs(node);
		assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> graph.requireNode("missing"))
			.withMessage("Node 'missing' does not exist");
	}

	private static Node<String, String> identity(String name) {
		return Node.builder(name).inputType(String.class).outputType(String.class).action(s -> s).build();
	}

	/**
	 * Walk a graph whose nodes need no context.
	 */
	@SuppressWarnings({ "rawtypes", "unchecked" })
	private static Object walk(Graph<?, ?> graph, Object input) {
		Node node = graph.getStartNode();
		Object value = input;
		while (true) {
			Edge edge = graph.resolveOutgoingEdge(node, value);
			node = edge.getDestination();
			value = edge.getTransformer().apply(value);
			if (node == graph.getEndNode()) {
				return value;
			}
			value = node.execute(value, new Object());
		}
	}

}
