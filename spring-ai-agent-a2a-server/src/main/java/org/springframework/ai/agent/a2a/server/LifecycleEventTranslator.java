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

package org.springframework.ai.agent.a2a.server;

import java.util.List;

import org.a2aproject.sdk.server.tasks.AgentEmitter;
import org.a2aproject.sdk.spec.Artifact;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Message.Role;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.TextPart;

import org.springframework.ai.agent.AgentEvent;
import org.springframework.ai.agent.AgentLifecycleEvent.AgentStartedEvent;
import org.springframework.ai.agent.RunEvent.RunCompletedEvent;
import org.springframework.ai.agent.RunEvent.RunFailedEvent;
import org.springframework.ai.agent.RunEvent.RunInterruptedEvent;

/**
 * The {@link EventTranslator} for the lifecycle events of a run: a started run starts
 * work, a completed run adds its artifacts and completes the task, an interrupted run
 * requires input, and a failed run fails the task. Other events are ignored.
 *
 * @author Eric Bottard
 * @author Ilayaperumal Gopinathan
 */
public class LifecycleEventTranslator implements EventTranslator {

	@Override
	public void accept(AgentEvent e, AgentEmitter emitter) {
		if (e instanceof RunCompletedEvent ev) {
			((List<Artifact>) ev.output())
				.forEach(a -> emitter.addArtifact(a.parts(), a.artifactId(), a.name(), a.metadata()));
			emitter.complete();
		}
		else if (e instanceof RunInterruptedEvent rie) {
			emitter.requiresInput(Message.builder().role(Role.ROLE_AGENT).parts((List<Part<?>>) rie.payload()).build());
		}
		else if (e instanceof RunFailedEvent rfe) {
			emitter.fail();
		}
		else if (e instanceof AgentStartedEvent) {
			emitter.startWork(Message.builder().role(Role.ROLE_AGENT).parts(new TextPart("AgentStartedEvent")).build());
		}

	}

}
