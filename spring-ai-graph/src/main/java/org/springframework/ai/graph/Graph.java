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

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

import org.springframework.core.ParameterizedTypeReference;

/**
 * Represents a (possibly cyclic) directed graph with a single input pseudo-node and a
 * single output pseudo-node.
 * <p>
 * A graph is a collection of nodes, with unique names, and edges. It is stateless and
 * reusable if all of its nodes and edges are.
 * <p>
 * The insertion order of {@link Edge edges} is important: a node may have several
 * outgoing edges, whose conditions are tested in order.
 * <p>
 * The {@link Node#getContextType() context types} needed by the nodes of a graph must be
 * compatible (one being a subtype of the other), so that a context of the
 * {@link #getContextType() most specific one} suits every node.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 * @param <I> the input type of the graph, and thus the type that the input pseudo-node
 * pretends to emit
 * @param <O> the output type of the graph, and thus the type that the output pseudo-node
 * pretends to consume
 */
public final class Graph<I, O> extends BaseTransformation<I, O> {

	private final Map<String, Node<?, ?>> nodes = new HashMap<>();

	private final Map<Node<?, ?>, List<Edge<?, ?>>> edges = new HashMap<>();

	private final Node<I, I> startNode;

	private final Node<O, O> endNode;

	private Class<?> contextType = Object.class;

	private Graph(ParameterizedTypeReference<I> inputType, ParameterizedTypeReference<O> outputType, Node<I, I> input,
			Node<O, O> output) {
		super(inputType, outputType);
		this.startNode = input;
		this.endNode = output;
	}

	/**
	 * Start building a graph, possibly with conditional edges or cycles, by its input
	 * type, then its output type, and finally its edges.
	 * @see #sequence(Node)
	 */
	public static PartialBuilder builder() {
		return new PartialBuilder();
	}

	/**
	 * Start building a linear graph running {@code node} first, then each node added with
	 * {@link SequenceBuilder#then(Node) then(..)}. The output of a node is the input of
	 * the next one, optionally converted with {@link SequenceBuilder#transform(Function)
	 * transform(..)}.
	 * <p>
	 * Use {@link #builder()} for a graph with conditional edges or cycles.
	 */
	public static <I, O> SequenceBuilder<I, O> sequence(Node<I, O> node) {
		return sequence().inputType(node.getInputType()).then(node);
	}

	/**
	 * Start building a linear graph by its {@link SequencePartialBuilder#inputType(Class)
	 * input type}, typically to {@link SequenceBuilder#transform(Function) transform} its
	 * input before the first node.
	 * @see #sequence(Node)
	 */
	public static SequencePartialBuilder sequence() {
		return new SequencePartialBuilder();
	}

	private void addNode(Node<?, ?> node) {
		String name = node.getName();
		Node<?, ?> previous = this.nodes.put(name, node);
		if (previous != null && previous != node) {
			throw new IllegalStateException("Graph already contains a node named '%s'".formatted(name));
		}
		this.contextType = Node.mostSpecificContextType(this.contextType, node.getContextType(), "Node '" + name + "'");
	}

	/**
	 * Return the start pseudo-node of this graph, emitting the input of the graph.
	 */
	public Node<I, I> getStartNode() {
		return this.startNode;
	}

	/**
	 * Return the end pseudo-node of this graph, consuming the output of the graph.
	 */
	public Node<O, O> getEndNode() {
		return this.endNode;
	}

	/**
	 * Return an unmodifiable view of the nodes of this graph, including its start and end
	 * pseudo-nodes.
	 */
	public Collection<Node<?, ?>> getNodes() {
		return Collections.unmodifiableCollection(this.nodes.values());
	}

	/**
	 * Return the node of this graph named {@code name} or fail with
	 * {@link NoSuchElementException} if no such node exists.
	 */
	public Node<?, ?> requireNode(String name) {
		Node<?, ?> result = this.nodes.get(name);
		if (result == null) {
			throw new NoSuchElementException("Node '" + name + "' does not exist");
		}
		return result;
	}

