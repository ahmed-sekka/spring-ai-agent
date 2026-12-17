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
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import org.a2aproject.sdk.server.requesthandlers.RequestHandler;
import org.a2aproject.sdk.spec.AgentCapabilities;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.AgentInterface;
import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.a2a.server.grpc.A2AGrpcService;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.GenericApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link GrpcAutoConfiguration}.
 *
 * @author Ilayaperumal Gopinathan
 */
class GrpcAutoConfigurationTests {

	private static final String PREFIX = A2AGrpcService.class.getName() + "#";

	private static final RequestHandler HANDLER = RequestHandlerUtils
		.createRequestHandler((context, emitter) -> emitter.sendMessage("Echo"), Executors.newCachedThreadPool());

	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
		.withConfiguration(AutoConfigurations.of(GrpcAutoConfiguration.class))
		.withUserConfiguration(ExecutorConfiguration.class);

	@Test
	void aGrpcInterfaceRegistersAnA2AGrpcService() {
		this.contextRunner.withInitializer(registerCards(card("agent", new AgentInterface("GRPC", "localhost:9090"))))
			.run(context -> assertThat(context.getBeansOfType(A2AGrpcService.class)).hasSize(1));
	}

	@Test
	void eachGrpcInterfaceOfEachAgentCardRegistersAService() {
		this.contextRunner
			.withInitializer(registerCards(card("hello", new AgentInterface("GRPC", "localhost:9090")),
					card("bonjour", new AgentInterface("GRPC", "localhost:9091"),
							new AgentInterface("GRPC", "localhost:9092"))))
			.run(context -> assertThat(context.getBeansOfType(A2AGrpcService.class))
				.containsOnlyKeys(PREFIX + "hello-0", PREFIX + "bonjour-0", PREFIX + "bonjour-1"));
	}

	@Test
	void theRegisteredServiceIsTheA2AService() {
		this.contextRunner.withInitializer(registerCards(card("agent", new AgentInterface("GRPC", "localhost:9090"))))
			.run(context -> assertThat(
					context.getBean(A2AGrpcService.class).bindService().getServiceDescriptor().getName())
				.endsWith("A2AService"));
	}

	@Test
	void theIndexIsThePositionOfTheInterfaceInTheCard() {
		this.contextRunner
			.withInitializer(registerCards(card("agent", new AgentInterface("JSONRPC", "http://localhost:8080/"),
					new AgentInterface("GRPC", "localhost:9090"))))
			.run(context -> assertThat(context.getBeansOfType(A2AGrpcService.class))
				.containsOnlyKeys(PREFIX + "agent-1"));
	}

	@Test
	void twoAgentCardsWithTheSameNameFail() {
		this.contextRunner
			.withInitializer(registerCards(card("agent", new AgentInterface("GRPC", "localhost:9090")),
					card("agent", new AgentInterface("GRPC", "localhost:9091"))))
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.hasStackTraceContaining("Invalid bean definition with name '" + PREFIX + "agent-0'"));
	}

	@Test
	void aUserBeanNamedLikeTheCardAndInterfaceDoesNotCollide() {
		this.contextRunner.withBean("agent-0", String.class, () -> "mine")
			.withInitializer(registerCards(card("agent", new AgentInterface("GRPC", "localhost:9090"))))
			.run(context -> {
				assertThat(context).hasNotFailed();
				assertThat(context.getBeansOfType(A2AGrpcService.class)).hasSize(1);
				assertThat(context.getBean("agent-0")).isEqualTo("mine");
			});
	}

	@Test
	void noGrpcInterfaceRegistersNoService() {
		this.contextRunner
			.withInitializer(registerCards(card("agent", new AgentInterface("JSONRPC", "http://localhost:8080/"))))
			.run(context -> assertThat(context.getBeansOfType(A2AGrpcService.class)).isEmpty());
	}

	@Test
	void aGrpcInterfaceOfAnotherVersionRegistersNoService() {
		this.contextRunner
			.withInitializer(registerCards(card("agent", new AgentInterface("GRPC", "localhost:1", null, "0.3"))))
			.run(context -> assertThat(context.getBeansOfType(A2AGrpcService.class)).isEmpty());
	}

	private static ApplicationContextInitializer<ConfigurableApplicationContext> registerCards(AgentCard... cards) {
		return context -> {
			for (int i = 0; i < cards.length; i++) {
				AgentCard card = cards[i];
				((GenericApplicationContext) context).registerBean("agent" + i, AdvertisedAgent.class,
						() -> new AdvertisedAgent(card, HANDLER));
			}
		};
	}

	private static AgentCard card(String name, AgentInterface... interfaces) {
		return AgentCard.builder()
			.name(name)
			.description("Agent under test")
			.version("1.0")
			.capabilities(AgentCapabilities.builder().streaming(true).build())
			.defaultInputModes(List.of("text"))
			.defaultOutputModes(List.of("text"))
			.skills(List.of())
			.supportedInterfaces(List.of(interfaces))
			.build();
	}

	@Configuration(proxyBeanMethods = false)
	static class ExecutorConfiguration {

		@Bean
		Executor executor() {
			return Executors.newCachedThreadPool();
		}

	}

}
