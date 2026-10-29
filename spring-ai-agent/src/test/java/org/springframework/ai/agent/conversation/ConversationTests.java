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

package org.springframework.ai.agent.conversation;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/**
 * @author Sebastien Deleuze
 */
class ConversationTests {

	private static final RunIdentification RUN_ID = new RunIdentification("s-1", "r-1");

	@Test
	void messagesAreAnImmutableSnapshot() {
		Conversation conversation = new Conversation(ExecutionPipeline.NONE, RUN_ID);
		conversation.appendMessages(List.of(new UserMessage("one")));
		List<Message> snapshot = conversation.getMessages();

		conversation.appendMessages(List.of(new UserMessage("two")));

		assertThat(snapshot).extracting(Message::getText).containsExactly("one");
		assertThat(conversation.getMessages()).extracting(Message::getText).containsExactly("one", "two");
		assertThatExceptionOfType(UnsupportedOperationException.class)
			.isThrownBy(() -> snapshot.add(new UserMessage("three")));
	}

	@Test
	void updateIsInterceptedOnce() {
		List<List<Message>> updates = new ArrayList<>();
		Conversation conversation = new Conversation(pipeline((jp, oldMessages, newMessages, runId) -> {
			updates.add(newMessages);
			return jp.proceed(oldMessages, newMessages, runId);
		}), RUN_ID);

		conversation.appendMessages(List.of(new UserMessage("one"), new UserMessage("two")));

		assertThat(updates).hasSize(1);
		assertThat(updates.get(0)).extracting(Message::getText).containsExactly("one", "two");
	}

	@Test
	void interceptorCanProceedSeveralTimes() {
		Conversation conversation = new Conversation(pipeline((jp, oldMessages, newMessages, runId) -> {
			jp.proceed(oldMessages, newMessages, runId);
			return jp.proceed(oldMessages, List.of(new UserMessage("compacted")), runId);
		}), RUN_ID);

		conversation.appendMessages(List.of(new UserMessage("one")));

		assertThat(conversation.getMessages()).extracting(Message::getText).containsExactly("compacted");
	}

	@Test
	void interceptorCanChangeTheResultAfterProceeding() {
		Conversation conversation = new Conversation(pipeline((jp, oldMessages, newMessages, runId) -> {
			List<Message> result = jp.proceed(oldMessages, newMessages, runId);
			return result.subList(result.size() - 1, result.size());
		}), RUN_ID);

		conversation.appendMessages(List.of(new UserMessage("one"), new UserMessage("two")));

		assertThat(conversation.getMessages()).extracting(Message::getText).containsExactly("two");
	}

	@Test
	void interceptorCanChangeTheNewMessagesInPlace() {
		Conversation conversation = new Conversation(pipeline((jp, oldMessages, newMessages, runId) -> {
			newMessages.removeIf(message -> "secret".equals(message.getText()));
			return jp.proceed(oldMessages, newMessages, runId);
		}), RUN_ID);

		conversation.appendMessages(List.of(new UserMessage("one"), new UserMessage("secret")));

		assertThat(conversation.getMessages()).extracting(Message::getText).containsExactly("one");
		assertThatExceptionOfType(UnsupportedOperationException.class)
			.isThrownBy(() -> conversation.getMessages().add(new UserMessage("two")));
	}

	@Test
	void concurrentUpdatesAreSerialized() throws Exception {
		AtomicInteger inProgress = new AtomicInteger();
		AtomicInteger overlaps = new AtomicInteger();
		Conversation conversation = new Conversation(pipeline((jp, oldMessages, newMessages, runId) -> {
			if (inProgress.incrementAndGet() > 1) {
				overlaps.incrementAndGet();
			}
			try {
				return jp.proceed(oldMessages, newMessages, runId);
			}
			finally {
				inProgress.decrementAndGet();
			}
		}), RUN_ID);
		int threads = 16;
		int perThread = 100;
		ExecutorService executor = Executors.newFixedThreadPool(threads);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<?>> futures = new ArrayList<>();
			for (int t = 0; t < threads; t++) {
				int thread = t;
				futures.add(executor.submit(() -> {
					start.await();
					for (int i = 0; i < perThread; i++) {
						conversation.appendMessages(List.of(new UserMessage(thread + "-" + i)));
					}
					return null;
				}));
			}
			start.countDown();
			for (Future<?> future : futures) {
				future.get(10, TimeUnit.SECONDS);
			}
		}
		finally {
			executor.shutdownNow();
		}

		assertThat(overlaps).hasValue(0);
		assertThat(conversation.getMessages()).hasSize(threads * perThread);
		assertThat(conversation.getMessages()).extracting(Message::getText)
			.filteredOn(text -> text.startsWith("3-"))
			.containsExactlyElementsOf(IntStream.range(0, perThread).mapToObj(i -> "3-" + i).toList());
	}

	@Test
	void updateFromAnInterceptorFails() {
		List<Conversation> holder = new ArrayList<>();
		Conversation conversation = new Conversation(pipeline((jp, oldMessages, newMessages, runId) -> {
			holder.get(0).appendMessages(List.of(new UserMessage("nested")));
			return jp.proceed(oldMessages, newMessages, runId);
		}), RUN_ID);
		holder.add(conversation);

		assertThatIllegalStateException().isThrownBy(() -> conversation.appendMessages(List.of(new UserMessage("one"))))
			.withMessage("The conversation of run %s can not be updated by one of its interceptors", RUN_ID);
		assertThat(conversation.getMessages()).isEmpty();
	}

	private static ExecutionPipeline pipeline(ConversationInterceptor interceptor) {
		return ExecutionPipeline.builder().installInterceptor(interceptor).build();
	}

}
