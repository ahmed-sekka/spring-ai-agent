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

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import org.assertj.core.api.AbstractAssert;
import org.assertj.core.api.Assertions;
import org.assertj.core.api.ListAssert;
import org.assertj.core.api.ObjectAssert;

import org.springframework.ai.agent.AgentRunResult;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.Usage;

/**
 * AssertJ assertions for {@link AgentRunResult}.
 *
 * @param <O> the agent output type
 */
public class AgentRunResultAssert<O> extends AbstractAssert<AgentRunResultAssert<O>, AgentRunResult<O>> {

	protected AgentRunResultAssert(AgentRunResult<O> actual) {
		super(actual, AgentRunResultAssert.class);
	}

	public static <O> AgentRunResultAssert<O> assertThat(AgentRunResult<O> actual) {
		return new AgentRunResultAssert<>(actual);
	}

	// ---- run id

	public AgentRunResultAssert<O> hasRunId(RunIdentification expected) {
		isNotNull();
		if (!Objects.equals(this.actual.runId(), expected)) {
			failWithActualExpectedAndMessage(this.actual.runId(), expected, "Expected run id to be <%s> but was <%s>",
					expected, this.actual.runId());
		}
		return this;
	}

	// ---- output

	public AgentRunResultAssert<O> hasOutput(O expected) {
		isNotNull();
		Assertions.assertThat(this.actual.output()).as("output").isEqualTo(expected);
		return this;
	}

	public AgentRunResultAssert<O> hasOutputSatisfying(Consumer<? super O> requirements) {
		isNotNull();
		Assertions.assertThat(this.actual.output()).as("output").satisfies(requirements);
		return this;
	}

	public ObjectAssert<O> hasOutputThat() {
		isNotNull();
		return Assertions.assertThat(this.actual.output()).as("output");
	}

	// ---- messages

	public AgentRunResultAssert<O> hasMessages(Message... expected) {
		isNotNull();
		Assertions.assertThat(this.actual.messages()).as("messages").containsExactly(expected);
		return this;
	}

	public AgentRunResultAssert<O> hasMessageCount(int expected) {
		isNotNull();
		Assertions.assertThat(this.actual.messages()).as("messages").hasSize(expected);
		return this;
	}

	public AgentRunResultAssert<O> hasNoMessages() {
		isNotNull();
		Assertions.assertThat(this.actual.messages()).as("messages").isEmpty();
		return this;
	}

	public AgentRunResultAssert<O> hasMessageTexts(String... expected) {
		isNotNull();
		Assertions.assertThat(this.actual.messages())
			.as("message texts")
			.extracting(Message::getText)
			.containsExactly(expected);
		return this;
	}

	public AgentRunResultAssert<O> hasMessageTypes(MessageType... expected) {
		isNotNull();
		Assertions.assertThat(this.actual.messages())
			.as("message types")
			.extracting(Message::getMessageType)
			.containsExactly(expected);
		return this;
	}

	public AgentRunResultAssert<O> hasMessagesSatisfying(Consumer<? super List<? extends Message>> requirements) {
		isNotNull();
		Assertions.assertThat(this.actual.messages()).as("messages").satisfies(requirements);
		return this;
	}

	public ListAssert<Message> hasMessagesThat() {
		isNotNull();
		return Assertions.assertThat(this.actual.messages()).as("messages");
	}

	// ---- usage

	public AgentRunResultAssert<O> hasUsage(Usage expected) {
		isNotNull();
		Assertions.assertThat(this.actual.usage()).as("usage").isEqualTo(expected);
		return this;
	}

	public ObjectAssert<Usage> hasUsageThat() {
		isNotNull();
		return Assertions.assertThat(this.actual.usage()).as("usage");
	}

}
