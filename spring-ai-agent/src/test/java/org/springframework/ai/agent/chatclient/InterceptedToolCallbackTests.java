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

package org.springframework.ai.agent.chatclient;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests for {@link InterceptedToolCallback}.
 *
 * @author Sebastien Deleuze
 */
class InterceptedToolCallbackTests {

	@Test
	void interruptionPointIncludesTheToolNameAndArguments() {
		assertThat(InterceptedToolCallback.interruptionPoint("tool", "{\"city\":\"Paris\"}"))
			.isEqualTo("tool({\"city\":\"Paris\"})");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|',
			value = { "{\"city\":\"Paris\"} | { \"city\" : \"Paris\" }",
					"{\"city\":\"Paris\"} | {\"city\":\"P\\u0061ris\"}",
					"{\"a\":1,\"b\":{\"c\":2,\"d\":3}} | {\"b\":{\"d\":3,\"c\":2},\"a\":1}" })
	void equivalentArgumentsHaveTheSameInterruptionPoint(String original, String resumed) {
		assertThat(InterceptedToolCallback.interruptionPoint("tool", resumed))
			.isEqualTo(InterceptedToolCallback.interruptionPoint("tool", original));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "{\"values\":[1,2]} | {\"values\":[2,1]}",
			"{\"value\":1.00000000000000001} | {\"value\":1.00000000000000002}", "not JSON | null" })
	void differentArgumentsHaveDifferentInterruptionPoints(String original, String resumed) {
		assertThat(InterceptedToolCallback.interruptionPoint("tool", resumed))
			.isNotEqualTo(InterceptedToolCallback.interruptionPoint("tool", original));
	}

	@ParameterizedTest
	@ValueSource(strings = { "not JSON", "{", "" })
	void nonJsonArgumentsAreKeptAsIs(String arguments) {
		assertThat(InterceptedToolCallback.interruptionPoint("tool", arguments)).isEqualTo("tool(" + arguments + ")");
	}

}
