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

import java.util.List;
import java.util.concurrent.Executors;

import org.a2aproject.sdk.server.agentexecution.AgentExecutor;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.junit.jupiter.api.Test;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.function.RouterFunction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests for {@link AgentCardAutoConfiguration}.
 *
 * @author Ilayaperumal Gopinathan
 */
class AgentCardAutoConfigurationTests {

	private final AgentCardAutoConfiguration configuration = new AgentCardAutoConfiguration();

	@Test
	void aSingleCardIsServedAtTheWellKnownPath() throws Exception {
		MockMvc mvc = mvcFor(agent("weather"));

		mvc.perform(get("/.well-known/agent-card.json"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("weather"));
		mvc.perform(get("/weather/.well-known/agent-card.json")).andExpect(status().isNotFound());
	}

	@Test
	void eachOfSeveralCardsIsServedUnderTheNameOfItsAgent() throws Exception {
		MockMvc mvc = mvcFor(agent("weather"), agent("travel"));

		mvc.perform(get("/weather/.well-known/agent-card.json"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("weather"));
		mvc.perform(get("/travel/.well-known/agent-card.json"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("travel"));
		mvc.perform(get("/.well-known/agent-card.json")).andExpect(status().isNotFound());
	}

	@Test
	void theNameOfTheAgentIsEncodedInThePath() throws Exception {
		MockMvc mvc = mvcFor(agent("weather forecast"), agent("travel"));

		mvc.perform(get("/weather%20forecast/.well-known/agent-card.json"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("weather forecast"));
	}

	@Test
	void noAgentServesNoCard() throws Exception {
		mvcFor().perform(get("/.well-known/agent-card.json")).andExpect(status().isNotFound());
	}

	@Test
	void aNonWebApplicationGetsNoRoute() {
		new ApplicationContextRunner()
			.withConfiguration(AutoConfigurations.of(AgentCardAutoConfiguration.class, JSONRPCAutoConfiguration.class,
					HttpJsonAutoConfiguration.class))
			.withBean(AdvertisedAgent.class, () -> agent("weather"))
			.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(RouterFunction.class));
	}

	private MockMvc mvcFor(AdvertisedAgent... agents) {
		return MockMvcBuilders.routerFunctions(this.configuration.cardRouting(List.of(agents))).build();
	}

	private static AdvertisedAgent agent(String name) {
		AgentCard card = cardBuilder().name(name)
			.supportedInterfaces(List.of(new AgentInterface("JSONRPC", "http://localhost:8080/")))
			.build();
		AgentExecutor executor = (context, emitter) -> emitter.sendMessage("Echo");
		return new AdvertisedAgent(card,
				RequestHandlerUtils.createRequestHandler(executor, Executors.newCachedThreadPool()));
	}

	private static AgentCard.Builder cardBuilder() {
		return AgentCard.builder()
			.name("test-agent")
			.description("Agent under test")
			.version("1.0")
			.capabilities(AgentCapabilities.builder().streaming(true).build())
			.defaultInputModes(List.of("text"))
			.defaultOutputModes(List.of("text"))
			.skills(List.of());
	}

}
