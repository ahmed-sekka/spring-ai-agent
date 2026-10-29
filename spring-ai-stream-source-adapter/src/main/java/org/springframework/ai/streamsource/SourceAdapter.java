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

import io.spring.streamsource.BlockingQueueExchange;
import io.spring.streamsource.Source;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;

/**
 * Adapter from a Reactive Streams {@link Publisher} to a {@link Source} pulled by a
 * blocking consumer.
 * <p>
 * The returned Source subscribes on the first receive, and requests as many items as its
 * buffer can hold, then one more each time the consumer takes one out, so the publisher
 * never pushes items nobody asked for. Closing the Source cancels the subscription.
 * <p>
 * Reactor context propagation applies when {@code io.micrometer:context-propagation} is
 * on the classpath: the ThreadLocals of the consumer thread, at the time of the first
 * receive, are captured into the {@link reactor.util.context.Context} of the subscription
 * with {@link Flux#contextCapture()}.
 *
 * @author Sebastien Deleuze
 */
public final class SourceAdapter {

	private SourceAdapter() {
	}

	/**
	 * Adapt a Reactive Streams {@link Publisher} to a {@link Source} that buffers up to
	 * {@link BlockingQueueExchange#DEFAULT_CAPACITY} items ahead of the consumer.
	 * @param publisher the publisher to subscribe to
	 * @param <T> the type of items
	 * @return a Source over the items of the publisher
	 */
	public static <T> Source<T> toSource(Publisher<T> publisher) {
		return toSource(publisher, BlockingQueueExchange.DEFAULT_CAPACITY);
	}

	/**
	 * Variant of {@link #toSource(Publisher)} with the number of items to buffer ahead of
	 * the consumer, which is also the demand the publisher is given.
	 * @param publisher the publisher to subscribe to
	 * @param capacity the number of items to buffer, and to request
	 * @param <T> the type of items
	 * @return a Source over the items of the publisher
	 */
	public static <T> Source<T> toSource(Publisher<T> publisher, int capacity) {
		// Subscribed on the first receive, so this captures the consumer thread's
		// ThreadLocals
		return new PublisherSource<>(Flux.from(publisher).contextCapture(), capacity);
	}

}
