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

/**
 * The lifecycle events of each agent invocation, dispatched to
 * {@link AgentLifecycleListener}s, see {@link AgentLifecycle}.
 * <p>
 * Unlike {@link RunEvent run events}, published for the top-level agent only, these
 * events are published by every agent of the run, nested ones being told apart by
 * {@link #isNested()}. They are never the terminal events of the stream of a run.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public sealed interface AgentLifecycleEvent extends AgentEvent {

	/**
	 * Whether this event is published by a sub agent, as opposed to the top-level agent
	 * of the run, whose path is empty.
	 */
	default boolean isNested() {
		return !path().isEmpty();
	}

	/**
	 * An agent that starts, or is resumed, once the attributes of its context are set.
	 *
	 * @param path the path of the context of the agent
	 * @param input the input of the agent
	 */
	record AgentStartedEvent(String path, Object input) implements AgentLifecycleEvent {
	}

	/**
	 * An agent that completed.
	 *
	 * @param path the path of the context of the agent
	 * @param output the output of the agent
	 */
	record AgentCompletedEvent(String path, Object output) implements AgentLifecycleEvent {
	}

	/**
	 * An agent that failed, published before the exception propagates.
	 *
	 * @param path the path of the context of the agent
	 * @param error the exception the agent failed with
	 */
	record AgentFailedEvent(String path, RuntimeException error) implements AgentLifecycleEvent {
	}

	/**
	 * The interruption of an agent by an {@link InteractionRequiredException}, published
	 * before the exception propagates.
	 *
	 * @param path the path of the context of the agent, whereas the
	 * {@link RunEvent.RunInterruptedEvent} carries the
	 * {@link InteractionRequiredException#getPath() path} of the element that triggered
	 * the interruption
	 * @param payload the payload describing what is expected to resume
	 */
	record AgentInterruptedEvent(String path, Object payload) implements AgentLifecycleEvent {
	}

}
