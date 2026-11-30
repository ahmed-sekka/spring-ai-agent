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

import org.a2aproject.sdk.client.transport.spi.ClientTransportProvider;
import org.a2aproject.sdk.spec.A2AClientException;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;

/**
 * {@link ClientTransportProvider} for the in-process {@link InProcessClientTransport}.
 *
 * @author Eric Bottard
 */
public class InProcessClientTransportProvider
		implements ClientTransportProvider<InProcessClientTransport, InProcessClientTransportConfig> {

	/**
	 * The transport protocol of the in-process transport, to declare in the interfaces of
	 * the agent card.
	 */
	public static final String PROTOCOL = "INPROCESS";

	@Override
	public InProcessClientTransport create(InProcessClientTransportConfig config, AgentCard agentCard,
			AgentInterface agentInterface) throws A2AClientException {
		if (config == null) {
			throw new A2AClientException("InProcessClientTransportConfig is required");
		}
		return new InProcessClientTransport(config, agentCard);
	}

	@Override
	public String getTransportProtocol() {
		return PROTOCOL;
	}

	@Override
	public Class<InProcessClientTransport> getTransportProtocolClass() {
		return InProcessClientTransport.class;
	}

}
