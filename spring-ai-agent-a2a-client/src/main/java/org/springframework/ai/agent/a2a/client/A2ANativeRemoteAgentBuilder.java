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

import java.time.Duration;
import java.util.function.Consumer;
import java.util.function.Function;

import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.ClientBuilder;
import org.a2aproject.sdk.client.config.ClientConfig;
import org.a2aproject.sdk.client.config.ClientConfig.Builder;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransport;
import org.a2aproject.sdk.client.transport.jsonrpc.JSONRPCTransportConfigBuilder;
import org.a2aproject.sdk.client.transport.spi.interceptors.ClientCallContext;
import org.a2aproject.sdk.spec.A2AClientException;
import org.a2aproject.sdk.spec.AgentCard;
import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.AbstractAgentBuilder;
import org.springframework.ai.agent.ExecutionContext;
import org.springframework.util.Assert;

/**
 * Builder of an {@link A2ANativeRemoteAgent}, for the remote agent of an agent card.
 *
 * @author Ilayaperumal Gopinathan
 * @author Eric Bottard
 */
public class A2ANativeRemoteAgentBuilder extends AbstractAgentBuilder<A2ANativeRemoteAgentBuilder> {

	protected final AgentCard agentCard;

	protected Consumer<ClientBuilder> clientBuilderCustomizer = clientBuilder -> {
	};

	protected Consumer<ClientConfig.Builder> clientConfigBuilderCustomizer = clientConfigBuilder -> {
	};

	protected Duration timeout = Duration.ofMinutes(5);

	protected Function<ExecutionContext, @Nullable ClientCallContext> callContextFactory = context -> null;

	protected boolean messageReplyAsArtifact;

	/**
	 * Create a builder for the remote agent of the given agent card.
	 */
	public A2ANativeRemoteAgentBuilder(AgentCard agentCard) {
		Assert.notNull(agentCard, "agentCard must not be null");
		this.agentCard = agentCard;
	}

	/**
	 * Customize the builder of the A2A clients, which uses the JSON-RPC transport by
	 * default, replacing any previous customizer.
	 */
	public A2ANativeRemoteAgentBuilder configureClient(Consumer<ClientBuilder> clientBuilderCustomizer) {
		Assert.notNull(clientBuilderCustomizer, "clientBuilderCustomizer must not be null");
		this.clientBuilderCustomizer = clientBuilderCustomizer;
		return self();
	}

	/**
	 * Customize the configuration of the A2A clients, replacing any previous customizer.
	 * Its streaming flag is overridden, since a streaming and a non-streaming client are
	 * built, used depending on whether the model is asked to stream its responses.
	 */
	public A2ANativeRemoteAgentBuilder configureClientConfig(
			Consumer<ClientConfig.Builder> clientConfigBuilderCustomizer) {
		Assert.notNull(clientConfigBuilderCustomizer, "clientConfigBuilderCustomizer must not be null");
		this.clientConfigBuilderCustomizer = clientConfigBuilderCustomizer;
		return self();
	}

	/**
	 * Set how long to wait for the remote agent to end its task, 5 minutes by default.
	 */
	public A2ANativeRemoteAgentBuilder timeout(Duration timeout) {
		Assert.notNull(timeout, "timeout must not be null");
		this.timeout = timeout;
		return self();
	}

	/**
	 * Set how the {@link ClientCallContext} of a call to the remote agent is created from
	 * the current {@link ExecutionContext}, with no call context by default.
	 */
	public A2ANativeRemoteAgentBuilder callContext(
			Function<ExecutionContext, @Nullable ClientCallContext> callContextFactory) {
		Assert.notNull(callContextFactory, "callContextFactory must not be null");
		this.callContextFactory = callContextFactory;
		return self();
	}

	/**
	 * Set whether a remote agent answering with a message, or completing a task with only
	 * a status message and no artifacts, yields a single artifact holding the parts and
	 * metadata of that message, with the message id as its artifact id, instead of no
	 * artifacts. Off by default.
	 */
	public A2ANativeRemoteAgentBuilder messageReplyAsArtifact(boolean messageReplyAsArtifact) {
		this.messageReplyAsArtifact = messageReplyAsArtifact;
		return self();
	}

	@Override
	protected @Nullable String getName() {
		return this.agentCard.name();
	}

	@Override
	protected @Nullable String getDescription() {
		return this.agentCard.description();
	}

	/**
	 * Build the agent, with its A2A clients.
	 * @throws IllegalStateException if the A2A clients cannot be built
	 */
	public A2ANativeRemoteAgent build() {
		try {
			ClientBuilder clientBuilder = Client.builder(this.agentCard)
				// By default, add JSONRPC
				.withTransport(JSONRPCTransport.class, new JSONRPCTransportConfigBuilder());
			this.clientBuilderCustomizer.accept(clientBuilder);

			Builder clientConfigBuilder = new Builder();
			this.clientConfigBuilderCustomizer.accept(clientConfigBuilder);

			Client streamingClient = clientBuilder.clientConfig(clientConfigBuilder.setStreaming(true).build()).build();
			Client nonStreamingClient = clientBuilder.clientConfig(clientConfigBuilder.setStreaming(false).build())
				.build();
			return new A2ANativeRemoteAgent(this, streamingClient, nonStreamingClient);
		}
		catch (A2AClientException ex) {
			throw new IllegalStateException("Could not build the A2A clients for " + this.agentCard.name(), ex);
		}
	}

}
