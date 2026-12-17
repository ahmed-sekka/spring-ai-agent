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

package org.springframework.ai.agent.a2a.server.jsonrpc;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import com.google.gson.JsonSyntaxException;
import com.google.protobuf.MessageOrBuilder;
import org.a2aproject.sdk.common.A2AHeaders;
import org.a2aproject.sdk.grpc.utils.JSONRPCUtils;
import org.a2aproject.sdk.grpc.utils.ProtoUtils;
import org.a2aproject.sdk.jsonrpc.common.json.IdJsonMappingException;
import org.a2aproject.sdk.jsonrpc.common.json.InvalidParamsJsonMappingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonMappingException;
import org.a2aproject.sdk.jsonrpc.common.json.JsonProcessingException;
import org.a2aproject.sdk.jsonrpc.common.json.MethodNotFoundJsonMappingException;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2AErrorResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2ARequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2AResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CancelTaskRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CancelTaskResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CreateTaskPushNotificationConfigRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CreateTaskPushNotificationConfigResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.DeleteTaskPushNotificationConfigRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.DeleteTaskPushNotificationConfigResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetExtendedAgentCardRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetExtendedAgentCardResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskPushNotificationConfigRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskPushNotificationConfigResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTaskPushNotificationConfigsRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTaskPushNotificationConfigsResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.ListTasksResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.NonStreamingJSONRPCRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendMessageResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SubscribeToTaskRequest;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.server.extensions.A2AExtensions;
import org.a2aproject.sdk.spec.A2AError;
import org.a2aproject.sdk.spec.InternalError;
import org.a2aproject.sdk.spec.InvalidParamsError;
import org.a2aproject.sdk.spec.InvalidRequestError;
import org.a2aproject.sdk.spec.JSONParseError;
import org.a2aproject.sdk.spec.MethodNotFoundError;
import org.a2aproject.sdk.spec.TransportProtocol;
import org.a2aproject.sdk.spec.UnsupportedOperationError;
import org.a2aproject.sdk.transport.jsonrpc.context.JSONRPCContextKeys;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.jspecify.annotations.Nullable;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * The A2A JSON-RPC endpoint.
 *
 * @author Ilayaperumal Gopinathan
 * @author Christian Tzolov
 * @author Thorben Janssen
 * @author Eric Bottard
 */
public final class JSONRPCHandlerAdapter {

	private static final Log logger = LogFactory.getLog(JSONRPCHandlerAdapter.class);

	// The key of the headers in the state of the call context, the same for the
	// JSON-RPC and HTTP+JSON bindings of the SDK
	private static final String HEADERS_KEY = "headers";

	private final JSONRPCHandler jsonRpcHandler;

	public JSONRPCHandlerAdapter(JSONRPCHandler jsonRpcHandler) {
		this.jsonRpcHandler = jsonRpcHandler;
	}

	public ServerResponse handleRequest(ServerRequest serverRequest) throws Exception {
		String body = serverRequest.body(String.class);
		ServerCallContext context = callContext(serverRequest.headers().asHttpHeaders());
		// Declared outside the try block, so that errors after parsing keep the request
		// id
		A2ARequest<?> request = null;
		try {
			request = JSONRPCUtils.parseRequestBody(body, null);
			context.getState().put(JSONRPCContextKeys.METHOD_NAME_KEY, request.getMethod());
			if (request instanceof NonStreamingJSONRPCRequest<?> nonStreamingRequest) {
				return json(serializeResponse(processNonStreamingRequest(nonStreamingRequest, context)));
			}
			else {
				Flow.Publisher<SendStreamingMessageResponse> events = processStreamingRequest(request, context);
				if (events == null) {
					return json(
							serializeResponse(new A2AErrorResponse(request.getId(), new UnsupportedOperationError())));
				}
				return eventStream(events, JSONRPCHandlerAdapter::serializeResponse);
			}
		}
		catch (A2AError ex) {
			return json(serializeResponse(new A2AErrorResponse(requestId(request), ex)));
		}
		catch (InvalidParamsJsonMappingException ex) {
			return json(serializeResponse(
					new A2AErrorResponse(ex.getId(), new InvalidParamsError(null, ex.getMessage(), null))));
		}
		catch (MethodNotFoundJsonMappingException ex) {
			return json(serializeResponse(
					new A2AErrorResponse(ex.getId(), new MethodNotFoundError(null, ex.getMessage(), null))));
		}
		catch (IdJsonMappingException ex) {
			return json(serializeResponse(
					new A2AErrorResponse(ex.getId(), new InvalidRequestError(null, ex.getMessage(), null))));
		}
		catch (JsonMappingException ex) {
			return json(serializeResponse(new A2AErrorResponse(new InvalidRequestError(null, ex.getMessage(), null))));
		}
		catch (JsonSyntaxException | JsonProcessingException ex) {
			return json(serializeResponse(new A2AErrorResponse(new JSONParseError(String.valueOf(ex.getMessage())))));
		}
		catch (RuntimeException ex) {
			logger.error("Unexpected error processing A2A request", ex);
			return json(
					serializeResponse(new A2AErrorResponse(requestId(request), new InternalError("Internal error"))));
		}
	}

