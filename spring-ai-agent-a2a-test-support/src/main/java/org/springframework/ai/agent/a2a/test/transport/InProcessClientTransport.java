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

package org.springframework.ai.agent.a2a.test.transport;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.Flow;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.a2aproject.sdk.client.transport.spi.ClientTransport;
import org.a2aproject.sdk.client.transport.spi.interceptors.ClientCallContext;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksResult;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.spec.A2AClientException;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.CancelTaskParams;
import org.a2aproject.sdk.spec.DeleteTaskPushNotificationConfigParams;
import org.a2aproject.sdk.spec.EventKind;
import org.a2aproject.sdk.spec.GetExtendedAgentCardParams;
import org.a2aproject.sdk.spec.GetTaskPushNotificationConfigParams;
import org.a2aproject.sdk.spec.ListTaskPushNotificationConfigsParams;
import org.a2aproject.sdk.spec.ListTaskPushNotificationConfigsResult;
import org.a2aproject.sdk.spec.ListTasksParams;
import org.a2aproject.sdk.spec.MessageSendParams;
import org.a2aproject.sdk.spec.StreamingEventKind;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskIdParams;
import org.a2aproject.sdk.spec.TaskPushNotificationConfig;
import org.a2aproject.sdk.spec.TaskQueryParams;
import org.jspecify.annotations.Nullable;

/**
 * A {@link ClientTransport} that invokes a {@link RequestHandler} directly, in-process.
 *
 * <p>
 * No serialization takes place and {@code ClientCallInterceptor}s are not applied, as
 * there is no wire payload to intercept. The {@link ClientCallContext} state and headers
 * are made available to the handler through the {@link ServerCallContext} state (the
 * headers under the {@value #HEADERS_KEY} key). The extended agent card is the card the
 * client was built with.
 *
 * @author Eric Bottard
 */
public class InProcessClientTransport implements ClientTransport {

	/**
	 * The key of the {@link ServerCallContext} state holding the headers of the
	 * {@link ClientCallContext}.
	 */
	public static final String HEADERS_KEY = "headers";

	private final RequestHandler handler;

	private final InProcessClientTransportConfig config;

	private final AgentCard agentCard;

	/**
	 * Create a transport delegating to the handler of the given configuration, for the
	 * given agent card.
	 */
	public InProcessClientTransport(InProcessClientTransportConfig config, AgentCard agentCard) {
		this.config = config;
		this.agentCard = agentCard;
		this.handler = config.getRequestHandler();
	}

	@Override
	public EventKind sendMessage(MessageSendParams request, @Nullable ClientCallContext context)
			throws A2AClientException {
		return call(() -> this.handler.onMessageSend(request, serverContext(context)));
	}

	@Override
	public void sendMessageStreaming(MessageSendParams request, Consumer<StreamingEventKind> eventConsumer,
			Consumer<Throwable> errorConsumer, @Nullable ClientCallContext context) throws A2AClientException {
		Flow.Publisher<StreamingEventKind> publisher = call(
				() -> this.handler.onMessageSendStream(request, serverContext(context)));
		consume(publisher, eventConsumer, errorConsumer);
	}

	@Override
	public Task getTask(TaskQueryParams request, @Nullable ClientCallContext context) throws A2AClientException {
		return call(() -> this.handler.onGetTask(request, serverContext(context)));
	}

	@Override
	public Task cancelTask(CancelTaskParams request, @Nullable ClientCallContext context) throws A2AClientException {
		return call(() -> this.handler.onCancelTask(request, serverContext(context)));
	}

	@Override
	public ListTasksResult listTasks(ListTasksParams request, @Nullable ClientCallContext context)
			throws A2AClientException {
		return call(() -> this.handler.onListTasks(request, serverContext(context)));
	}

	@Override
	public TaskPushNotificationConfig createTaskPushNotificationConfiguration(TaskPushNotificationConfig request,
			@Nullable ClientCallContext context) throws A2AClientException {
		return call(() -> this.handler.onCreateTaskPushNotificationConfig(request, serverContext(context)));
	}

	@Override
	public TaskPushNotificationConfig getTaskPushNotificationConfiguration(GetTaskPushNotificationConfigParams request,
			@Nullable ClientCallContext context) throws A2AClientException {
		return call(() -> this.handler.onGetTaskPushNotificationConfig(request, serverContext(context)));
	}

	@Override
	public ListTaskPushNotificationConfigsResult listTaskPushNotificationConfigurations(
			ListTaskPushNotificationConfigsParams request, @Nullable ClientCallContext context)
			throws A2AClientException {
		return call(() -> this.handler.onListTaskPushNotificationConfigs(request, serverContext(context)));
	}

	@Override
	public void deleteTaskPushNotificationConfigurations(DeleteTaskPushNotificationConfigParams request,
			@Nullable ClientCallContext context) throws A2AClientException {
		call(() -> {
			this.handler.onDeleteTaskPushNotificationConfig(request, serverContext(context));
			return null;
		});
	}

	@Override
	public void subscribeToTask(TaskIdParams request, Consumer<StreamingEventKind> eventConsumer,
			Consumer<Throwable> errorConsumer, @Nullable ClientCallContext context) throws A2AClientException {
		Flow.Publisher<StreamingEventKind> publisher = call(
				() -> this.handler.onSubscribeToTask(request, serverContext(context)));
		consume(publisher, eventConsumer, errorConsumer);
	}

	@Override
	public AgentCard getExtendedAgentCard(GetExtendedAgentCardParams request, @Nullable ClientCallContext context)
			throws A2AClientException {
		// RequestHandler has no counterpart for this operation: in-process, the card the
		// client was built with is as extended as it gets.
		return this.agentCard;
	}

	@Override
	public void close() {
		// Nothing to release: the RequestHandler is owned by the caller.
	}

	private ServerCallContext serverContext(@Nullable ClientCallContext context) {
		Map<String, Object> state = new HashMap<>();
		if (context != null) {
			if (context.getState() != null) {
				state.putAll(context.getState());
			}
			if (context.getHeaders() != null) {
				state.put(HEADERS_KEY, Map.copyOf(context.getHeaders()));
			}
		}
		state.put(ServerCallContext.TRANSPORT_KEY, "inprocess");
		return new ServerCallContext(this.config.getUser(), state, new HashSet<>());
	}

	private static <T> T call(Supplier<T> action) throws A2AClientException {
		try {
			return action.get();
		}
		catch (A2AError ex) {
			throw new A2AClientException(ex);
		}
	}

	private static void consume(Flow.Publisher<StreamingEventKind> publisher, Consumer<StreamingEventKind> onEvent,
			Consumer<Throwable> onError) {
		publisher.subscribe(new Flow.Subscriber<>() {
			@Override
			public void onSubscribe(Flow.Subscription subscription) {
				subscription.request(Long.MAX_VALUE);
			}

			@Override
			public void onNext(StreamingEventKind item) {
				onEvent.accept(item);
			}

			@Override
			public void onError(Throwable throwable) {
				onError.accept(throwable instanceof A2AError err ? new A2AClientException(err) : throwable);
			}

			@Override
			public void onComplete() {
			}
		});
	}

}
