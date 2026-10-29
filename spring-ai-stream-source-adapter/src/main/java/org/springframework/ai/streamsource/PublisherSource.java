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
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import io.spring.streamsource.AbstractSource;
import io.spring.streamsource.BlockingQueueExchange;
import io.spring.streamsource.SinkCompleteException;
import io.spring.streamsource.Source;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;

/**
 * {@link Source} that subscribes to a Reactive Streams {@link Publisher} and buffers what
 * it pushes, so that the consumer can pull. Created through
 * {@link SourceAdapter#toSource(Publisher)}.
 * <p>
 * The buffer is a {@link BlockingQueueExchange}, and it doubles as the demand window:
 * {@code capacity} items are requested up front, and one more each time the consumer
 * takes an item out. So the number of buffered items plus the outstanding demand never
 * exceeds the capacity, {@code onNext} always has room, and nothing has to block on the
 * publisher's thread.
 * <p>
 * No thread is needed for this direction. The publisher pushes on whatever thread it
 * already had, and the consumer's own thread is the one that blocks.
 *
 * @param <T> the type of items received through the Source
 * @author Sebastien Deleuze
 */
final class PublisherSource<T> extends AbstractSource<T> {

	private final Publisher<T> publisher;

	private final int capacity;

	private final BlockingQueueExchange<T> exchange;

	private final BlockingQueueExchangeSubscriber subscriber = new BlockingQueueExchangeSubscriber();

	private boolean subscribed;

	PublisherSource(Publisher<T> publisher, int capacity) {
		this.publisher = publisher;
		this.capacity = capacity;
		this.exchange = new BlockingQueueExchange<>(capacity);
	}

	@Override
	protected @Nullable T receiveItem() throws IOException, InterruptedException {
		if (!this.subscribed) {
			// Subscribe on the first receive, so that creating a Source starts nothing
			logger.debug("Subscribing to {}", this.publisher);
			this.subscribed = true;
			this.publisher.subscribe(this.subscriber);
		}
		if (!this.exchange.receiveNext()) {
			return null;
		}
		T item = this.exchange.next();
		// Give the publisher back the slot the item freed
		this.subscriber.request(1);
		return item;
	}

	@Override
	protected void handleClose(@Nullable Throwable failure) {
		this.subscriber.cancel(); // stops the inflow, also if not yet subscribed
		this.exchange.close(); // discards buffered items
	}

	@Override
	public String toString() {
		return getClass().getSimpleName() + " for " + this.publisher;
	}

	/**
	 * {@code Subscriber} that buffers items in a {@link BlockingQueueExchange}, and
	 * {@code Subscription} that propagates request and cancel upstream. The exchange
	 * applies the {@link Source} error contract: an {@code IOException} or a
	 * {@code RuntimeException} reaches the consumer unchanged, anything else wrapped in a
	 * {@code RuntimeException}.
	 */
	private final class BlockingQueueExchangeSubscriber implements Subscriber<T>, Subscription {

		/**
		 * Marks the subscription as done (cancelled or terminated), including before it
		 * arrived.
		 */
		private static final Subscription DONE = new Subscription() {

			@Override
			public void request(long n) {
			}

			@Override
			public void cancel() {
			}

		};

		private final AtomicReference<@Nullable Subscription> subscription = new AtomicReference<>();

		/** Items requested but not yet received. */
		private final AtomicLong outstanding = new AtomicLong();

		// Subscriber methods

		@Override
		public void onSubscribe(Subscription subscription) {
			Objects.requireNonNull(subscription, "Subscription must not be null");
			if (this.subscription.compareAndSet(null, subscription)) {
				this.outstanding.addAndGet(PublisherSource.this.capacity);
				subscription.request(PublisherSource.this.capacity);
			}
			else {
				// §2.5 for a second subscription, or the Source was closed already
				subscription.cancel();
			}
		}

		@Override
		public void onNext(T item) {
			Objects.requireNonNull(item, "Item must not be null");
			if (this.subscription.get() == DONE) {
				discard(item);
				return;
			}
			if (this.outstanding.decrementAndGet() < 0) {
				// Only reachable if the publisher sent more than it was asked for
				demandExceeded();
				return;
			}
			try {
				if (!PublisherSource.this.exchange.trySend(item)) {
					// The demand accounting above should make this unreachable, but
					// protect against a publisher that sends more
					demandExceeded();
				}
			}
			catch (SinkCompleteException ex) {
				// The consumer closed the Source while this item was in flight
				discard(item);
				cancel();
			}
		}

		private void demandExceeded() {
			cancel();
			PublisherSource.this.exchange
				.completeExceptionally(new IllegalStateException("Publisher exceeded its demand of "
						+ PublisherSource.this.capacity + " items: " + PublisherSource.this.publisher));
		}

		private void discard(T item) {
			PublisherSource.this.logger.debug("Discarding item received after close: {}", item);
		}

		@Override
		public void onError(Throwable ex) {
			Objects.requireNonNull(ex, "Throwable must not be null");
			if (terminate()) {
				PublisherSource.this.exchange.completeExceptionally(ex);
			}
			else {
				PublisherSource.this.logger.debug("Discarding error received after close: {}", ex.toString());
			}
		}

		@Override
		public void onComplete() {
			if (terminate()) {
				PublisherSource.this.exchange.complete();
			}
		}

		/**
		 * Mark the subscription as done, and report whether it was active.
		 */
		private boolean terminate() {
			return (this.subscription.getAndSet(DONE) != DONE);
		}

		// Subscription methods exposing the upstream Subscription to the Source consumer

		@Override
		public void request(long n) {
			Subscription subscription = this.subscription.get();
			if (subscription != null && subscription != DONE) {
				this.outstanding.addAndGet(n);
				subscription.request(n);
			}
		}

		@Override
		public void cancel() {
			Subscription subscription = this.subscription.getAndSet(DONE);
			if (subscription != null && subscription != DONE) {
				subscription.cancel();
			}
		}

	}

}
