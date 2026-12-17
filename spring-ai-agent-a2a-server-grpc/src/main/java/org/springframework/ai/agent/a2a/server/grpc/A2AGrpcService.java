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

package org.springframework.ai.agent.a2a.server.grpc;

import java.util.concurrent.Executor;

import io.grpc.BindableService;
import io.grpc.ServerInterceptors;
import io.grpc.ServerServiceDefinition;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.transport.grpc.handler.CallContextFactory;
import org.a2aproject.sdk.transport.grpc.handler.GrpcHandler;

/**
 * The A2A gRPC service.
 *
 * @author Ilayaperumal Gopinathan
 */
public class A2AGrpcService implements BindableService {

	private final A2AGrpcHandler a2AGrpcHandler;

	public A2AGrpcService(RequestHandler requestHandler, AgentCard agentCard, Executor executor) {
		this.a2AGrpcHandler = new A2AGrpcHandler(requestHandler, agentCard, executor);
	}

	@Override
	public ServerServiceDefinition bindService() {
		return ServerInterceptors.intercept(this.a2AGrpcHandler, new GrpcContextInterceptor());
	}

	private static final class A2AGrpcHandler extends GrpcHandler {

		private final RequestHandler requestHandler;

		private final AgentCard agentCard;

		private final Executor executor;

		A2AGrpcHandler(RequestHandler requestHandler, AgentCard agentCard, Executor executor) {
			this.requestHandler = requestHandler;
			this.agentCard = agentCard;
			this.executor = executor;
		}

		@Override
		protected RequestHandler getRequestHandler() {
			return this.requestHandler;
		}

		@Override
		protected AgentCard getAgentCard() {
			return this.agentCard;
		}

		// The SDK declares these two non-null, but documents and handles null as "none"
		@Override
		@SuppressWarnings("NullAway")
		protected AgentCard getExtendedAgentCard() {
			return null;
		}

		@Override
		@SuppressWarnings("NullAway")
		protected CallContextFactory getCallContextFactory() {
			return null;
		}

		@Override
		protected Executor getExecutor() {
			return this.executor;
		}

	}

}
