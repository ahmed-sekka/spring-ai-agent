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

import java.util.function.Function;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

/**
 * Represents a directed edge between two {@link Node nodes} of a {@link Graph}.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 * @param <F> the type produced by the source node of the edge
 * @param <T> the type consumed by the destination node of the edge
 */
public final class Edge<F, T> {

	private final Node<?, F> source;

	private final Node<T, ?> destination;

	private final @Nullable Predicate<F> condition;

	private final @Nullable Function<F, T> transformer;

	private static final Predicate<?> TRUE = v -> true;

	private Edge(Node<?, F> source, Node<T, ?> destination, @Nullable Predicate<F> condition,
			@Nullable Function<F, T> transformer) {
		this.source = source;
		this.destination = destination;
		this.condition = condition;
		this.transformer = transformer;
	}

	/**
	 * Create an edge, see {@link #getCondition()} and {@link #getTransformer()}.
	 */
	public static <F2, T2> Edge<F2, T2> of(Node<?, F2> source, Node<T2, ?> destination,
			@Nullable Predicate<F2> condition, @Nullable Function<F2, T2> transformer) {
		return new Edge<>(source, destination, condition, transformer);
	}

	/**
	 * Create an unconditional edge with the given transformer.
	 */
	public static <F2, T2> Edge<F2, T2> transformer(Node<?, F2> source, Node<T2, ?> destination,
			Function<F2, T2> transformer) {
		return new Edge<>(source, destination, null, transformer);
	}

	/**
	 * Create an edge with the given condition, without transformation.
	 */
	public static <SAME> Edge<SAME, SAME> predicate(Node<?, SAME> source, Node<SAME, ?> destination,
			@Nullable Predicate<SAME> condition) {
		return of(source, destination, condition, null);
	}

	/**
	 * Create an unconditional edge, without transformation.
	 */
	public static <SAME> Edge<SAME, SAME> of(Node<?, SAME> source, Node<SAME, ?> destination) {
		return predicate(source, destination, null);
	}

	/**
	 * Return the source node of this edge.
	 */
	public Node<?, F> getSource() {
		return this.source;
	}

	/**
	 * Return the destination node of this edge.
	 */
	public Node<T, ?> getDestination() {
		return this.destination;
	}

	/**
	 * Return the condition, evaluated against the output of the source node, deciding
	 * whether to transition through this edge, always satisfied if none was set.
	 */
	public Predicate<F> getCondition() {
		return this.condition == null ? (Predicate<F>) TRUE : this.condition;
	}

	/**
	 * Return the function applied to the output of the source node when transitioning
	 * through this edge, to craft the input of the destination node.
	 * <p>
	 * If none was set, this is {@link Function#identity()}, so {@code F} and {@code T}
	 * need to be compatible.
	 */
	public Function<F, T> getTransformer() {
		return this.transformer == null ? (Function<F, T>) Function.identity() : this.transformer;
	}

	@Override
	public String toString() {
		return "Edge[%s->%s]%s".formatted(this.source.getName(), this.destination.getName(),
				this.condition == null ? "" : "(condition)");
	}

}
