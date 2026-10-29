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

import org.springframework.util.Assert;

/**
 * The typed key of an {@link ExecutionContext#getAttribute(AttributeKey) attribute}: a
 * run-scoped object given to a run from outside its graph, made available to nodes, sub
 * agents, advisors, tools, model accessors and features. Typical attributes are:
 * <ul>
 * <li>who the run is for: a tenant, the authenticated caller, the identity an agent acts
 * as, a locale,</li>
 * <li>services and resources bound to the run: a clock, a connection, a human approval
 * channel,</li>
 * <li>observability data: a trace id,</li>
 * <li>limits: the {@link org.springframework.ai.agent.graph.GraphWalker#MAX_ITERATIONS
 * iteration budget}, a maximum number of tokens or tool calls.</li>
 * </ul>
 * <p>
 * Unlike the {@link ExecutionContext#getStorage() storage} of a context, which holds the
 * data produced by the run as it goes and is serialized with its checkpoints, an
 * attribute:
 * <ul>
 * <li>is given to the run rather than produced by it, possibly a live object which can
 * not be serialized,</li>
 * <li>is not serialized, but computed again when a run resumes, by the agent builders,
 * features and context propagations declaring it, like a trace id or a connection,</li>
 * <li>is inherited by nested contexts, so it reaches sub agents, which are built without
 * knowing the agent they run in, and code which does not own the graph, like advisors,
 * tools, model accessors and features,</li>
 * <li>is immutable once set on a context, and can only be overridden on a nested one,
 * like a lower limit for a sub agent.</li>
 * </ul>
 * An attribute value should therefore not hold state changed by the run, like a counter,
 * since it would be lost when the run resumes: a limit is an attribute, while its
 * consumption belongs to the storage, like the count of node executions bounded by the
 * iteration budget, kept in the storage of the root or nested context.
 * <p>
 * A dependency which is the same for every run is simpler captured by the node action
 * when the graph is built, and data passed from a node to the next one is simpler the
 * output of the former.
 * <p>
 * Keys are compared by name and type, and are typically declared as constants.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @param <T> the type of the attribute value
 * @param name the name of the attribute
 * @param type the type of the attribute value
 */
public record AttributeKey<T>(String name, Class<T> type) {

	public AttributeKey {
		Assert.hasText(name, "name must not be empty");
		Assert.notNull(type, "type must not be null");
	}

	public static <T> AttributeKey<T> of(String name, Class<T> type) {
		return new AttributeKey<>(name, type);
	}

}
