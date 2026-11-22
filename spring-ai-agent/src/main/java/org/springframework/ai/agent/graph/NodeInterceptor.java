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

package org.springframework.ai.agent.graph;

import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.AgentInterceptor;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.graph.Node;

/**
 * An {@link AgentInterceptor} wrapping the execution of the graph nodes of a run, for
 * instance to persist a snapshot after each node, or to execute the node durably
 * elsewhere.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
@FunctionalInterface
public interface NodeInterceptor extends AgentInterceptor<NodeInterceptor.Joinpoint> {

	/**
	 * Intercept the execution of a node.
	 * @param jp the rest of the chain, ending with the execution of the node
	 * @param node the node
	 * @param input the node input, or {@code null} when resuming inside the node without
	 * its original input
	 * @param context the context of the graph
	 * @return the node output
	 */
	Object aroundNode(Joinpoint jp, Node<Object, Object> node, @Nullable Object input, ExecutionContext context);

	@Override
	default Joinpoint wrap(Joinpoint next) {
		return (node, input, context) -> aroundNode(next, node, input, context);
	}

	/**
	 * The rest of the chain of the execution of a node.
	 */
	@FunctionalInterface
	interface Joinpoint {

		Object proceed(Node<Object, Object> node, @Nullable Object input, ExecutionContext context);

	}

}
