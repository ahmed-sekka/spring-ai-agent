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

import java.nio.file.Path;

import io.spring.streamsource.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.agent.AgentRun;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunEvent.RunInterruptedEvent;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.CheckpointStore;
import org.springframework.ai.agent.checkpoint.FileCheckpointStore;
import org.springframework.ai.agent.checkpoint.InMemoryCheckpointStore;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.test.ScriptedChatModel;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Human in the loop: the model drafts a poem, then an interrupt node pauses the run and
 * asks a human to approve it. The run is resumed later with the answer, possibly by
 * another instance of the application.
 * <p>
 * The {@link CheckpointFeature} persists the progress, here in files with a
 * {@link FileCheckpointStore}, so the nodes executed before the interruption, like the
 * model call writing the draft, are not executed again. The answer is typed: it becomes
 * the output of the interrupt node.
 * <p>
 * With a {@link Agent#result(Object) synchronous run}, the interruption is thrown as an
 * {@link InteractionRequiredException}. With an {@link Agent#run(Object) asynchronous
 * run}, it is the last event of the run, which ends normally.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
class HumanInTheLoopTests {

	@TempDir
	Path checkpoints;

	private final ScriptedChatModel chatModel = new ScriptedChatModel().reply("Petals wake, spring is here");

	@Test
	void approveADraftAfterARestart() {
		CheckpointStore checkpointStore = new FileCheckpointStore(this.checkpoints.toFile());

		InteractionRequiredException e = assertThatExceptionOfType(InteractionRequiredException.class)
			.isThrownBy(() -> publisher(checkpointStore).result("spring").output())
			.actual();
		// Ask a human: the payload is the question
		assertThat(e.getPayload()).isEqualTo("Publish 'Petals wake, spring is here'?");

		// ... and resume with the answer, with an agent built again like after a restart
		Approval approval = publisher(checkpointStore).resumeResult(e.getRunId(), new Approval(true, "Lovely"))
			.output();
		assertThat(approval).isEqualTo(new Approval(true, "Lovely"));
		// The draft was not written again
		assertThat(this.chatModel.getPrompts()).hasSize(1);
	}

	@Test
	void approveADraftInAnAsynchronousRun() throws Exception {
		CheckpointStore checkpointStore = new InMemoryCheckpointStore();

		AgentEvent last = null;
		try (AgentRun<Approval> run = publisher(checkpointStore).run("spring")) {
			Source<AgentEvent> events = run.events();
			while (events.receiveNext()) {
				last = events.next();
			}
		}
		// Ask a human: the payload of the last event is the question
		assertThat(last).isInstanceOf(RunInterruptedEvent.class);
		RunInterruptedEvent interruption = (RunInterruptedEvent) last;
		assertThat(interruption.payload()).isEqualTo("Publish 'Petals wake, spring is here'?");

		// ... and resume with the answer, as a new asynchronous run, even after a restart
		try (AgentRun<Approval> resumed = publisher(checkpointStore).resumeRun(interruption.runId(),
				new Approval(true, "Lovely"))) {
			assertThat(resumed.output()).isEqualTo(new Approval(true, "Lovely"));
		}
		assertThat(this.chatModel.getPrompts()).hasSize(1);
	}

	/**
	 * Build the graph and the agent, as an application does on each start: the model
	 * drafts a poem, then a human approves it.
	 */
	private Agent<String, Approval> publisher(CheckpointStore checkpointStore) {
		Node<String, AssistantMessage> draft = AgentNodes.callModel("draft");
		Node<String, Approval> approve = AgentNodes.interrupt("approve", String.class, Approval.class,
				text -> "Publish '%s'?".formatted(text));
		Graph<String, Approval> graph = Graph.sequence()
			.inputType(String.class)
			.transform(topic -> "Write a short poem about " + topic)
			.then(draft)
			.transform(AssistantMessage::getText)
			.then(approve)
			.build();
		return ModelGraphAgent.builder(graph, this.chatModel).enable(new CheckpointFeature(checkpointStore)).build();
	}

	record Approval(boolean approved, String comment) {
	}

}
