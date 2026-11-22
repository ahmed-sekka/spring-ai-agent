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

import java.util.function.BiFunction;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.util.Assert;

/**
 * Represents a node in a {@link Graph}, producing an output from an input and a context.
 * <p>
 * A node has a name which must be unique within its graph. It does not keep its edges,
 * which belong to the graph, so it can be shared between graphs.
 * <p>
 * A node declares the {@link #getContextType() type of context} its action needs, chosen
 * when the node is {@link PartialBuilderWithOutputType#action(Class, BiFunction) built}.
 * The code running a graph is expected to check, when it is configured, that it provides
 * a suitable context to every node of the graph (see {@link Graph#getContextType()}).
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 * @param <I> the type of input this node consumes
 * @param <O> the type of output this node produces
 */
public final class Node<I, O> extends BaseTransformation<I, O> {

	private final String name;

	private final Class<?> contextType;

	private final BiFunction<I, Object, O> action;

	private final @Nullable Function<Object, O> resumeAction;

	private Node(ParameterizedTypeReference<I> inputType, ParameterizedTypeReference<O> outputType, String name,
			Class<?> contextType, BiFunction<I, Object, O> action, @Nullable Function<Object, O> resumeAction) {
		super(inputType, outputType);
		this.name = name;
		this.contextType = contextType;
		this.action = action;
		this.resumeAction = resumeAction;
	}

	static <S> Node<S, S> sentinelNode(String name) {
		return Node.builder(name).inputType(new ParameterizedTypeReference<S>() {
		}).outputType(new ParameterizedTypeReference<S>() {
		}).action(i -> {
			throw new AssertionError("sentinel node '%s' should not be called".formatted(name));
		}).build();
	}

	/**
	 * Return the most specific of two context types.
	 * @throws IllegalStateException if none of the types is a subtype of the other
	 */
	static Class<?> mostSpecificContextType(Class<?> type1, Class<?> type2, String errorPrefix) {
		if (type1.isAssignableFrom(type2)) {
			return type2;
		}
		Assert.state(type2.isAssignableFrom(type1), () -> "%s: incompatible context types %s and %s"
			.formatted(errorPrefix, type1.getName(), type2.getName()));
		return type1;
	}

	public String getName() {
		return this.name;
	}

	/**
	 * Return the type of context this node needs to be {@link #execute(Object, Object)
	 * executed}, {@code Object} if it needs none.
	 */
	public Class<?> getContextType() {
		return this.contextType;
	}

	/**
	 * Execute this node.
	 * @param input the input of the node
	 * @param context the context, an instance of {@link #getContextType()}
	 */
	public O execute(I input, Object context) {
		Assert.isInstanceOf(this.contextType, context, "Node '" + this.name + "':");
		return this.action.apply(input, context);
	}

	/**
	 * Resume the nested work of this node, without input.
	 * @param context the context, an instance of {@link #getContextType()}
	 * @throws IllegalStateException if no resume action is configured
	 * @see Builder#resumeAction(Class, Function)
	 */
	public O resume(Object context) {
		Assert.state(this.resumeAction != null, () -> "Node '" + this.name + "' has no resume action");
		Assert.isInstanceOf(this.contextType, context, "Node '" + this.name + "':");
		return this.resumeAction.apply(context);
	}

	/**
	 * Start building a node with the given name. The builder is a chain of stages:
	 * {@code inputType}, {@code outputType}, {@code action}, and finally
	 * {@link Builder#build()}.
	 */
	public static PartialBuilder builder(String name) {
		return new PartialBuilder(name);
	}

	@Override
	public String toString() {
		return "Node[%s]".formatted(this.getName());
	}

	/**
	 * First stage of the node builder, to declare the input type. Can be extended to
	 * provide additional shortcuts in the following stages.
	 */
	public static class PartialBuilder {

		private final String name;

		protected PartialBuilder(String name) {
			this.name = name;
		}

		protected String getName() {
			return this.name;
		}

		/**
		 * Declare the type of input the node consumes.
		 */
		public <I> PartialBuilderWithInputType<I> inputType(Class<I> clazz) {
			return this.inputType(ParameterizedTypeReference.forType(clazz));
		}

		/**
		 * Declare the generic type of input the node consumes.
		 */
		public <I> PartialBuilderWithInputType<I> inputType(ParameterizedTypeReference<I> type) {
			return new PartialBuilderWithInputType<>(this.name, type);
		}

	}

