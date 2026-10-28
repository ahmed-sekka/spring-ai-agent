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

package org.springframework.ai.agent.a2a.client;

import org.a2aproject.sdk.client.MessageEvent;
import org.a2aproject.sdk.client.TaskEvent;
import org.a2aproject.sdk.client.TaskUpdateEvent;

import org.springframework.ai.agent.AgentEvent;

/**
 * An event the A2A client received from the remote agent, published on the run so that
 * listeners can observe the exchange: the message or the task, and for a streamed call
 * each update of the task. The task state is {@code source().getTask().status().state()},
 * and artifact chunks are the {@link TaskUpdateEvent#getUpdateEvent() update event} of an
 * {@link A2ATaskUpdateEvent}.
 *
 * @author Eric Bottard
 */
public sealed interface A2AClientEvent extends AgentEvent {

	/**
	 * The remote agent answered with a message.
	 *
	 * @param path the path of the context of the agent
	 * @param source the event of the A2A client
	 */
	record A2AMessageEvent(String path, MessageEvent source) implements A2AClientEvent {
	}

	/**
	 * The remote agent reported its task: the response of a call that blocks, or a
	 * snapshot of the task a server may send first to a streamed call.
	 *
	 * @param path the path of the context of the agent
	 * @param source the event of the A2A client
	 */
	record A2ATaskEvent(String path, TaskEvent source) implements A2AClientEvent {
	}

	/**
	 * The task of the remote agent was updated, its status or one of its artifacts, which
	 * only a streamed call delivers.
	 *
	 * @param path the path of the context of the agent
	 * @param source the event of the A2A client
	 */
	record A2ATaskUpdateEvent(String path, TaskUpdateEvent source) implements A2AClientEvent {
	}

}
