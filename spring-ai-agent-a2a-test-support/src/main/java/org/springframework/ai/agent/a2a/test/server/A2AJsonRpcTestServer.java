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

package org.springframework.ai.agent.a2a.test.server;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Flow;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.a2aproject.sdk.grpc.utils.JSONRPCUtils;
import org.a2aproject.sdk.grpc.utils.ProtoUtils;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2ARequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.A2AResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.CancelTaskRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.GetTaskRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendMessageResponse;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageRequest;
import org.a2aproject.sdk.jsonrpc.common.wrappers.SendStreamingMessageResponse;
import org.a2aproject.sdk.server.ServerCallContext;
import org.a2aproject.sdk.server.TransportMetadata;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TransportProtocol;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;

/**
 * Minimal A2A server for tests: serves an {@link AgentExecutor} over HTTP with the A2A
 * JSON-RPC binding, so that clients running outside of the JVM, like a Python one in a
 * container, can talk to it. It serves the agent card and the {@code SendMessage},
 * {@code SendStreamingMessage}, {@code GetTask} and {@code CancelTask} operations.
 *
 * @author Ilayaperumal Gopinathan
 */
public final class A2AJsonRpcTestServer implements AutoCloseable {

	private final HttpServer http;

	private final A2ATestServer server;

	private final JSONRPCHandler handler;

	private final String cardJson;

	/**
	 * Create and start the server, on a free port.
	 * @param executor the executor of the agent to serve, like an
	 * {@code AgentExecutorAdapter}
	 * @param host the host name clients use to reach this server, written in the card
	 */
	public A2AJsonRpcTestServer(AgentExecutor executor, String host) throws Exception {
		this.http = HttpServer.create(new InetSocketAddress(0), 0);
		// Blocking calls have to wait for a model
		this.server = new A2ATestServer(executor, 120, 10);
		AgentCard card = A2ATestServer.cardBuilder(true)
			.supportedInterfaces(List.of(new AgentInterface(TransportProtocol.JSONRPC.asString(),
					"http://" + host + ":" + this.http.getAddress().getPort() + "/", "",
					AgentInterface.CURRENT_PROTOCOL_VERSION)))
			.build();
		this.cardJson = JsonUtil.toJson(card);
		this.handler = new JSONRPCHandler(card, this.server.requestHandler(), this.server.executor());

		this.http.createContext("/.well-known/agent-card.json", exchange -> respond(exchange, this.cardJson));
		this.http.createContext("/", this::serve);
		this.http.setExecutor(this.server.executor());
		this.http.start();
	}

	/**
	 * The port the server listens to.
	 */
	public int port() {
		return this.http.getAddress().getPort();
	}

	private void serve(HttpExchange exchange) throws IOException {
		String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		try {
			A2ARequest<?> request = JSONRPCUtils.parseRequestBody(body, "");
			ServerCallContext context = new ServerCallContext(UnauthenticatedUser.INSTANCE, new HashMap<>(), Set.of(),
					exchange.getRequestHeaders().getFirst("A2A-Version"));
			if (request instanceof SendMessageRequest sendMessage) {
				respond(exchange, send(sendMessage, context));
			}
			else if (request instanceof SendStreamingMessageRequest streaming) {
				stream(exchange, streaming, context);
			}
			else if (request instanceof GetTaskRequest getTask) {
				respond(exchange, task(this.handler.onGetTask(getTask, context)));
			}
			else if (request instanceof CancelTaskRequest cancelTask) {
				respond(exchange, task(this.handler.onCancelTask(cancelTask, context)));
			}
			else {
				throw new UnsupportedOperationException("Unsupported request: " + request.getClass().getSimpleName());
			}
		}
		catch (IOException ex) {
			throw ex;
		}
		catch (Exception ex) {
			throw new IOException(ex);
		}
	}

	private String send(SendMessageRequest request, ServerCallContext context) {
		SendMessageResponse response = this.handler.onMessageSend(request, context);
		if (response.getError() != null) {
			return JSONRPCUtils.toJsonRPCErrorResponse(response.getId(), response.getError());
		}
		return JSONRPCUtils.toJsonRPCResultResponse(response.getId(),
				ProtoUtils.ToProto.taskOrMessage(response.getResult()));
	}

	private static String task(A2AResponse<Task> response) {
		if (response.getError() != null) {
			return JSONRPCUtils.toJsonRPCErrorResponse(response.getId(), response.getError());
		}
		return JSONRPCUtils.toJsonRPCResultResponse(response.getId(), ProtoUtils.ToProto.task(response.getResult()));
	}

	/**
	 * Answer with server-sent events, one per event of the task, until the task ends.
	 * This is how an agent slower than the few seconds a blocking call can wait is
	 * served.
	 */
	private void stream(HttpExchange exchange, SendStreamingMessageRequest request, ServerCallContext context)
			throws IOException, InterruptedException {
		exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
		exchange.sendResponseHeaders(200, 0);
		OutputStream out = exchange.getResponseBody();
		CountDownLatch done = new CountDownLatch(1);
		this.handler.onMessageSendStream(request, context).subscribe(new Flow.Subscriber<>() {

			@Override
			public void onSubscribe(Flow.Subscription subscription) {
				subscription.request(Long.MAX_VALUE);
			}

			@Override
			public void onNext(SendStreamingMessageResponse response) {
				try {
					String json = (response.getError() != null)
							? JSONRPCUtils.toJsonRPCErrorResponse(response.getId(), response.getError())
							: JSONRPCUtils.toJsonRPCResultResponse(response.getId(),
									ProtoUtils.ToProto.taskOrMessageStream(response.getResult()));
					out.write(("data: " + json + "\n\n").getBytes(StandardCharsets.UTF_8));
					out.flush();
				}
				catch (IOException ex) {
					done.countDown();
				}
			}

			@Override
			public void onError(Throwable throwable) {
				done.countDown();
			}

			@Override
			public void onComplete() {
				done.countDown();
			}

		});
		done.await();
		exchange.close();
	}

	private static void respond(HttpExchange exchange, String json) throws IOException {
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("Content-Type", "application/json");
		exchange.sendResponseHeaders(200, bytes.length);
		exchange.getResponseBody().write(bytes);
		exchange.close();
	}

	@Override
	public void close() {
		this.http.stop(0);
		this.server.close();
	}

	/**
	 * Tells the A2A SDK, through the {@code ServiceLoader}, that the JSON-RPC transport
	 * is available, as a card is only accepted for the transports it finds.
	 */
	public static class JsonRpcTransport implements TransportMetadata {

		@Override
		public String getTransportProtocol() {
			return TransportProtocol.JSONRPC.asString();
		}

	}

}
