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

package org.springframework.ai.agent.a2a.server.autoconfigure;

import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.server.events.InMemoryQueueManager;
import org.a2aproject.sdk.server.events.MainEventBus;
import org.a2aproject.sdk.server.events.MainEventBusProcessor;
import org.a2aproject.sdk.server.requesthandlers.DefaultRequestHandler;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.server.tasks.InMemoryTaskStore;
import org.a2aproject.sdk.server.tasks.PushNotificationSender;

import org.springframework.util.Assert;
import org.springframework.util.ReflectionUtils;

/**
 * Builds an in-memory A2A request handler for an agent executor.
 *
 * @author Eric Bottard
 * @author Ilayaperumal Gopinathan
 */
public abstract class RequestHandlerUtils {

	public static RequestHandler createRequestHandler(AgentExecutor agentExecutor, ExecutorService executor) {
		InMemoryTaskStore taskStore = new InMemoryTaskStore();
		MainEventBus eventBus = new MainEventBus();
		InMemoryQueueManager queueManager = new InMemoryQueueManager(taskStore, eventBus);
		// Push notifications are not supported: a no-op sender is enough
		MainEventBusProcessor eventBusProcessor = new MainEventBusProcessor(eventBus, taskStore,
				PushNotificationSender.NOOP, queueManager);
		DefaultRequestHandler requestHandler = DefaultRequestHandler.builder()
			.agentExecutor(agentExecutor)
			.taskStore(taskStore)
			.queueManager(queueManager)
			.mainEventBusProcessor(eventBusProcessor)
			.executor(executor)
			.eventConsumerExecutor(executor)
			.authorizationRequired(false)
			.pushNotificationsEnabled(false)
			.build();
		setTimeout(requestHandler, "agentCompletionTimeoutSeconds", 120);
		setTimeout(requestHandler, "consumptionCompletionTimeoutSeconds", 10);
		return requestHandler;
	}

	private static void setTimeout(DefaultRequestHandler requestHandler, String name, int seconds) {
		Field timeout = ReflectionUtils.findField(DefaultRequestHandler.class, name);
		Assert.state(timeout != null, () -> "No field " + name + " in DefaultRequestHandler");
		ReflectionUtils.makeAccessible(timeout);
		ReflectionUtils.setField(timeout, requestHandler, seconds);
	}

}
