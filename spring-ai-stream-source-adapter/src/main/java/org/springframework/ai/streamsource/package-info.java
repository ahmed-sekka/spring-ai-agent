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

/**
 * Adapter from a Reactive Streams {@link org.reactivestreams.Publisher}, typically a
 * Reactor {@link reactor.core.publisher.Flux}, to a Stream Source
 * {@link io.spring.streamsource.Source}, so that a blocking consumer can pull the items
 * of a reactive stream with backpressure.
 *
 * @see org.springframework.ai.streamsource.SourceAdapter
 */
@NullMarked
package org.springframework.ai.streamsource;

import org.jspecify.annotations.NullMarked;
