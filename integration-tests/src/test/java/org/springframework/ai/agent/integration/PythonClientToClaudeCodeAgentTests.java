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

import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.a2a.server.AgentExecutorAdapter;
import org.springframework.ai.agent.a2a.server.ConvertingAgent;
import org.springframework.ai.agent.a2a.test.claude.ClaudeCodeAgent;
import org.springframework.ai.agent.a2a.test.python.PythonA2A;
import org.springframework.ai.agent.a2a.test.python.PythonA2AClient;
import org.springframework.ai.agent.a2a.test.server.A2AJsonRpcTestServer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A Python A2A client, running in a container, talks to a {@link ClaudeCodeAgent} served
 * as an A2A server. The answers are those of a real Claude, which costs tokens, so the
 * prompts are short and the assertions only check simple facts. The tests are skipped
 * without Docker or without the {@code claude} CLI.
 *
 * @author Ilayaperumal Gopinathan
 * @see PythonClientToSpringServerTests
 */
class PythonClientToClaudeCodeAgentTests {

	private static PythonA2AClient client;

	@BeforeAll
	static void startPythonClient() {
		Assumptions.assumeTrue(PythonA2A.isDockerAvailable(), "Docker is not available");
		Assumptions.assumeTrue(ClaudeCodeAgent.isInstalled(), "The claude CLI is not installed");
		client = new PythonA2AClient();
	}

	@AfterAll
	static void stopPythonClient() {
		if (client != null) {
			client.close();
		}
	}

	@Test
	void pythonClientGetsAReply() throws Exception {
		assertThat(ask("Reply with the single word OK. Do not use any tool.")).singleElement().asString().isNotBlank();
	}

	@Test
	void pythonClientGetsTheAnswerToAQuestion() throws Exception {
		assertThat(ask("What is 2 + 2? Answer with just the number.")).singleElement().asString().contains("4");
	}

	@Test
	void claudeRemembersTheSessionAcrossTwoMessages() throws Exception {
		List<String> answers = ask("Remember the number 42. Reply with OK.",
				"What number did I ask you to remember? Answer with just the number.");

		assertThat(answers).hasSize(2);
		assertThat(answers.get(1)).contains("42");
	}

	/**
	 * Send the prompts, as the messages of one session, from a Python client to a real
	 * Claude and return the answers it printed.
	 */
	private static List<String> ask(String... prompts) throws Exception {
		var served = ConvertingAgent.builder(ClaudeCodeAgent.builder().build()).build();
		try (A2AJsonRpcTestServer server = new A2AJsonRpcTestServer(new AgentExecutorAdapter(served),
				"host.docker.internal")) {
			String[] scenario = new String[prompts.length + 1];
			scenario[0] = "ask";
			System.arraycopy(prompts, 0, scenario, 1, prompts.length);
			return client.run(server, scenario).answers();
		}
	}

}
