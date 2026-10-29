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
 * An {@link AgentHook} invoked at the boundaries of each agent invocation, with the
 * context of the agent, see {@link AgentLifecycle}.
 * <p>
 * Unlike {@link RunHook run hooks}, invoked for the top-level agent only, agent lifecycle
 * hooks are invoked for every agent of the run. A hook only handling sub agents checks
 * {@link ExecutionContext#isNested()}:
 *
 * <pre class="code">
 * public void onAgentStart(ExecutionContext context) {
 *     if (context.isNested()) {
 *         // ...
 *     }
 * }
 * </pre>
 * <p>
 * Each hook whose {@link #onAgentStart} returned normally gets exactly one of
 * {@link #onAgentCompletion}, {@link #onAgentFailure} and {@link #onAgentInterruption}: a
 * hook releasing what it set up in {@link #onAgentStart} must do it in all three, and
 * before throwing from {@link #onAgentStart}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @see AgentLifecycleListener
 */
public interface AgentLifecycleHook extends AgentHook {

	/**
	 * Called when an agent starts or is resumed, once the attributes of its context are
	 * set, before the {@link AgentLifecycleEvent.AgentStartedEvent} is published: after
	 * {@link RunHook#onRunStart} for the top-level agent of a run.
	 * @param context the context of the agent
	 */
	default void onAgentStart(ExecutionContext context) {
	}

	/**
	 * Called when the agent returns its output, before the
	 * {@link AgentLifecycleEvent.AgentCompletedEvent} is published: before
	 * {@link RunHook#onRunCompletion} for the top-level agent of a run.
	 * @param output the output of the agent
	 * @param context the context of the agent
	 */
	default void onAgentCompletion(Object output, ExecutionContext context) {
	}

	/**
	 * Called when an agent fails, before the {@link AgentLifecycleEvent.AgentFailedEvent}
	 * is published and the exception propagates: before {@link RunHook#onRunFailure} for
	 * the top-level agent of a run, which wraps it in a {@link RunException}.
	 * @param error the exception the agent failed with
	 * @param context the context of the agent
	 */
	default void onAgentFailure(RuntimeException error, ExecutionContext context) {
	}

	/**
	 * Called when an agent is interrupted by an {@link InteractionRequiredException},
	 * before the {@link AgentLifecycleEvent.AgentInterruptedEvent} is published and the
	 * exception propagates: before {@link RunHook#onRunInterruption} for the top-level
	 * agent of a run.
	 * @param interruption the interruption
	 * @param context the context of the agent
	 */
	default void onAgentInterruption(InteractionRequiredException interruption, ExecutionContext context) {
	}

}
