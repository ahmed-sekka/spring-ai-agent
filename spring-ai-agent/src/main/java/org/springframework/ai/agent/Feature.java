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
 * A feature that can be enabled on an {@link Agent}, installing hooks, listeners and
 * interceptors in the {@link ExecutionPipeline} of the agent:
 * <ul>
 * <li>{@link AgentHook hooks} run inline at the execution boundaries of a run, like its
 * start or the completion of an agent, with access to the {@link ExecutionContext}: use
 * them to set up, inspect or clean up the context;</li>
 * <li>{@link AgentListener listeners} are notified asynchronously of the events of a run,
 * with the events only: use them to observe the run, for logging, tracing, metrics or
 * user interfaces, without being able to affect it;</li>
 * <li>{@link AgentInterceptor interceptors} run inline around a repeated operation, like
 * a model or tool call: use them to change its arguments or result, retry it or skip
 * it.</li>
 * </ul>
 * <p>
 * A feature can implement the hook, listener and interceptor interfaces it needs, like
 * {@link RunHook} or {@link RunListener}, and install itself, or install separate
 * instances, for instance created with
 * {@link AgentListener#of(Class, java.util.function.Consumer)}. Being a functional
 * interface, a lambda can be used as a feature:
 * {@code enable(features -> features.installListener(...).installInterceptor(...))}. A
 * single hook, listener or interceptor can rather be enabled with the {@code hook(..)},
 * {@code listener(..)} and {@code interceptor(..)} shortcuts of the agent builders.
 * <p>
 * When an agent runs nested inside another one, its features apply on top of the ones of
 * the outer agent for the duration of its invocation, except its {@link RunHook run
 * hooks}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
@FunctionalInterface
public interface Feature {

	/**
	 * Install the hooks, listeners and interceptors of this feature with the given
	 * builder.
	 * @param pipeline the builder for the pipeline of the agent
	 */
	void install(ExecutionPipeline.Builder pipeline);

}
