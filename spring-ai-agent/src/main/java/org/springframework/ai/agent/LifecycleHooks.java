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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * The hooks of one lifecycle, like a run or an agent invocation, shared by
 * {@link RunLifecycle} and {@link AgentLifecycle}, which guarantees that each hook whose
 * start callback returned normally gets exactly one terminal callback, and that the other
 * hooks get none.
 * <p>
 * A hook whose start callback throws must release what it set up itself, and the hooks
 * after it are not started. When a terminal callback throws, the hooks after it are
 * {@link #fail(Consumer, RuntimeException) failed}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @param <H> the hook interface
 */
final class LifecycleHooks<H extends AgentHook> {

	private final List<H> hooks;

	private final Deque<H> started = new ArrayDeque<>();

	LifecycleHooks(ExecutionPipeline pipeline, Class<H> type) {
		this.hooks = pipeline.hooks(type);
	}

	/**
	 * Invoke the start callback of each hook, in order, stopping at the first exception,
	 * which propagates.
	 */
	void start(Consumer<H> callback) {
		for (H hook : this.hooks) {
			callback.accept(hook);
			this.started.add(hook);
		}
	}

	/**
	 * Invoke a terminal callback on each started hook that has not had one yet, in order,
	 * stopping at the first exception, which propagates: the remaining hooks are then
	 * expected to be {@link #fail(Consumer, RuntimeException) failed}.
	 */
	void end(Consumer<H> callback) {
		while (!this.started.isEmpty()) {
			callback.accept(this.started.poll());
		}
	}

	/**
	 * Invoke the failure callback on each started hook that has not had a terminal
	 * callback yet, in order, the exceptions they throw being added as suppressed to
	 * {@code error}.
	 */
	void fail(Consumer<H> callback, RuntimeException error) {
		while (!this.started.isEmpty()) {
			try {
				callback.accept(this.started.poll());
			}
			catch (RuntimeException ex) {
				if (ex != error) {
					error.addSuppressed(ex);
				}
			}
		}
	}

}
