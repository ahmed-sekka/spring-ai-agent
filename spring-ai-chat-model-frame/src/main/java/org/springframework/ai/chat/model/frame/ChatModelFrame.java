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

package org.springframework.ai.chat.model.frame;

import org.jspecify.annotations.Nullable;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;

/**
 * A frame of a streamed chat model response, see
 * {@link ChatModelFrames#from(reactor.core.publisher.Flux)}: zero or more {@link Delta
 * deltas}, then, once the response is complete, one {@link Complete complete} frame for
 * each text, reasoning and tool call of the response, then exactly one {@link End}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 * @see ChatModelFrames
 */
public sealed interface ChatModelFrame {

	/**
	 * A frame carrying a piece of the content of the response, that is any frame but the
	 * {@link End}.
	 */
	sealed interface Content extends ChatModelFrame {

	}

	/**
	 * A {@link Content content} frame that is a preview of the response as the model
	 * streams it. Only a streamed call has deltas, and they are not taken back if the
	 * model call fails afterwards.
	 */
	sealed interface Delta extends Content {

	}

	/**
	 * A {@link Content content} frame that is a piece of the whole response, emitted once
	 * the response is complete, in streamed and not streamed calls alike.
	 */
	sealed interface Complete extends Content {

	}

	/**
	 * A piece of the text of the response.
	 *
	 * @param text the text, never empty
	 */
	record TextDelta(String text) implements Delta {
	}

	/**
	 * A complete text of the response, emitted after its {@link TextDelta deltas}, if
	 * any.
	 *
	 * @param text the text, never empty
	 */
	record TextComplete(String text) implements Complete {
	}

	/**
	 * A piece of the reasoning of the model.
	 *
	 * @param text the reasoning text, if any
	 * @param summary the reasoning summary, if any
	 */
	record ReasoningDelta(@Nullable String text, @Nullable String summary) implements Delta {
	}

	/**
	 * A complete reasoning of the model, emitted after its {@link ReasoningDelta deltas},
	 * if any.
	 *
	 * @param text the reasoning text, if any
	 * @param summary the reasoning summary, if any
	 */
	record ReasoningComplete(@Nullable String text, @Nullable String summary) implements Complete {
	}

	/**
	 * A complete tool call requested by the model, with all its arguments. It does not
	 * mean that the tool was executed.
	 *
	 * @param toolCall the tool call
	 */
	record ToolCallComplete(AssistantMessage.ToolCall toolCall) implements Complete {
	}

	/**
	 * The last frame, marking the end of the response. It holds the whole response, with
	 * its finish reason, usage, metadata and provider payloads. The response is only
	 * exposed by {@link ChatModelFrames#consume(reactor.core.publisher.Flux)}, so that
	 * the frames are not tied to {@link ChatResponse}.
	 */
	final class End implements ChatModelFrame {

		private final ChatResponse response;

		End(ChatResponse response) {
			this.response = response;
		}

		ChatResponse response() {
			return this.response;
		}

		@Override
		public boolean equals(@Nullable Object other) {
			return (this == other || (other instanceof End end && this.response.equals(end.response)));
		}

		@Override
		public int hashCode() {
			return this.response.hashCode();
		}

		@Override
		public String toString() {
			return "End";
		}

	}

}
