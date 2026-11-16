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

package org.springframework.ai.agent.integration

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.ai.agent.Agent
import org.springframework.ai.agent.ScriptedChatModel
import org.springframework.ai.agent.WeatherTools
import org.springframework.ai.agent.graph.builtins.AgentGraphs
import org.springframework.ai.agent.graph.graphAgent
import org.springframework.ai.agent.graph.modelGraphAgent
import org.springframework.ai.chat.messages.UserMessage

/**
 * Agents built with the `graphAgent { }` and `modelGraphAgent { }` Kotlin DSLs, without
 * any builder: nodes typed by the context of the agent, chained, conditional and
 * transforming edges, a cycle, a subgraph and a subagent. The chat model is a [ScriptedChatModel], so the tests
 * run offline.
 *
 * @author Sebastien Deleuze
 */
class GraphDslKotlinTests {

	/**
	 * A graph branching on its input, whose nodes are plain Kotlin functions.
	 */
	@Test
	fun branchingGraphAgent() {
		val agent: Agent<String, Int> = graphAgent {
			val trim = node<String, String>("trim") { it.trim() }
			val length = node<String, Int>("length") { it.length }
			edge(start, trim) { it.isNotBlank() }
			transformingEdge(start, end) { -1 }
			trim then length then end
		}

		assertThat(agent.result("  hello  ").output()).isEqualTo(5)
		assertThat(agent.result("   ").output()).isEqualTo(-1)
	}

	/**
	 * A tool call loop, the equivalent of `AgentGraphs.toolCallLoop()`, whose cycle
	 * executes the tool calls requested by the model until it answers without any.
	 */
	@Test
	fun toolCallLoopGraphAgent() {
		val chatModel = ScriptedChatModel()
			.replyWithToolCall("getWeather", """{"city":"Paris"}""")
			.replyWithToolCall("getWeather", """{"city":"Lyon"}""")
			.reply("Sunny in Paris and Lyon")
		val weatherTools = WeatherTools()

		val agent: Agent<String, String> = modelGraphAgent(chatModel) {
			tools(weatherTools)
			val callModel = callModel("callModel")
			val executeToolCalls = executeToolCalls("executeToolCalls")
			val sendToolResults = sendToolResults("sendToolResults")
			start then callModel
			transformingEdge(callModel, executeToolCalls, condition = { it.hasToolCalls() }) { it.toolCalls }
			transformingEdge(callModel, end) { it.text.orEmpty() }
			executeToolCalls then sendToolResults
			transformingEdge(sendToolResults, executeToolCalls, condition = { it.hasToolCalls() }) { it.toolCalls }
			transformingEdge(sendToolResults, end) { it.text.orEmpty() }
		}

		assertThat(agent.result("Weather in Paris and Lyon?").output()).isEqualTo("Sunny in Paris and Lyon")
		assertThat(weatherTools.invocations).hasValue(2)
	}

	/**
	 * A graph whose custom node drives the model and the tools by hand, through the high
	 * level operations of [org.springframework.ai.agent.ModelExecutionContext], and
	 * whose plain node post-processes the answer.
	 */
	@Test
	fun customModelNodeGraphAgent() {
		val chatModel = ScriptedChatModel().replyWithToolCall("getWeather", """{"city":"Paris"}""")
			.reply("Sunny in Paris")
		val weatherTools = WeatherTools()

		val agent: Agent<String, String> = modelGraphAgent(chatModel) {
			tools(weatherTools)
			val ask = node<String, String>("ask") { question, ctx ->
				var reply = ctx.call(UserMessage(question))
				if (reply.hasToolCalls()) {
					reply = ctx.call(ctx.executeToolCalls(reply.toolCalls))
				}
				requireNotNull(reply.text)
			}
			val shout = node<String, String>("shout") { "${it.uppercase()}!" }
			start then ask then shout then end
		}

		assertThat(agent.result("Weather in Paris?").output()).isEqualTo("SUNNY IN PARIS!")
		assertThat(weatherTools.invocations).hasValue(1)
	}

	/**
	 * An orchestrator without model running a researcher as a subagent, whose graph
	 * walks the built-in tool call loop as a subgraph, then post-processing its answer.
	 */
	@Test
	fun subAgentAndSubgraph() {
		val chatModel = ScriptedChatModel().replyWithToolCall("getWeather", """{"city":"Paris"}""")
			.reply("Sunny in Paris")
		val weatherTools = WeatherTools()

		val researcher: Agent<String, String> = modelGraphAgent(chatModel) {
			name("researcher")
			tools(weatherTools)
			start then subgraph("toolCallLoop", AgentGraphs.toolCallLoop()) then end
		}
		val orchestrator: Agent<String, String> = graphAgent {
			val research = subAgent("research", researcher)
			val report = node<String, String>("report") { "Report: $it" }
			start then research then report then end
		}

		assertThat(orchestrator.result("Weather in Paris?").output()).isEqualTo("Report: Sunny in Paris")
		assertThat(weatherTools.invocations).hasValue(1)
	}

}
