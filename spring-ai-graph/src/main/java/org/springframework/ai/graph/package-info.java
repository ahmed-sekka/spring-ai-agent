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
 * Provides a generic graph library, with no dependency on the rest of Spring AI, where
 * graphs are made of nodes that accept an input value and a "context" value, and produce
 * an output value. The next node in the graph is decided based on that output value.
 * <p>
 * Nodes declare the type of context they need, and the code running a graph decides which
 * context it provides.
 */
@NullMarked
package org.springframework.ai.graph;

import org.jspecify.annotations.NullMarked;
