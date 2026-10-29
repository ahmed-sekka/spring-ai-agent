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

package org.springframework.ai.agent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.conversation.Conversation;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.util.Assert;

/**
 * How the nested {@link ExecutionContext} of a sub agent is derived from its parent
 * context: how its own {@link Conversation} is derived, and which
 * {@link ExecutionContext#getAttribute(AttributeKey) attributes} it overrides.
 * <p>
 * Whatever the choice, the run identification is shared and the {@link ExecutionPipeline
 * pipeline} of the parent context still applies, so outer features see inner model calls,
 * tool calls and node events, and each context has its own
 * {@link ExecutionContext#getStorage() storage}. A sub agent always has a conversation of
 * its own: a part of the same agent sharing its conversation is a subgraph, see
 * {@link org.springframework.ai.agent.graph.builtins.AgentNodes#subgraph}.
 * <p>
 * Applying a context propagation never modifies the parent context: overridden attributes
 * are set on the nested context only, and the parent conversation is left untouched while
 * the sub agent runs. Only with {@link #DELEGATED}, the default, is the parent
 * conversation updated, when the sub agent {@link #complete completes}. Inherited
 * attribute values are the same instances. Overriding attributes lets the outer agent
 * decide, where it nests an agent, what that agent gets from the run, like a lower limit:
 * the attributes configured on the builder of the sub agent are only defaults, skipped
 * when overridden, and set after the overridden ones, so that they can derive their value
 * from them.
 * <p>
 * The context propagation is applied again when a nested run is resumed, before the saved
 * conversation of the nested context, if any, is restored.
 * <p>
 * Instances are immutable: use one of the predefined ones, or create a custom one with
 * {@link #builder()} or {@link #mutate()}, typically used with
 * {@code AgentNodes.agent(name, agent, propagation)} to run an agent nested in a graph:
 * <pre class="code">
 * ExecutionContextPropagation propagation = ExecutionContextPropagation.builder()
 *     .messages(parent -&gt; List.of(new SystemMessage("Notes: " + summary(parent))))
 *     .attributeValue(GraphWalker.MAX_ITERATIONS, 5)
 *     .build();
 * </pre>
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public final class ExecutionContextPropagation {

	/**
	 * The default: the nested context starts from a copy of the parent messages, and only
	 * its exchange is appended to the parent conversation when the nested run completes
	 * successfully. The exchange is made of its request (the messages it added before the
	 * first {@link AssistantMessage}, system messages excluded) followed by its final
	 * answer (the last {@link AssistantMessage} without tool calls it added), if any.
	 * <p>
	 * The tool exchanges of the sub agent thus do not reach the next agents, while the
	 * parent conversation keeps alternating requests and answers.
	 */
	public static final ExecutionContextPropagation DELEGATED = new ExecutionContextPropagation(
			parent -> parent.getConversation().fork(), ExecutionContextPropagation::appendExchange, Map.of());

	/**
	 * The nested context starts from a copy of the parent messages, but its own messages
	 * stay inside the nested context.
	 */
	public static final ExecutionContextPropagation FORKED = new ExecutionContextPropagation(
			parent -> parent.getConversation().fork(), null, Map.of());

	/**
	 * The nested context starts from an empty conversation (black box integration).
	 */
	public static final ExecutionContextPropagation ISOLATED = new ExecutionContextPropagation(
			parent -> parent.getConversation().isolated(), null, Map.of());

	private final Function<ExecutionContext, Conversation> conversation;

	private final @Nullable BiConsumer<Conversation, Conversation> completion;

	private final Map<AttributeKey<?>, Function<ExecutionContext, ?>> attributes;

	private ExecutionContextPropagation(Function<ExecutionContext, Conversation> conversation,
			@Nullable BiConsumer<Conversation, Conversation> completion,
			Map<AttributeKey<?>, Function<ExecutionContext, ?>> attributes) {
		this.conversation = conversation;
		this.completion = completion;
		this.attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
	}

	/**
	 * Create a builder of a context propagation deriving the conversation like
	 * {@link #DELEGATED}, and overriding no attribute.
	 */
	public static Builder builder() {
		return new Builder(DELEGATED);
	}

	/**
	 * Create a builder initialized with the conversation derivation and the attribute
	 * overrides of this context propagation, typically to override attributes on top of
	 * one of the predefined ones:
	 * {@code ExecutionContextPropagation.ISOLATED.mutate().attributeValue(TENANT, sandbox).build()}.
	 */
	public Builder mutate() {
		return new Builder(this);
	}

	/**
	 * The conversation of a context nested in {@code parent}.
	 */
	Conversation conversation(ExecutionContext parent) {
		return this.conversation.apply(parent);
	}

	/**
	 * Complete a successful run on the {@code nested} context created with this context
	 * propagation: with {@link #DELEGATED}, its exchange is appended to the conversation
	 * of the parent context. No-op for other context propagations and for a root context.
	 * Already called by {@link AgentLifecycle#nested}, so only to be called by agents
	 * that do not use it.
	 */
	public void complete(ExecutionContext nested) {
		ExecutionContext parent = nested.getParent();
		if (this.completion != null && parent != null) {
			this.completion.accept(nested.getConversation(), parent.getConversation());
		}
	}

	/**
	 * The attributes overridden by a context nested in {@code parent}.
	 */
	Map<AttributeKey<?>, Object> attributes(ExecutionContext parent) {
		Map<AttributeKey<?>, Object> resolved = new LinkedHashMap<>();
		this.attributes.forEach((key, factory) -> {
			Object value = factory.apply(parent);
			Assert.state(value != null,
					() -> "The context propagation factory of attribute " + key.name() + " returned null");
			resolved.put(key, key.type().cast(value));
		});
		return resolved;
	}

	private static void appendExchange(Conversation nested, Conversation parent) {
		List<Message> messages = nested.getMessages();
		// The parent conversation is not updated while the nested run is in progress
		List<Message> added = messages.subList(Math.min(parent.getMessages().size(), messages.size()), messages.size());
		for (int i = added.size() - 1; i >= 0; i--) {
			if (added.get(i) instanceof AssistantMessage answer && !answer.hasToolCalls()) {
				List<Message> exchange = new ArrayList<>();
				for (Message message : added) {
					if (message instanceof AssistantMessage) {
						break;
					}
					if (!(message instanceof SystemMessage)) {
						exchange.add(message);
					}
				}
				exchange.add(answer);
				parent.appendMessages(exchange);
				return;
			}
		}
	}

	@Override
	public String toString() {
		String conversation = (this == DELEGATED) ? "DELEGATED"
				: (this == FORKED) ? "FORKED" : (this == ISOLATED) ? "ISOLATED" : "custom";
		return "ExecutionContextPropagation[%s, attributes=%s]".formatted(conversation,
				this.attributes.keySet().stream().map(AttributeKey::name).toList());
	}

	/**
	 * Builder for {@link ExecutionContextPropagation}.
	 */
	public static final class Builder {

		private Function<ExecutionContext, Conversation> conversation;

		private @Nullable BiConsumer<Conversation, Conversation> completion;

		private final Map<AttributeKey<?>, Function<ExecutionContext, ?>> attributes;

		private Builder(ExecutionContextPropagation propagation) {
			this.conversation = propagation.conversation;
			this.completion = propagation.completion;
			this.attributes = new LinkedHashMap<>(propagation.attributes);
		}

		/**
		 * Start the conversation of the nested context with the messages returned by
		 * {@code factory}, given the parent context. Its messages are never appended to
		 * the parent conversation.
		 */
		public Builder messages(Function<ExecutionContext, List<? extends Message>> factory) {
			Assert.notNull(factory, "factory must not be null");
			this.conversation = parent -> {
				List<? extends Message> messages = factory.apply(parent);
				Assert.state(messages != null, "The context propagation messages factory returned null");
				return parent.getConversation().seeded(messages);
			};
			this.completion = null;
			return this;
		}

		/**
		 * Override an attribute with the value returned by {@code factory}, given the
		 * parent context. It takes precedence over the same attribute configured on the
		 * builder of the sub agent.
		 */
		public <T> Builder attribute(AttributeKey<T> key, Function<ExecutionContext, T> factory) {
			Assert.notNull(key, "key must not be null");
			Assert.notNull(factory, "factory must not be null");
			this.attributes.put(key, factory);
			return this;
		}

		/**
		 * Override an attribute with the given value.
		 */
		public <T> Builder attributeValue(AttributeKey<T> key, T value) {
			Assert.notNull(value, "value must not be null");
			return attribute(key, parent -> value);
		}

		public ExecutionContextPropagation build() {
			return new ExecutionContextPropagation(this.conversation, this.completion, this.attributes);
		}

	}

}