	/**
	 * Return the first outgoing edge of {@code node}, in insertion order, whose condition
	 * accepts the given output value of the node.
	 * @throws IllegalStateException if no outgoing edge accepts the value
	 */
	@SuppressWarnings("unchecked")
	public <T> Edge<T, ?> resolveOutgoingEdge(Node<?, T> node, T value) {
		for (Edge<?, ?> edge : this.edges.getOrDefault(node, List.of())) {
			Edge<T, ?> outgoingEdge = (Edge<T, ?>) edge;
			if (outgoingEdge.getCondition().test(value)) {
				return outgoingEdge;
			}
		}
		throw new IllegalStateException("Could not transition out of " + node.getName());
	}

	/**
	 * Return the most specific {@link Node#getContextType() context type} needed by the
	 * nodes of this graph, {@code Object} if they need none.
	 */
	public Class<?> getContextType() {
		return this.contextType;
	}

	/**
	 * First stage of the graph builder, created by {@link Graph#builder()}, to declare
	 * the input type.
	 */
	public static final class PartialBuilder {

		/**
		 * Declare the input type of the graph.
		 */
		public <I> PartialBuilderWithInputType<I> inputType(Class<I> clazz) {
			return inputType(ParameterizedTypeReference.forType(clazz));
		}

		/**
		 * Declare the generic input type of the graph.
		 */
		public <I> PartialBuilderWithInputType<I> inputType(ParameterizedTypeReference<I> inputType) {
			return new PartialBuilderWithInputType<>(inputType);
		}

	}

	/**
	 * Second stage of the graph builder, to declare the output type.
	 */
	public static final class PartialBuilderWithInputType<I> {

		private final ParameterizedTypeReference<I> inputType;

		/**
		 * Create a builder stage for a graph with the given input type.
		 */
		public PartialBuilderWithInputType(ParameterizedTypeReference<I> inputType) {
			this.inputType = inputType;
		}

		/**
		 * Declare the output type of the graph.
		 */
		public <O> PartialBuilderWithOutputType<I, O> outputType(Class<O> outputType) {
			return outputType(ParameterizedTypeReference.forType(outputType));
		}

		/**
		 * Declare the generic output type of the graph.
		 */
		public <O> PartialBuilderWithOutputType<I, O> outputType(ParameterizedTypeReference<O> outputType) {
			return new PartialBuilderWithOutputType<>(this.inputType, outputType);
		}

	}

	/**
	 * Last stage of the graph builder, to declare the edges.
	 */
	public static final class PartialBuilderWithOutputType<I, O> {

		private final ParameterizedTypeReference<I> inputType;

		private final ParameterizedTypeReference<O> outputType;

		/**
		 * Create a builder stage for a graph with the given input and output types.
		 */
		public PartialBuilderWithOutputType(ParameterizedTypeReference<I> inputType,
				ParameterizedTypeReference<O> outputType) {
			this.inputType = inputType;
			this.outputType = outputType;
		}

		/**
		 * Build the graph whose edges are declared by {@code callback}, the outgoing
		 * edges of a node being tested in the order they are declared.
		 */
		public Graph<I, O> build(Consumer<GraphBuilder<I, O>> callback) {
			GraphBuilder<I, O> wiring = new GraphBuilder<>(this.inputType, this.outputType);
			callback.accept(wiring);
			return wiring.graph;
		}

	}

	/**
	 * Declares the edges of a graph, adding their source and destination nodes to it.
	 *
	 * @param <I> the input type of the graph
	 * @param <O> the output type of the graph
	 */
	public static class GraphBuilder<I, O> {

		/**
		 * The start pseudo-node of the graph, the source of its first edges.
		 */
		public final Node<I, I> start;

		/**
		 * The end pseudo-node of the graph, the destination of its last edges.
		 */
		public final Node<O, O> end;

		private final Graph<I, O> graph;

		/**
		 * Create a builder for a graph with the given input and output types.
		 */
		public GraphBuilder(ParameterizedTypeReference<I> inputType, ParameterizedTypeReference<O> outputType) {
			this.start = Node.sentinelNode("start");
			this.end = Node.sentinelNode("end");
			this.graph = new Graph<>(inputType, outputType, this.start, this.end);
		}

