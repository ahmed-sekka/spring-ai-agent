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

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Optional;

import org.a2aproject.sdk.spec.AgentCard;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.RouterFunctions.Builder;
import org.springframework.web.servlet.function.ServerResponse;
import org.springframework.web.util.UriUtils;

/**
 * Serves the agent card of the {@link AdvertisedAgent} beans, at
 * {@code /.well-known/agent-card.json} for a single agent and under {@code /{agentName}/}
 * for several.
 *
 * @author Eric Bottard
 * @author Ilayaperumal Gopinathan
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = Type.SERVLET)
@ConditionalOnClass(RouterFunction.class)
public class AgentCardAutoConfiguration {

	private static final String CARD_PATH = ".well-known/agent-card.json";

	/**
	 * Serve the card of a single agent at {@code /.well-known/agent-card.json}. With
	 * several agents, serve each card at
	 * {@code /{agentName}/.well-known/agent-card.json}.
	 */
	@Bean
	public RouterFunction<ServerResponse> cardRouting(Collection<AdvertisedAgent> agents) {
		if (agents.isEmpty()) {
			return request -> Optional.empty();
		}
		Builder routes = RouterFunctions.route();
		boolean single = agents.size() == 1;
		for (AdvertisedAgent agent : agents) {
			AgentCard card = agent.agentCard();
			String path = single ? CARD_PATH
					: UriUtils.encodePathSegment(card.name(), StandardCharsets.UTF_8) + "/" + CARD_PATH;
			routes.GET(path, req -> ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).body(card));
		}
		return routes.build();
	}

}
