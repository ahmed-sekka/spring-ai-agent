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

package org.springframework.ai.agent.integration;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Server;
import io.grpc.ServerBuilder;
import org.a2aproject.sdk.A2A;
import org.a2aproject.sdk.client.transport.grpc.GrpcTransport;
import org.a2aproject.sdk.client.transport.grpc.GrpcTransportConfigBuilder;
import org.a2aproject.sdk.client.transport.rest.RestTransport;
import org.a2aproject.sdk.client.transport.rest.RestTransportConfigBuilder;
import org.a2aproject.sdk.jsonrpc.common.json.JsonUtil;
import org.a2aproject.sdk.server.AgentCardCacheMetadata;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.config.DefaultValuesConfigProvider;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.server.tasks.InMemoryTaskStore;
import org.a2aproject.sdk.server.tasks.PushNotificationSender;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.a2aproject.sdk.spec.TransportProtocol;
import org.a2aproject.sdk.transport.jsonrpc.handler.JSONRPCHandler;
import org.a2aproject.sdk.transport.rest.handler.RestHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.ai.agent.AbstractAgent;
import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.a2a.client.A2ARemoteAgent;
import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.ai.agent.a2a.server.ConvertingAgent;
import org.springframework.ai.agent.a2a.server.grpc.A2AGrpcService;
import org.springframework.ai.agent.a2a.server.httpjson.RestHandlerAdapter;
import org.springframework.ai.agent.a2a.server.jsonrpc.JSONRPCHandlerAdapter;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.util.Assert;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests a Spring AI Agent A2A client calling a Spring AI Agent A2A server, over each
 * transport.
 *
 * @author Ilayaperumal Gopinathan
 */
@SpringBootTest(classes = SpringClientToSpringServerTests.A2AServerApplication.class,
		webEnvironment = WebEnvironment.RANDOM_PORT)
class SpringClientToSpringServerTests {

	private final List<ManagedChannel> channels = new ArrayList<>();

	@LocalServerPort
	private int port;

	@AfterEach
	void shutdownChannels() {
		this.channels.forEach(ManagedChannel::shutdownNow);
	}

	@ParameterizedTest(name = "{0}")
	@EnumSource(TransportProtocol.class)
	void clientGetsTheAnswerOfTheRemoteAgent(TransportProtocol transport) throws Exception {
		String answer = client(transport).run("world", RunIdentification.random(), true).result().output();

		assertThat(answer).isEqualTo("Hello, world");
	}

	private Agent<String, String> client(TransportProtocol transport) {
		// The card lists every transport, and the client always has JSON-RPC: keep only
		// the interface under test, so that the client uses it
		AgentCard card = A2A.getAgentCard("http://localhost:" + this.port);
		List<AgentInterface> underTest = card.supportedInterfaces()
			.stream()
			.filter(i -> i.protocolBinding().equals(transport.asString()))
			.toList();
		return A2ARemoteAgent.builder(AgentCard.builder(card).supportedInterfaces(underTest).build())
			.inputType(String.class)
			.outputType(String.class)
			.configureClient(cb -> {
				switch (transport) {
					case JSONRPC -> {
						// The default transport
					}
					case HTTP_JSON -> cb.withTransport(RestTransport.class, new RestTransportConfigBuilder());
					case GRPC ->
						cb.withTransport(GrpcTransport.class, new GrpcTransportConfigBuilder().channelFactory(url -> {
							ManagedChannel channel = ManagedChannelBuilder.forTarget(url).usePlaintext().build();
							this.channels.add(channel);
							return channel;
						}));
				}
			})
			.build();
	}

	private static Agent<String, String> helloAgent() {
		return new AbstractAgent<>("hello", "hello", new ParameterizedTypeReference<String>() {
		}, new ParameterizedTypeReference<String>() {
		}, Map.of(), ExecutionPipeline.builder().build()) {
			@Override
			protected String execute(String input, ExecutionContext context) {
				return "Hello, " + input;
			}
		};
	}

	/**
	 * Application serving an agent with the A2A server module.
	 */
	@SpringBootConfiguration
	@EnableAutoConfiguration
	static class A2AServerApplication {

		@Bean(destroyMethod = "shutdownNow")
		ExecutorService a2aThreads() {
			return Executors.newCachedThreadPool();
		}

		@Bean(destroyMethod = "close")
		TestRequestHandler testRequestHandler(ExecutorService a2aThreads) {
			return new TestRequestHandler(
					AgentExecutorAdapter.builder(ConvertingAgent.builder(helloAgent()).build()).build(), a2aThreads);
		}

		/**
		 * The card of the agent. The servers start on random ports, so the card that is
		 * served is built when requested, with the ports the servers got. The handlers
		 * only need it for its capabilities, and get one with port 0.
		 */
		static AgentCard card(int port, int grpcPort) {
			return AgentCard.builder()
				.name("test-agent")
				.description("Agent under test")
				.version("1.0")
				.capabilities(AgentCapabilities.builder().streaming(true).build())
				.defaultInputModes(List.of("text"))
				.defaultOutputModes(List.of("text"))
				.skills(List.of())
				.supportedInterfaces(List.of(
						new AgentInterface(TransportProtocol.JSONRPC.asString(), "http://localhost:" + port + "/", "",
								AgentInterface.CURRENT_PROTOCOL_VERSION),
						new AgentInterface(TransportProtocol.HTTP_JSON.asString(), "http://localhost:" + port, "",
								AgentInterface.CURRENT_PROTOCOL_VERSION),
						new AgentInterface(TransportProtocol.GRPC.asString(), "localhost:" + grpcPort, "",
								AgentInterface.CURRENT_PROTOCOL_VERSION)))
				.build();
		}