		/**
		 * Add an unconditional edge, without transformation.
		 */
		public <T> GraphBuilder<I, O> edge(Node<?, T> from, Node<T, ?> to) {
			return this.edge(from, to, null, null);
		}

		/**
		 * Add an edge taken if {@code condition} accepts the output of {@code from},
		 * without transformation.
		 */
		public <T> GraphBuilder<I, O> conditionalEdge(Node<?, T> from, Node<T, ?> to,
				@Nullable Predicate<T> condition) {
			return this.edge(from, to, condition, null);
		}

		/**
		 * Add an unconditional edge, applying {@code transformer} to the output of
		 * {@code from} to craft the input of {@code to}.
		 */
		public <F, T> GraphBuilder<I, O> transformingEdge(Node<?, F> from, Node<T, ?> to,
				@Nullable Function<F, T> transformer) {
			return this.edge(from, to, null, transformer);
		}

		/**
		 * Add an edge, see {@link Edge#getCondition()} and {@link Edge#getTransformer()}.
		 * @throws IllegalStateException if the edge starts from the end node or leads to
		 * the start node, if the graph already contains another node with the name of
		 * {@code source} or {@code destination}, or if their context types are
		 * incompatible with the ones of the other nodes
		 */
		public <F, T> GraphBuilder<I, O> edge(Node<?, F> source, Node<T, ?> destination,
				@Nullable Predicate<F> condition, @Nullable Function<F, T> transformer) {
			this.graph.addNode(source);
			this.graph.addNode(destination);
			Edge<F, T> edge = Edge.of(source, destination, condition, transformer);
			checkEdge(edge);
			this.graph.edges.computeIfAbsent(source, n -> new ArrayList<>(2)).add(edge);
			return this;
		}

		private void checkEdge(Edge<?, ?> edge) {
			if (edge.getSource() == this.end) {
				throw new IllegalStateException(
						"Edge from the end node, trying to go back to '%s'".formatted(edge.getDestination().getName()));
			}
			else if (edge.getDestination() == this.start) {
				throw new IllegalStateException(
						"Edge to the start node, trying to go back from '%s'".formatted(edge.getSource().getName()));
			}

		}

	}

	/**
	 * First stage of the builder of a linear graph, created by {@link Graph#sequence()}.
	 */
	public static final class SequencePartialBuilder {

		private SequencePartialBuilder() {
		}

		/**
		 * Declare the input type of the graph.
		 */
		public <I> SequenceBuilder<I, I> inputType(Class<I> inputType) {
			return inputType(ParameterizedTypeReference.forType(inputType));
		}

		/**
		 * Declare the generic input type of the graph.
		 */
		public <I> SequenceBuilder<I, I> inputType(ParameterizedTypeReference<I> inputType) {
			return new SequenceBuilder<>(inputType, List.of(), inputType, null);
		}

	}

	/**
	 * Builder of a linear graph, created by {@link Graph#sequence(Node)} or
	 * {@link Graph#sequence()}, whose last step has a known output type: a node, the
	 * start of the graph, or a conversion given its
	 * {@link TransformedSequenceBuilder#outputType(Class) output type}.
	 *
	 * @param <I> the input type of the graph
	 * @param <O> the output type of the last step
	 */
	public static final class SequenceBuilder<I, O> {

		private final ParameterizedTypeReference<I> inputType;

		private final List<SequenceStep> steps;

		private final ParameterizedTypeReference<O> outputType;

		private final @Nullable Function<?, ?> transformer;

		private SequenceBuilder(ParameterizedTypeReference<I> inputType, List<SequenceStep> steps,
				ParameterizedTypeReference<O> outputType, @Nullable Function<?, ?> transformer) {
			this.inputType = inputType;
			this.steps = steps;
			this.outputType = outputType;
			this.transformer = transformer;
		}

		/**
		 * Run {@code node} next, with the output of the last step as its input.
		 */
		public <R> SequenceBuilder<I, R> then(Node<O, R> node) {
			return new SequenceBuilder<>(this.inputType, SequenceStep.append(this.steps, node, this.transformer),
					node.getOutputType(), null);
		}