	private static @Nullable Object requestId(@Nullable A2ARequest<?> request) {
		return (request != null) ? request.getId() : null;
	}

	private A2AResponse<?> processNonStreamingRequest(NonStreamingJSONRPCRequest<?> request,
			ServerCallContext context) {
		if (request instanceof SendMessageRequest req) {
			return this.jsonRpcHandler.onMessageSend(req, context);
		}
		if (request instanceof GetTaskRequest req) {
			return this.jsonRpcHandler.onGetTask(req, context);
		}
		if (request instanceof CancelTaskRequest req) {
			return this.jsonRpcHandler.onCancelTask(req, context);
		}
		if (request instanceof ListTasksRequest req) {
			return this.jsonRpcHandler.onListTasks(req, context);
		}
		if (request instanceof CreateTaskPushNotificationConfigRequest req) {
			return this.jsonRpcHandler.setPushNotificationConfig(req, context);
		}
		if (request instanceof GetTaskPushNotificationConfigRequest req) {
			return this.jsonRpcHandler.getPushNotificationConfig(req, context);
		}
		if (request instanceof ListTaskPushNotificationConfigsRequest req) {
			return this.jsonRpcHandler.listPushNotificationConfigs(req, context);
		}
		if (request instanceof DeleteTaskPushNotificationConfigRequest req) {
			return this.jsonRpcHandler.deletePushNotificationConfig(req, context);
		}
		if (request instanceof GetExtendedAgentCardRequest req) {
			return this.jsonRpcHandler.onGetExtendedCardRequest(req, context);
		}
		return new A2AErrorResponse(request.getId(), new UnsupportedOperationError());
	}

	private Flow.@Nullable Publisher<SendStreamingMessageResponse> processStreamingRequest(A2ARequest<?> request,
			ServerCallContext context) {
		if (request instanceof SendStreamingMessageRequest req) {
			return this.jsonRpcHandler.onMessageSendStream(req, context);
		}
		if (request instanceof SubscribeToTaskRequest req) {
			return this.jsonRpcHandler.onSubscribeToTask(req, context);
		}
		return null;
	}

	private static ServerResponse json(String body) {
		return ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).body(body);
	}

	private static String serializeResponse(A2AResponse<?> response) {
		if (response.getError() != null) {
			return JSONRPCUtils.toJsonRPCErrorResponse(response.getId(), response.getError());
		}
		return JSONRPCUtils.toJsonRPCResultResponse(response.getId(), toProto(response));
	}

	private static MessageOrBuilder toProto(A2AResponse<?> response) {
		if (response instanceof SendMessageResponse r) {
			return ProtoUtils.ToProto.taskOrMessage(r.getResult());
		}
		if (response instanceof GetTaskResponse r) {
			return ProtoUtils.ToProto.task(r.getResult());
		}
		if (response instanceof CancelTaskResponse r) {
			return ProtoUtils.ToProto.task(r.getResult());
		}
		if (response instanceof ListTasksResponse r) {
			return ProtoUtils.ToProto.listTasksResult(r.getResult());
		}
		if (response instanceof CreateTaskPushNotificationConfigResponse r) {
			return ProtoUtils.ToProto.createTaskPushNotificationConfigResponse(r.getResult());
		}
		if (response instanceof GetTaskPushNotificationConfigResponse r) {
			return ProtoUtils.ToProto.getTaskPushNotificationConfigResponse(r.getResult());
		}
		if (response instanceof ListTaskPushNotificationConfigsResponse r) {
			return ProtoUtils.ToProto.listTaskPushNotificationConfigsResponse(r.getResult());
		}
		if (response instanceof DeleteTaskPushNotificationConfigResponse) {
			return com.google.protobuf.Empty.getDefaultInstance();
		}
		if (response instanceof GetExtendedAgentCardResponse r) {
			return ProtoUtils.ToProto.getExtendedCardResponse(r.getResult());
		}
		if (response instanceof SendStreamingMessageResponse r) {
			return ProtoUtils.ToProto.taskOrMessageStream(r.getResult());
		}
		throw new IllegalArgumentException("Unknown response type: " + response.getClass().getName());
	}

	/**
	 * Create the call context of a request.
	 */
	static ServerCallContext callContext(HttpHeaders headers) {
		Map<String, Object> state = new HashMap<>();
		state.put(HEADERS_KEY, headers.toSingleValueMap());
		state.put(ServerCallContext.TRANSPORT_KEY, TransportProtocol.JSONRPC);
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