		@Bean
		RouterFunction<ServerResponse> jsonRpcRouter(TestRequestHandler testRequestHandler,
				ExecutorService a2aThreads) {
			JSONRPCHandlerAdapter adapter = new JSONRPCHandlerAdapter(
					new JSONRPCHandler(card(0, 0), testRequestHandler.requestHandler(), a2aThreads));
			return RouterFunctions.route().POST("/", adapter::handleRequest).build();
		}

		@Bean
		RouterFunction<ServerResponse> httpJsonRouter(TestRequestHandler testRequestHandler,
				ExecutorService a2aThreads) {
			AgentCard agentCard = card(0, 0);
			RestHandlerAdapter adapter = new RestHandlerAdapter(
					new RestHandler(agentCard, new AgentCardCacheMetadata(agentCard, new DefaultValuesConfigProvider()),
							testRequestHandler.requestHandler(), a2aThreads));
			return RouterFunctions.route()
				.POST("/message:send", adapter::sendMessage)
				.POST("/message:stream", adapter::sendStreamingMessage)
				.GET("/tasks/{taskId}", adapter::getTask)
				.POST("/tasks/{taskId}:cancel", adapter::cancelTask)
				.POST("/tasks/{taskId}:subscribe", adapter::subscribeToTask)
				.GET("/tasks", adapter::listTasks)
				.POST("/tasks/{taskId}/pushNotificationConfigs", adapter::createTaskPushNotificationConfiguration)
				.GET("/tasks/{taskId}/pushNotificationConfigs/{configId}",
						adapter::getTaskPushNotificationConfiguration)
				.GET("/tasks/{taskId}/pushNotificationConfigs", adapter::listTaskPushNotificationConfigurations)
				.DELETE("/tasks/{taskId}/pushNotificationConfigs/{configId}",
						adapter::deleteTaskPushNotificationConfiguration)
				.GET("/extendedAgentCard", adapter::getExtendedAgentCard)
				.build();
		}

		@Bean
		RouterFunction<ServerResponse> agentCardRouter(Server grpcServer) {
			return RouterFunctions.route()
				.GET("/.well-known/agent-card.json",
						request -> ServerResponse.ok()
							.contentType(MediaType.APPLICATION_JSON)
							.body(JsonUtil.toJson(card(request.uri().getPort(), grpcServer.getPort()))))
				.build();
		}

		@Bean(destroyMethod = "shutdownNow")
		Server grpcServer(TestRequestHandler testRequestHandler, ExecutorService a2aThreads) throws IOException {
			return ServerBuilder.forPort(0)
				.addService(new A2AGrpcService(testRequestHandler.requestHandler(), card(0, 0), a2aThreads))
				.build()
				.start();
		}

	}

	/**
	 * An in-memory A2A request handler, with longer timeouts than the SDK defaults.
	 */
	static final class TestRequestHandler implements AutoCloseable {

		private final MainEventBusProcessor eventBusProcessor;

		private final DefaultRequestHandler requestHandler;

		TestRequestHandler(AgentExecutor agentExecutor, ExecutorService executor) {
			InMemoryTaskStore taskStore = new InMemoryTaskStore();
			MainEventBus eventBus = new MainEventBus();
			InMemoryQueueManager queueManager = new InMemoryQueueManager(taskStore, eventBus);
			// Push notifications are not under test: a no-op sender is enough
			this.eventBusProcessor = new MainEventBusProcessor(eventBus, taskStore, PushNotificationSender.NOOP,
					queueManager);
			this.requestHandler = DefaultRequestHandler.builder()
				.agentExecutor(agentExecutor)
				.taskStore(taskStore)
				.queueManager(queueManager)
				.mainEventBusProcessor(this.eventBusProcessor)
				.executor(executor)
				.eventConsumerExecutor(executor)
				.authorizationRequired(false)
				.pushNotificationsEnabled(false)
				.build();
			// The SDK builder hard-codes timeouts of 5 and 2 seconds, too short for a
			// cold JVM
			setTimeout("agentCompletionTimeoutSeconds", 120);
			setTimeout("consumptionCompletionTimeoutSeconds", 10);
		}

		RequestHandler requestHandler() {
			return this.requestHandler;
		}

		@Override
		public void close() {
			// Its thread would otherwise outlive the server, and stop() is not public
			Method stop = ReflectionUtils.findMethod(MainEventBusProcessor.class, "stop");
			Assert.state(stop != null, "No method stop() in MainEventBusProcessor");
			ReflectionUtils.makeAccessible(stop);
			ReflectionUtils.invokeMethod(stop, this.eventBusProcessor);
		}

		private void setTimeout(String name, int seconds) {
			Field timeout = ReflectionUtils.findField(DefaultRequestHandler.class, name);
			Assert.state(timeout != null, () -> "No field " + name + " in DefaultRequestHandler");
			ReflectionUtils.makeAccessible(timeout);
			ReflectionUtils.setField(timeout, this.requestHandler, seconds);
		}

	}

}
