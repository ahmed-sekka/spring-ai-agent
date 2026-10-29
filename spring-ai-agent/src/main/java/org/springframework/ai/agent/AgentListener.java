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

import java.util.function.Consumer;

import org.springframework.util.Assert;

/**
 * A listener observing the {@link AgentEvent events} of type {@code E} published by a
 * run, typically for logging, tracing, metrics, user interfaces or evaluation, installed
 * by a {@link Feature} with
 * {@link ExecutionPipeline.Builder#installListener(AgentListener)}. An
 * {@code AgentListener<AgentEvent>} receives every event, custom ones included.
 * <p>
 * Each concern provides a listener interface extending this one, like {@link RunListener}
 * or {@link org.springframework.ai.agent.conversation.ConversationListener
 * ConversationListener}, which routes the events of its concern to dedicated methods.
 * {@link #of(Class, Consumer)} creates a listener from a lambda.
 * <p>
 * Listeners are always notified asynchronously, off the thread of the agent:
 * <ul>
 * <li>each listener is notified on its own thread, sequentially, in the order the events
 * are published, and only gets the event, never the {@link ExecutionContext};</li>
 * <li>each event is given to all listeners before the next one, so a slow listener delays
 * the others and, once the buffer of pending events is full, slows down the run;</li>
 * <li>all listeners are done with the run before the run returns, or before the consumer
 * of its stream receives its terminal event, unless the run is cancelled, which discards
 * the pending events and interrupts the listeners;</li>
 * <li>an exception thrown by {@link #onEvent} is logged, with the
 * {@link Object#toString() description} of the listener, which stays connected: a
 * listener never fails the run.</li>
 * </ul>
 * <p>
 * To participate in the run, like setting an attribute or failing it, use an
 * {@link AgentHook} or an {@link AgentInterceptor} instead.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @param <E> the type of the events to receive
 */
public interface AgentListener<E extends AgentEvent> {

	/**
	 * The type of the events to receive, used to select the events given to
	 * {@link #onEvent}, since the type argument is not available at runtime for lambdas
	 * and generic classes. Must always return the same type.
	 */
	Class<E> eventType();

	/**
	 * Called with each event of type {@code E} published by the run.
	 * @param event the event
	 */
	void onEvent(E event);

	/**
	 * Create a listener of the events of the given type, typically from a lambda.
	 * @param eventType the type of the events to receive
	 * @param handler the handler of the events
	 */
	static <E extends AgentEvent> AgentListener<E> of(Class<E> eventType, Consumer<E> handler) {
		Assert.notNull(eventType, "eventType must not be null");
		Assert.notNull(handler, "handler must not be null");
		return new AgentListener<>() {

			@Override
			public Class<E> eventType() {
				return eventType;
			}

			@Override
			public void onEvent(E event) {
				handler.accept(event);
			}

			@Override
			public String toString() {
				return "AgentListener<" + eventType.getSimpleName() + ">[" + handler + "]";
			}

		};
	}

}
