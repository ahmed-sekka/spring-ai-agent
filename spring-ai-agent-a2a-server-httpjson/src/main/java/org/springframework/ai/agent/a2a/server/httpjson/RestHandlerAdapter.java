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

package org.springframework.ai.agent.a2a.server.httpjson;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.a2aproject.sdk.common.A2AHeaders;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.server.extensions.A2AExtensions;
import org.a2aproject.sdk.spec.TransportProtocol;
import org.a2aproject.sdk.transport.rest.context.RestContextKeys;
import org.a2aproject.sdk.transport.rest.handler.RestHandler;
import org.a2aproject.sdk.transport.rest.handler.RestHandler.HTTPRestResponse;
import org.a2aproject.sdk.transport.rest.handler.RestHandler.HTTPRestStreamingResponse;
import org.jspecify.annotations.Nullable;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * The A2A HTTP+JSON (REST) endpoints.
 *
 * @author Ilayaperumal Gopinathan
 * @author Eric Bottard
 */
public final class RestHandlerAdapter {

	private static final String NO_TENANT = "";

	private static final String TASK_ID = "taskId";

	private static final String CONFIG_ID = "configId";

	// The key of the headers in the state of the call context, the same for the
	// JSON-RPC and HTTP+JSON bindings of the SDK
	private static final String HEADERS_KEY = "headers";

	private final RestHandler restHandler;

	public RestHandlerAdapter(RestHandler restHandler) {
		this.restHandler = restHandler;
	}

	public ServerResponse sendMessage(ServerRequest request) throws Exception {
		return respond(
				this.restHandler.sendMessage(context(request, "SendMessage"), NO_TENANT, request.body(String.class)));
	}

	public ServerResponse sendStreamingMessage(ServerRequest request) throws Exception {
		return respond(this.restHandler.sendStreamingMessage(context(request, "SendStreamingMessage"), NO_TENANT,
				request.body(String.class)));
	}

	public ServerResponse getTask(ServerRequest request) {
		return respond(this.restHandler.getTask(context(request, "GetTask"), NO_TENANT, request.pathVariable(TASK_ID),
				intParam(request, "historyLength")));
	}

	public ServerResponse cancelTask(ServerRequest request) throws Exception {
		String body = request.body(String.class);
		return respond(this.restHandler.cancelTask(context(request, "CancelTask"), NO_TENANT,
				body.isEmpty() ? "{}" : body, request.pathVariable(TASK_ID)));
	}

	public ServerResponse subscribeToTask(ServerRequest request) {
		return respond(this.restHandler.subscribeToTask(context(request, "SubscribeToTask"), NO_TENANT,
				request.pathVariable(TASK_ID)));
	}

	public ServerResponse listTasks(ServerRequest request) {
		return respond(this.restHandler.listTasks(context(request, "ListTasks"), NO_TENANT,
				request.param("contextId").orElse(null), request.param("status").orElse(null),
				intParam(request, "pageSize"), request.param("pageToken").orElse(null),
				intParam(request, "historyLength"), request.param("statusTimestampAfter").orElse(null),
				request.param("includeArtifacts").map(Boolean::valueOf).orElse(null)));
	}

	public ServerResponse createTaskPushNotificationConfiguration(ServerRequest request) throws Exception {
		return respond(this.restHandler.createTaskPushNotificationConfiguration(
				context(request, "CreateTaskPushNotificationConfig"), NO_TENANT, request.body(String.class),
				request.pathVariable(TASK_ID)));
	}

	public ServerResponse getTaskPushNotificationConfiguration(ServerRequest request) {
		return respond(
				this.restHandler.getTaskPushNotificationConfiguration(context(request, "GetTaskPushNotificationConfig"),
						NO_TENANT, request.pathVariable(TASK_ID), request.pathVariable(CONFIG_ID)));
	}

