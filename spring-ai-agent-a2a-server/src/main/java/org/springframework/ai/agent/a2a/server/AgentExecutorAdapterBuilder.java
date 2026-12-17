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

package org.springframework.ai.agent.a2a.server;

import java.util.List;
import java.util.function.BiConsumer;

import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.Part;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentEvent;
import org.springframework.util.Assert;

/**
 * Builder of {@link AgentExecutorAdapter}.
 *
 * @author Eric Bottard
 */
public class AgentExecutorAdapterBuilder {

	protected final Agent<List<Part<?>>, List<Artifact>> delegate;

	protected BiConsumer<AgentEvent, AgentEmitter> eventsTranslator = (e, em) -> {
	};

	AgentExecutorAdapterBuilder(Agent<List<Part<?>>, List<Artifact>> delegate) {
		Assert.notNull(delegate, "delegate must not be null");
		this.delegate = delegate;
	}

	/**
	 * Set how the events of a run are translated to A2A updates, using the emitter of the
	 * task. This is additive to the minimal lifecycle handling coming by default (end,
	 * interruption, etc.)
	 */
	public AgentExecutorAdapterBuilder eventsTranslator(BiConsumer<AgentEvent, AgentEmitter> eventsTranslator) {
		Assert.notNull(eventsTranslator, "eventsTranslator must not be null");
		this.eventsTranslator = eventsTranslator;
		return this;
	}

	/**
	 * Build the {@link AgentExecutorAdapter}.
	 */
	public AgentExecutorAdapter build() {
		return new AgentExecutorAdapter(this);
	}

}