		/**
		 * Convert the output of the last step, for the next node or the output of the
		 * graph.
		 */
		public <R> TransformedSequenceBuilder<I, R> transform(Function<? super O, ? extends R> transformer) {
			return new TransformedSequenceBuilder<>(this.inputType, this.steps,
					SequenceStep.compose(this.transformer, transformer));
		}

		/**
		 * Build the graph, whose output is the output of the last step.
		 */
		public Graph<I, O> build() {
			return SequenceStep.wire(this.inputType, this.outputType, this.steps, this.transformer);
		}

	}

	/**
	 * Builder of a linear graph whose last step is a
	 * {@link SequenceBuilder#transform(Function) conversion}, whose result type is only
	 * known at compile time: it must be given with {@link #outputType(Class)} to build
	 * the graph.
	 *
	 * @param <I> the input type of the graph
	 * @param <O> the result type of the conversion
	 */
	public static final class TransformedSequenceBuilder<I, O> {

		private final ParameterizedTypeReference<I> inputType;

		private final List<SequenceStep> steps;

		private final Function<?, ?> transformer;

		private TransformedSequenceBuilder(ParameterizedTypeReference<I> inputType, List<SequenceStep> steps,
				Function<?, ?> transformer) {
			this.inputType = inputType;
			this.steps = steps;
			this.transformer = transformer;
		}

		/**
		 * Run {@code node} next, with the converted output of the previous step as its
		 * input.
		 */
		public <R> SequenceBuilder<I, R> then(Node<O, R> node) {
			return new SequenceBuilder<>(this.inputType, SequenceStep.append(this.steps, node, this.transformer),
					node.getOutputType(), null);
		}

		/**
		 * Convert the result of this conversion again.
		 */
		public <R> TransformedSequenceBuilder<I, R> transform(Function<? super O, ? extends R> next) {
			return new TransformedSequenceBuilder<>(this.inputType, this.steps,
					SequenceStep.compose(this.transformer, next));
		}

		/**
		 * Variant of {@link #outputType(ParameterizedTypeReference)} for a non-generic
		 * type.
		 */
		public SequenceBuilder<I, O> outputType(Class<O> outputType) {
			return outputType(ParameterizedTypeReference.forType(outputType));
		}

		/**
		 * Give the result type of this conversion, typically to build a graph whose
		 * output is this result.
		 */
		public SequenceBuilder<I, O> outputType(ParameterizedTypeReference<O> outputType) {
			return new SequenceBuilder<>(this.inputType, this.steps, outputType, this.transformer);
		}

	}

	/**
	 * A node of a linear graph, with the conversion of its input, if any.
	 */
	private record SequenceStep(Node<?, ?> node, @Nullable Function<?, ?> transformer) {

		static List<SequenceStep> append(List<SequenceStep> steps, Node<?, ?> node,
				@Nullable Function<?, ?> transformer) {
			for (SequenceStep step : steps) {
				if (step.node() == node) {
					throw new IllegalStateException(
							"Node '%s' is already in the sequence: use Graph.builder() for a cycle"
								.formatted(node.getName()));
				}
				if (step.node().getName().equals(node.getName())) {
					throw new IllegalStateException(
							"Sequence already contains another node named '%s'".formatted(node.getName()));
				}
			}
			List<SequenceStep> result = new ArrayList<>(steps);
			result.add(new SequenceStep(node, transformer));
			return List.copyOf(result);
		}

		@SuppressWarnings({ "rawtypes", "unchecked" })
		static Function<?, ?> compose(@Nullable Function<?, ?> first, Function<?, ?> next) {
			return (first != null) ? ((Function) first).andThen(next) : next;
		}

		@SuppressWarnings({ "rawtypes", "unchecked" })
		static <I, O> Graph<I, O> wire(ParameterizedTypeReference<I> inputType,
				ParameterizedTypeReference<O> outputType, List<SequenceStep> steps,
				@Nullable Function<?, ?> outputTransformer) {
			GraphBuilder<I, O> builder = new GraphBuilder<>(inputType, outputType);
			Node from = builder.start;
			for (SequenceStep step : steps) {
				builder.edge(from, (Node) step.node(), null, (Function) step.transformer());
				from = step.node();
			}
			builder.edge(from, (Node) builder.end, null, (Function) outputTransformer);
			return builder.graph;
		}

	}

}
