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

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.a2aproject.sdk.client.ClientBuilder;
import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.server.tasks.InMemoryPushNotificationConfigStore;
import org.a2aproject.sdk.server.tasks.InMemoryTaskStore;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;

import org.springframework.ai.agent.a2a.test.transport.InProcessClientTransport;
import org.springframework.ai.agent.a2a.test.transport.InProcessClientTransportConfig;
import org.springframework.ai.agent.a2a.test.transport.InProcessClientTransportProvider;
import org.springframework.util.Assert;
import org.springframework.util.ReflectionUtils;

/**
 * The A2A SDK server of the tests, around an {@link AgentExecutor}: in-memory task store
 * and queues, an event bus, and a {@link RequestHandler} calling the executor, without
 * any transport. The transports are in front of it: the in-process one for clients in the
 * same JVM, see {@link #inProcessTransport()}, and the HTTP one of
 * {@link A2AJsonRpcTestServer}.
 * <p>
 * It owns threads, so it has to be {@link #close() closed}.
 *
 * @author Ilayaperumal Gopinathan
 */
public final class A2ATestServer implements AutoCloseable {

	private final ExecutorService executor = Executors.newCachedThreadPool();

	private final MainEventBusProcessor eventBusProcessor;

	private final DefaultRequestHandler requestHandler;

	/**
	 * Create a server calling the executor, whose blocking calls wait up to 10 seconds
	 * for the events of a task to be consumed.
	 */
	public A2ATestServer(AgentExecutor agentExecutor) {
		this(agentExecutor, -1, 10);
	}

	/**
	 * Create a server calling the executor, with the given timeouts for blocking calls.
	 * The A2A SDK builder hard-codes timeouts of a few seconds, too short for the slower
	 * cases, and they cannot be configured outside of a CDI environment.
	 * @param agentExecutor the executor of the agent to serve
	 * @param agentTimeoutSeconds how long a blocking call waits for the agent to end, or
	 * a negative number for the default of the SDK
	 * @param consumptionTimeoutSeconds how long a blocking call waits for the events of
	 * the task to be consumed
	 */
	public A2ATestServer(AgentExecutor agentExecutor, int agentTimeoutSeconds, int consumptionTimeoutSeconds) {
		InMemoryTaskStore taskStore = new InMemoryTaskStore();
		MainEventBus eventBus = new MainEventBus();
		InMemoryQueueManager queueManager = new InMemoryQueueManager(taskStore, eventBus);
		// Push notifications are not under test: a no-op sender is enough
		this.eventBusProcessor = new MainEventBusProcessor(eventBus, taskStore, (event, task) -> {
		}, queueManager);
		this.eventBusProcessor.start();
		this.requestHandler = DefaultRequestHandler.builder()
			.agentExecutor(agentExecutor)
			.taskStore(taskStore)
			.queueManager(queueManager)
			.pushConfigStore(new InMemoryPushNotificationConfigStore())
			.mainEventBusProcessor(this.eventBusProcessor)
			.executor(this.executor)
			.eventConsumerExecutor(this.executor)
			.authorizationRequired(false)
			.pushNotificationsEnabled(false)
			.build();
		if (agentTimeoutSeconds >= 0) {
			setTimeout("agentCompletionTimeoutSeconds", agentTimeoutSeconds);
		}
		setTimeout("consumptionCompletionTimeoutSeconds", consumptionTimeoutSeconds);
	}

	/**
	 * The handler of the requests of the transports.
	 */
	public RequestHandler requestHandler() {
		return this.requestHandler;
	}

	/**
	 * The threads of the server, for the transports to use as well.
	 */
	public ExecutorService executor() {
		return this.executor;
	}

	/**
	 * Configure a client to call this server in-process, with the card of
	 * {@link #inProcessCard(boolean)}.
	 */
	public Consumer<ClientBuilder> inProcessTransport() {
		return builder -> builder.withTransport(InProcessClientTransport.class,
				new InProcessClientTransportConfig(this.requestHandler));
	}

	/**
	 * The common card of the tests, without interfaces.
	 * @param streaming whether the agent supports streaming
	 */
	public static AgentCard.Builder cardBuilder(boolean streaming) {
		return AgentCard.builder()
			.name("test-agent")
			.description("Agent under test")
			.version("1.0")
			.capabilities(AgentCapabilities.builder().streaming(streaming).build())
			.defaultInputModes(List.of("text"))
			.defaultOutputModes(List.of("text"))
			.skills(List.of());
	}

	/**
	 * The common card of the tests, with the interface of the in-process transport.
	 * @param streaming whether the agent supports streaming
	 */
	public static AgentCard inProcessCard(boolean streaming) {
		return cardBuilder(streaming)
			.supportedInterfaces(
					List.of(new AgentInterface(InProcessClientTransportProvider.PROTOCOL, "inprocess://test")))
			.build();
	}

	@Override
	public void close() {
		this.executor.shutdownNow();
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
