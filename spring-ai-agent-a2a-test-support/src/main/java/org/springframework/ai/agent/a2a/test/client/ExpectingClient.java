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

package org.springframework.ai.agent.a2a.test.client;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.a2aproject.sdk.client.Client;
import org.a2aproject.sdk.client.ClientEvent;
import org.a2aproject.sdk.client.MessageEvent;
import org.a2aproject.sdk.client.TaskEvent;
import org.a2aproject.sdk.client.TaskUpdateEvent;
import org.a2aproject.sdk.spec.AgentCard;
import org.a2aproject.sdk.spec.Message;
import org.a2aproject.sdk.spec.Message.Role;
import org.a2aproject.sdk.spec.Part;
import org.a2aproject.sdk.spec.Task;
import org.a2aproject.sdk.spec.TaskArtifactUpdateEvent;
import org.a2aproject.sdk.spec.TaskStatusUpdateEvent;
import org.a2aproject.sdk.spec.TextPart;
import org.assertj.core.api.Assertions;
import org.jspecify.annotations.Nullable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A wrapper of an A2A {@link Client} that applies pre-recorded assertions, in order, to
 * the events it receives, and follows the task until a message is received, the task
 * reaches a final or interrupted state, or a timeout of 5 seconds occurs.
 * <p>
 * Create one instance per span of interactions with a task, up to the point where control
 * returns to the caller. To test a resumption, create a second instance with the task id
 * of the first. An instance tries to satisfy all its assertions once
 * {@link #whenWeSend(String)} is called.
 *
 * @author Eric Bottard
 * @author Ilayaperumal Gopinathan
 */
public class ExpectingClient implements AutoCloseable {

	private final Client client;

	private final CompletableFuture<Void> error = new CompletableFuture<>();

	private final BiConsumer<ClientEvent, AgentCard> consumer = new AssertingConsumer();

	private final List<EventAssertion<?>> assertionsInOrder = new ArrayList<>();

	private final AtomicInteger received = new AtomicInteger(0);

	private @Nullable String taskId;

	private @Nullable String sentMessageId;

	/**
	 * Create an instance sending messages with the given client for the given task, if
	 * any, typically to resume it.
	 */
	public ExpectingClient(Client client, @Nullable String taskId) {
		this.client = client;
		this.taskId = taskId;
	}

	/**
	 * Create an instance sending messages with the given client for a new task.
	 */
	public ExpectingClient(Client client) {
		this(client, null);
	}

	/**
	 * Send a user message with the given parts, and wait for the expectations to be
	 * satisfied.
	 * @throws AssertionError if an expectation is not satisfied
	 */
	public void whenWeSend(List<Part<?>> parts) {
		Message message = Message.builder().role(Role.ROLE_USER).parts(parts).taskId(this.taskId).build();
		this.sentMessageId = message.messageId();
		this.client.sendMessage(message, List.of(this.consumer), null);
		try {
			this.error.get(5, TimeUnit.SECONDS);
			Assertions.assertThat(this.received.get())
				.describedAs("Some of the expectations have not been covered")
				.isEqualTo(this.assertionsInOrder.size());
		}
		catch (InterruptedException | TimeoutException e) {
			throw new RuntimeException(e);
		}
		catch (ExecutionException e) {
			if (e.getCause() instanceof AssertionError ae) {
				throw ae;
			}
			else {
				throw new RuntimeException(e);
			}
		}
	}

	/**
	 * Variant of {@link #whenWeSend(List)} sending a single {@link TextPart}.
	 */
	public void whenWeSend(String text) {
		this.whenWeSend(List.of(new TextPart(text)));
	}

	/**
	 * Expect the next event to be a {@link MessageEvent} satisfying the given assertions.
	 */
	public ExpectingClient expectToReceiveMessageEvent(Consumer<MessageEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(MessageEvent.class, expectation, false));
		return this;
	}

	/**
	 * Expect the next event to be a {@link TaskEvent} satisfying the given assertions.
	 */
	public ExpectingClient expectToReceiveTaskEvent(Consumer<TaskEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(TaskEvent.class, expectation, false));
		return this;
	}

	/**
	 * Expect the next event to be a {@link TaskUpdateEvent} satisfying the given
	 * assertions.
	 */
	public ExpectingClient expectToReceiveTaskUpdateEvent(Consumer<TaskUpdateEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(TaskUpdateEvent.class, expectation, false));
		return this;
	}

	/**
	 * Expect the next event to be a {@link TaskUpdateEvent} of the status of the task,
	 * satisfying the given assertions.
	 */
	public ExpectingClient expectToReceiveTaskStatusUpdateEvent(
			BiConsumer<TaskUpdateEvent, TaskStatusUpdateEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(TaskUpdateEvent.class, taskUpdateEvent -> {
			Assertions.assertThat(taskUpdateEvent.getUpdateEvent()).isInstanceOf(TaskStatusUpdateEvent.class);
			expectation.accept(taskUpdateEvent, (TaskStatusUpdateEvent) taskUpdateEvent.getUpdateEvent());
		}, false));
		return this;
	}

	/**
	 * Expect the next event to be a {@link TaskUpdateEvent} of an artifact of the task,
	 * satisfying the given assertions.
	 */
	public ExpectingClient expectToReceiveTaskArtifactUpdateEvent(
			BiConsumer<TaskUpdateEvent, TaskArtifactUpdateEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(TaskUpdateEvent.class, taskUpdateEvent -> {
			Assertions.assertThat(taskUpdateEvent.getUpdateEvent()).isInstanceOf(TaskArtifactUpdateEvent.class);
			expectation.accept(taskUpdateEvent, (TaskArtifactUpdateEvent) taskUpdateEvent.getUpdateEvent());
		}, false));
		return this;
	}

	/**
	 * Expect a {@link MessageEvent} satisfying the given assertions, skipping the events
	 * that don't.
	 */
	public ExpectingClient expectToEventuallyReceiveMessageEvent(Consumer<MessageEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(MessageEvent.class, expectation, true));
		return this;
	}

	/**
	 * Expect a {@link TaskEvent} satisfying the given assertions, skipping the events
	 * that don't.
	 */
	public ExpectingClient expectToEventuallyReceiveTaskEvent(Consumer<TaskEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(TaskEvent.class, expectation, true));
		return this;
	}

	/**
	 * Expect a {@link TaskUpdateEvent} satisfying the given assertions, skipping the
	 * events that don't.
	 */
	public ExpectingClient expectToEventuallyReceiveTaskUpdateEvent(Consumer<TaskUpdateEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(TaskUpdateEvent.class, expectation, true));
		return this;
	}

	/**
	 * Expect a {@link TaskUpdateEvent} of the status of the task satisfying the given
	 * assertions, skipping the events that don't.
	 */
	public ExpectingClient expectToEventuallyReceiveTaskStatusUpdateEvent(
			BiConsumer<TaskUpdateEvent, TaskStatusUpdateEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(TaskUpdateEvent.class, taskUpdateEvent -> {
			Assertions.assertThat(taskUpdateEvent.getUpdateEvent()).isInstanceOf(TaskStatusUpdateEvent.class);
			expectation.accept(taskUpdateEvent, (TaskStatusUpdateEvent) taskUpdateEvent.getUpdateEvent());
		}, true));
		return this;
	}

	/**
	 * Expect a {@link TaskUpdateEvent} of an artifact of the task satisfying the given
	 * assertions, skipping the events that don't.
	 */
	public ExpectingClient expectToEventuallyReceiveTaskArtifactUpdateEvent(
			BiConsumer<TaskUpdateEvent, TaskArtifactUpdateEvent> expectation) {
		this.assertionsInOrder.add(new EventAssertion<>(TaskUpdateEvent.class, taskUpdateEvent -> {
			Assertions.assertThat(taskUpdateEvent.getUpdateEvent()).isInstanceOf(TaskArtifactUpdateEvent.class);
			expectation.accept(taskUpdateEvent, (TaskArtifactUpdateEvent) taskUpdateEvent.getUpdateEvent());
		}, true));
		return this;
	}

	@Override
	public void close() throws Exception {
		this.client.close();
	}

	/**
	 * Return the id of the task, received or given on creation, if any.
	 */
	public @Nullable String getTaskId() {
		return this.taskId;
	}

	private static String pretty(ClientEvent e) {
		if (e instanceof MessageEvent messageEvent) {
			return messageEvent.getMessage().toString();
		}
		else if (e instanceof TaskEvent taskEvent) {
			return taskEvent.getTask().toString();
		}
		else if (e instanceof TaskUpdateEvent taskUpdateEvent) {
			return taskUpdateEvent.getTask().toString() + " " + taskUpdateEvent.getUpdateEvent().toString();
		}
		else {
			throw new IllegalStateException();
		}
	}

	private class AssertingConsumer implements BiConsumer<ClientEvent, AgentCard> {

		@Override
		public void accept(ClientEvent clientEvent, AgentCard agentCard) {
			if (received.get() >= ExpectingClient.this.assertionsInOrder.size()) {
				ExpectingClient.this.error.completeExceptionally(
						new AssertionError("Ran out of expectations when receiving event number %d: %s"
							.formatted(received.get() + 1, pretty(clientEvent))));
				return;
			}
			EventAssertion<?> assertion = ExpectingClient.this.assertionsInOrder.get(received.get());
			if (assertion.check(clientEvent)) {
				received.incrementAndGet();
			}

			if (clientEvent instanceof MessageEvent me) {
				ExpectingClient.this.error.complete(null);
			}
			else if (clientEvent instanceof TaskEvent te) {
				captureTaskId(te.getTask());
				if (te.getTask().status().state().isFinal()
						|| (te.getTask().status().state().isInterrupted() && !isSentMessageEcho(te.getTask()))) {
					ExpectingClient.this.error.complete(null);
				}
			}
			else if (clientEvent instanceof TaskUpdateEvent tue) {
				captureTaskId(tue.getTask());
				if (tue.getTask().status().state().isFinal() || tue.getTask().status().state().isInterrupted()) {
					ExpectingClient.this.error.complete(null);
				}
			}
			else {
				throw new AssertionError("Unsupported event");
			}
		}

		/**
		 * Whether the task is the one a stream begins with, as updated by the sent
		 * message but before the agent processed it: when resuming a task, its state is
		 * still the interrupted one that ended the previous interaction, without a status
		 * message since the sent message moved it to the history.
		 */
		private boolean isSentMessageEcho(Task task) {
			List<Message> history = task.history();
			return task.status().message() == null && history != null && !history.isEmpty()
					&& history.get(history.size() - 1).messageId().equals(ExpectingClient.this.sentMessageId);
		}

		private void captureTaskId(Task task) {
			assertThat(ExpectingClient.this.taskId == null || task.id().equals(ExpectingClient.this.taskId))
				.describedAs("An unexpected taskId was received")
				.isTrue();
			ExpectingClient.this.taskId = task.id();
		}

	}

	private class EventAssertion<T extends ClientEvent> {

		private final Class<T> clazz;

		private final Consumer<T> expectation;

		private final boolean lenient;

		EventAssertion(Class<T> clazz, Consumer<T> expectation, boolean lenient) {
			this.clazz = clazz;
			this.expectation = expectation;
			this.lenient = lenient;
		}

		public boolean check(ClientEvent e) {
			try {
				Assertions.assertThat(e)
					.describedAs("Received %s: %s".formatted(e.getClass().getSimpleName(), pretty(e)))
					.isInstanceOf(this.clazz);
				Assertions.assertThat(this.clazz.cast(e)).satisfies(this.expectation);
				return true;
			}
			catch (AssertionError err) {
				if (!this.lenient) {
					ExpectingClient.this.error.completeExceptionally(err);
				}
				return !this.lenient;
			}
		}

	}

}