	public ServerResponse listTaskPushNotificationConfigurations(ServerRequest request) {
		Integer pageSize = intParam(request, "pageSize");
		return respond(this.restHandler.listTaskPushNotificationConfigurations(
				context(request, "ListTaskPushNotificationConfigs"), NO_TENANT, request.pathVariable(TASK_ID),
				(pageSize != null) ? pageSize : 0, request.param("pageToken").orElse("")));
	}

	public ServerResponse deleteTaskPushNotificationConfiguration(ServerRequest request) {
		return respond(this.restHandler.deleteTaskPushNotificationConfiguration(
				context(request, "DeleteTaskPushNotificationConfig"), NO_TENANT, request.pathVariable(TASK_ID),
				request.pathVariable(CONFIG_ID)));
	}

	public ServerResponse getExtendedAgentCard(ServerRequest request) {
		return respond(this.restHandler.getExtendedAgentCard(context(request, "GetExtendedAgentCard"), NO_TENANT));
	}

	private static @Nullable Integer intParam(ServerRequest request, String name) {
		return request.param(name).map(Integer::valueOf).orElse(null);
	}

	private static ServerCallContext context(ServerRequest request, String method) {
		ServerCallContext context = callContext(request.headers().asHttpHeaders(), TransportProtocol.HTTP_JSON);
		context.getState().put(RestContextKeys.METHOD_NAME_KEY, method);
		return context;
	}

	private static ServerResponse respond(HTTPRestResponse response) {
		if (response instanceof HTTPRestStreamingResponse streaming) {
			return eventStream(streaming.getPublisher(), json -> json);
		}
		ServerResponse.BodyBuilder builder = ServerResponse.status(response.getStatusCode());
		String contentType = response.getContentType();
		if (contentType != null && !contentType.isEmpty()) {
			builder.contentType(MediaType.parseMediaType(contentType));
		}
		String body = response.getBody();
		return (body != null) ? builder.body(body) : builder.build();
	}

	/**
	 * Create the call context of a request.
	 */
	static ServerCallContext callContext(HttpHeaders headers, TransportProtocol transport) {
		Map<String, Object> state = new HashMap<>();
		state.put(HEADERS_KEY, headers.toSingleValueMap());
		state.put(ServerCallContext.TRANSPORT_KEY, transport);
		// TODO: Add support for authenticated users
		return new ServerCallContext(UnauthenticatedUser.INSTANCE, state,
				A2AExtensions.getRequestedExtensions(headers.getOrEmpty(A2AHeaders.A2A_EXTENSIONS)),
				headers.getFirst(A2AHeaders.A2A_VERSION));
	}

	/**
	 * Answer a stream with server-sent events.
	 */
	static <T> ServerResponse eventStream(Flow.Publisher<T> events, Function<T, String> toJson) {
		// No timeout: the agent may be waiting for a model
		return ServerResponse.sse(sse -> {
			AtomicLong eventId = new AtomicLong();
			AtomicReference<Flow.@Nullable Subscription> subscription = new AtomicReference<>();
			Runnable cancel = () -> {
				Flow.Subscription current = subscription.get();
				if (current != null) {
					current.cancel();
				}
			};
			sse.onComplete(cancel);
			sse.onTimeout(cancel);
			sse.onError(ex -> cancel.run());
			events.subscribe(new Flow.Subscriber<>() {

				@Override
				public void onSubscribe(Flow.Subscription flowSubscription) {
					subscription.set(flowSubscription);
					flowSubscription.request(Long.MAX_VALUE);
				}

				@Override
				public void onNext(T item) {
					try {
						sse.id(String.valueOf(eventId.getAndIncrement())).data(toJson.apply(item));
					}
					catch (Exception ex) {
						cancel.run();
						sse.error(ex);
					}
				}

				@Override
				public void onError(Throwable throwable) {
					sse.error(throwable);
				}

				@Override
				public void onComplete() {
					sse.complete();
				}

			});
		}, Duration.ZERO);
	}

}
