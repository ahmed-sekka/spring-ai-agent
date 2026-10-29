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
 * An interceptor wrapping a repeated operation of a run, through the interceptor
 * interface of its concern:
 * {@link org.springframework.ai.agent.model.ModelCallInterceptor ModelCallInterceptor},
 * {@link org.springframework.ai.agent.tools.ToolCallInterceptor ToolCallInterceptor},
 * {@link org.springframework.ai.agent.graph.NodeInterceptor NodeInterceptor} or
 * {@link org.springframework.ai.agent.conversation.ConversationInterceptor
 * ConversationInterceptor}. Interceptors are installed by a {@link Feature} with
 * {@link ExecutionPipeline.Builder#installInterceptor(AgentInterceptor)}.
 * <p>
 * Each interceptor interface is a functional interface with an
 * {@code R aroundXxx(J jp, arg1, arg2, ...)} method, where the joinpoint {@code J} is a
 * functional interface of type {@code (arg1, arg2, ...) -> R} whose method, typically
 * {@code proceed}, calls the next interceptor and ultimately the intercepted operation.
 * An interceptor can change the arguments, proceed zero, one or several times, and change
 * the result. A custom interceptor interface follows the same pattern, implementing
 * {@link #wrap(Object)} with a {@code default} method delegating to {@code aroundXxx}.
 * <p>
 * Interceptors run inline, on the thread of the agent, and the exceptions they throw
 * propagate to the caller of the operation. The interceptors of the tool calls and later
 * model rounds of a {@link org.springframework.ai.agent.chatclient.ChatClientAgent
 * ChatClientAgent} run on Reactor threads when streaming, without the
 * {@code ThreadLocal}s of the agent thread. They are chained in the order they were
 * installed, the last one being the outermost, and the ones of the outer agents wrap the
 * ones of a sub agent.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 * @param <J> the joinpoint type of the intercepted operation
 * @see ExecutionPipeline#intercept(Class, Object)
 */
public interface AgentInterceptor<J> {

	/**
	 * Wrap the rest of the chain with this interceptor.
	 * @param next the rest of the chain
	 * @return a joinpoint calling this interceptor, which proceeds with {@code next}
	 */
	J wrap(J next);

}
