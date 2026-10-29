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

import org.springframework.ai.agent.conversation.ConversationEvent;

/**
 * An event published during an agent {@link Agent#run(Object) run} with
 * {@link ExecutionPipeline#publish(AgentEvent)}, queued in order for the
 * {@link AgentListener listeners} of the run, then sent to the consumer of the stream of
 * a {@link AgentRun streamed} run, see {@link AgentRun#events()}.
 * <p>
 * Each event carries the {@link ExecutionContext#getPath() path} of the context it was
 * published from: empty for the top-level agent, and e.g. {@code research/} for an agent
 * nested in it, so that a single stream reports the activity of a whole hierarchy of sub
 * agents and subgraphs.
 * <p>
 * The events of each concern are grouped in a sealed interface with a matching listener
 * interface: {@link RunEvent} (top-level agent only) and {@link RunListener},
 * {@link AgentLifecycleEvent} (every agent) and {@link AgentLifecycleListener},
 * {@link ConversationEvent} and
 * {@link org.springframework.ai.agent.conversation.ConversationListener
 * ConversationListener}, and the ones of the {@link org.springframework.ai.agent.graph
 * graph}, {@link org.springframework.ai.agent.model model} and
 * {@link org.springframework.ai.agent.tools tools} packages.
 * <p>
 * This interface is open to custom events, received by the {@link AgentListener}s of
 * their type. A custom concern can follow the same pattern: a listener interface
 * extending {@code AgentListener<MyEvent>}, whose default
 * {@link AgentListener#eventType() eventType} returns {@code MyEvent.class} and whose
 * default {@link AgentListener#onEvent onEvent} routes each event to a dedicated method
 * with {@code instanceof} checks.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public interface AgentEvent {

	/**
	 * The path of the context this event was published from.
	 */
	String path();

}
