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

package org.springframework.ai.streamsource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.micrometer.context.ContextRegistry;
import io.spring.streamsource.Source;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.publisher.TestPublisher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link SourceAdapter} and {@link PublisherSource}.
 *
 * @author Sebastien Deleuze
 */
class SourceAdapterTests {

	private static final String KEY = "test.key";

	private static final ThreadLocal<String> THREAD_LOCAL = new ThreadLocal<>();

	@AfterEach
	void cleanup() {
		ContextRegistry.getInstance().removeThreadLocalAccessor(KEY);
		THREAD_LOCAL.remove();
	}

	@Test
	void toSourceReceivesItems() throws IOException, InterruptedException {
		Source<String> source = SourceAdapter.toSource(Flux.just("a", "b", "c"), 2);
		assertThat(receiveAll(source)).containsExactly("a", "b", "c");
	}

	@Test
	void toSourceFailsWithError() {
		IOException exception = new IOException("boom");
		Source<String> source = SourceAdapter.toSource(Flux.error(exception));
		assertThatThrownBy(source::receiveNext).isSameAs(exception);
	}

	@Test
	void toSourceCapturesThreadLocals() throws IOException, InterruptedException {
		ContextRegistry.getInstance()
			.registerThreadLocalAccessor(KEY, THREAD_LOCAL::get, THREAD_LOCAL::set, THREAD_LOCAL::remove);
		THREAD_LOCAL.set("v");
		Source<String> source = SourceAdapter.toSource(Flux.deferContextual(ctx -> Flux.just(ctx.<String>get(KEY))));
		assertThat(receiveAll(source)).containsExactly("v");
	}

	@Test
	void receivesItemsAndCloses() throws IOException, InterruptedException {
		Source<String> source = SourceAdapter.toSource(Flux.just("a", "b", "c"));
		assertThat(receiveAll(source)).containsExactly("a", "b", "c");
	}

	@Test
	void checkedExceptionIsWrapped() {
		Exception exception = new Exception("boom");
		Source<String> source = SourceAdapter.toSource(Flux.error(exception));
		assertThatThrownBy(source::receiveNext).isExactlyInstanceOf(RuntimeException.class).hasCause(exception);
	}

	@Test
	void demandIsBoundedByCapacity() throws IOException, InterruptedException {
		AtomicInteger emitted = new AtomicInteger();
		Flux<Integer> flux = Flux.range(1, 100).doOnNext(i -> emitted.incrementAndGet());
		Source<Integer> source = SourceAdapter.toSource(flux, 10);
		assertThat(source.receiveNext()).isTrue();
		assertThat(source.next()).isEqualTo(1);
		// 10 requested up front, and 1 more for the item received
		assertThat(emitted).hasValue(11);
		assertThat(receiveAll(source)).hasSize(99);
	}

	@Test
	void subscribesOnFirstReceiveOnly() throws IOException, InterruptedException {
		AtomicBoolean subscribed = new AtomicBoolean();
		Source<String> source = SourceAdapter
			.toSource(Flux.just("a").doOnSubscribe(subscription -> subscribed.set(true)));
		assertThat(subscribed).isFalse();
		assertThat(source.receiveNext()).isTrue();
		assertThat(subscribed).isTrue();
		source.close();
	}

	@Test
	void closeWithoutReceivingNeverSubscribes() throws IOException, InterruptedException {
		AtomicBoolean subscribed = new AtomicBoolean();
		Source<String> source = SourceAdapter
			.toSource(Flux.just("a").doOnSubscribe(subscription -> subscribed.set(true)));
		source.close();
		assertThat(source.receiveNext()).isFalse();
		assertThat(subscribed).isFalse();
	}

	@Test
	void subscribeFailureClosesSource() {
		IllegalStateException exception = new IllegalStateException("boom");
		Source<String> source = SourceAdapter.toSource(subscriber -> {
			throw exception;
		});
		assertThatThrownBy(source::receiveNext).isSameAs(exception);
		assertThatThrownBy(source::receiveNext).as("should not hang").isSameAs(exception);
	}

	@Test
	void errorIsRethrownOnLaterReceives() {
		IOException exception = new IOException("boom");
		Source<String> source = SourceAdapter.toSource(Flux.error(exception));
		assertThatThrownBy(source::receiveNext).isSameAs(exception);
		assertThatThrownBy(source::receiveNext).isSameAs(exception);
	}

	@Test
	void closeCancelsSubscription() throws Exception {
		TestPublisher<String> publisher = TestPublisher.create();
		Source<String> source = SourceAdapter.toSource(publisher);
		CompletableFuture<Boolean> received = receiveAsync(source);
		awaitSubscribed(publisher);
		publisher.next("a");
		assertThat(received.get(5, TimeUnit.SECONDS)).isTrue();
		assertThat(source.next()).isEqualTo("a");
		source.close();
		publisher.assertCancelled();
	}

	@Test
	void bufferedItemsAreDiscardedOnClose() throws IOException, InterruptedException {
		Source<Integer> source = SourceAdapter.toSource(Flux.range(1, 10), 10);
		assertThat(source.receiveNext()).isTrue();
		assertThat(source.next()).isEqualTo(1);
		source.close();
		assertThat(source.receiveNext()).isFalse();
	}

	@Test
	void overflowingPublisherFails() throws Exception {
		TestPublisher<String> publisher = TestPublisher.createNoncompliant(TestPublisher.Violation.REQUEST_OVERFLOW);
		Source<String> source = SourceAdapter.toSource(publisher, 2);
		CompletableFuture<Boolean> received = receiveAsync(source);
		awaitSubscribed(publisher);
		// At most 3 items requested: 2 up front, and 1 more for the item received
		publisher.next("a", "b", "c", "d");
		assertThat(received.get(5, TimeUnit.SECONDS)).isTrue();
		assertThat(source.next()).isEqualTo("a");
		assertThatThrownBy(() -> receiveAll(source)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("exceeded its demand");
		publisher.assertCancelled();
	}

	@Test
	void interruptedReceiveClosesAndCancels() throws Exception {
		TestPublisher<String> publisher = TestPublisher.create();
		Source<String> source = SourceAdapter.toSource(publisher);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		Thread thread = new Thread(() -> {
			try {
				source.receiveNext();
			}
			catch (Throwable ex) {
				failure.set(ex);
			}
		});
		thread.start();
		awaitSubscribed(publisher);
		thread.interrupt();
		thread.join(5000);
		assertThat(failure.get()).isInstanceOf(InterruptedException.class);
		publisher.assertCancelled();
	}

	private static <T> CompletableFuture<Boolean> receiveAsync(Source<T> source) {
		CompletableFuture<Boolean> future = new CompletableFuture<>();
		new Thread(() -> {
			try {
				future.complete(source.receiveNext());
			}
			catch (Throwable ex) {
				future.completeExceptionally(ex);
			}
		}).start();
		return future;
	}

	private static void awaitSubscribed(TestPublisher<?> publisher) throws InterruptedException, TimeoutException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!publisher.wasSubscribed()) {
			if (System.nanoTime() > deadline) {
				throw new TimeoutException("Not subscribed");
			}
			Thread.sleep(1);
		}
	}

	private static <T> List<T> receiveAll(Source<T> source) throws IOException, InterruptedException {
		List<T> items = new ArrayList<>();
		while (source.receiveNext()) {
			items.add(source.next());
		}
		return items;
	}

}