	/**
	 * Second stage of the node builder, to declare the output type. Can be extended to
	 * provide additional shortcuts in the following stage.
	 */
	public static class PartialBuilderWithInputType<I> {

		private final String name;

		private final ParameterizedTypeReference<I> inputType;

		protected PartialBuilderWithInputType(String name, ParameterizedTypeReference<I> inputType) {
			this.name = name;
			this.inputType = inputType;
		}

		protected String getName() {
			return this.name;
		}

		protected ParameterizedTypeReference<I> getInputType() {
			return this.inputType;
		}

		/**
		 * Declare the type of output the node produces.
		 */
		public <O> PartialBuilderWithOutputType<I, O> outputType(Class<O> clazz) {
			return this.outputType(ParameterizedTypeReference.forType(clazz));
		}

		/**
		 * Declare the generic type of output the node produces.
		 */
		public <O> PartialBuilderWithOutputType<I, O> outputType(ParameterizedTypeReference<O> type) {
			return new PartialBuilderWithOutputType<>(this.name, this.inputType, type);
		}

	}

	/**
	 * Third stage of the node builder, to declare the action. Can be extended to provide
	 * additional action shortcuts.
	 */
	public static class PartialBuilderWithOutputType<I, O> {

		private final String name;

		private final ParameterizedTypeReference<I> inputType;

		private final ParameterizedTypeReference<O> outputType;

		protected PartialBuilderWithOutputType(String name, ParameterizedTypeReference<I> inputType,
				ParameterizedTypeReference<O> outputType) {
			this.name = name;
			this.inputType = inputType;
			this.outputType = outputType;
		}

		protected String getName() {
			return this.name;
		}

		protected ParameterizedTypeReference<I> getInputType() {
			return this.inputType;
		}

		protected ParameterizedTypeReference<O> getOutputType() {
			return this.outputType;
		}

		/**
		 * Declare an action that needs a context of the given type, provided by the code
		 * running the graph.
		 */
		public <C> Builder<I, O> action(Class<C> contextType, BiFunction<I, C, O> action) {
			return new Builder<>(this.name, this.inputType, this.outputType, contextType,
					(input, context) -> action.apply(input, contextType.cast(context)));
		}

		/**
		 * Declare an action that needs no context.
		 */
		public Builder<I, O> action(Function<I, O> action) {
			return new Builder<>(this.name, this.inputType, this.outputType, Object.class,
					(input, context) -> action.apply(input));
		}

	}

	/**
	 * Final stage of the node builder.
	 */
	public static final class Builder<I, O> {

		private final String name;

		private final ParameterizedTypeReference<I> inputType;

		private final ParameterizedTypeReference<O> outputType;

		private Class<?> contextType;

		private final BiFunction<I, Object, O> action;

		private @Nullable Function<Object, O> resumeAction;

		private Builder(String name, ParameterizedTypeReference<I> inputType, ParameterizedTypeReference<O> outputType,
				Class<?> contextType, BiFunction<I, Object, O> action) {
			this.name = name;
			this.inputType = inputType;
			this.outputType = outputType;
			this.contextType = contextType;
			this.action = action;
		}

		/**
		 * Require a context of the given type in addition to the one the action needs,
		 * typically because the node walks a graph whose nodes need it.
		 * @throws IllegalStateException if the given type and the one the action needs
		 * are unrelated
		 */
		public Builder<I, O> requireContext(Class<?> contextType) {
			this.contextType = mostSpecificContextType(this.contextType, contextType, "Node '" + this.name + "'");
			return this;
		}

		/**
		 * Declare an action resuming the nested work of the node, such as a subgraph,
		 * from state held by a context of the given type, without input.
		 * @throws IllegalStateException if the given type and the one the action needs
		 * are unrelated
		 * @see Node#resume(Object)
		 */
		public <C> Builder<I, O> resumeAction(Class<C> contextType, Function<C, O> action) {
			requireContext(contextType);
			this.resumeAction = context -> action.apply(contextType.cast(context));
			return this;
		}

		/**
		 * Build the node.
		 */
		public Node<I, O> build() {
			return new Node<>(this.inputType, this.outputType, this.name, this.contextType, this.action,
					this.resumeAction);
		}

	}

}
