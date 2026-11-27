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

import java.util.Objects;

import org.a2aproject.sdk.client.transport.spi.ClientTransportConfig;
import org.a2aproject.sdk.server.auth.UnauthenticatedUser;
import org.a2aproject.sdk.server.auth.User;
import org.a2aproject.sdk.server.requesthandlers.RequestHandler;

/**
 * Configuration for {@link InProcessClientTransport}: carries the {@link RequestHandler}
 * that calls are delegated to, and the {@link User} on whose behalf calls are made.
 *
 * @author Eric Bottard
 */
public class InProcessClientTransportConfig extends ClientTransportConfig<InProcessClientTransport> {

	private final RequestHandler requestHandler;

	private User user = UnauthenticatedUser.INSTANCE;

	public InProcessClientTransportConfig(RequestHandler requestHandler) {
		this.requestHandler = Objects.requireNonNull(requestHandler, "requestHandler must not be null");
	}

	public RequestHandler getRequestHandler() {
		return this.requestHandler;
	}

	public User getUser() {
		return this.user;
	}

	public InProcessClientTransportConfig setUser(User user) {
		this.user = Objects.requireNonNull(user, "user must not be null");
		return this;
	}

}
