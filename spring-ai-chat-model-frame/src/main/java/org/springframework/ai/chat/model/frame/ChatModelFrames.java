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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import io.spring.streamsource.Source;
import org.jspecify.annotations.Nullable;
import reactor.core.publisher.Flux;

import org.springframework.ai.chat.messages.part.MessagePart;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.messages.part.StreamingParts;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.MessageAggregator;
import org.springframework.ai.chat.model.frame.ChatModelFrame.Complete;
import org.springframework.ai.chat.model.frame.ChatModelFrame.Content;
import org.springframework.ai.chat.model.frame.ChatModelFrame.Delta;
import org.springframework.ai.chat.model.frame.ChatModelFrame.End;
import org.springframework.ai.chat.model.frame.ChatModelFrame.ReasoningComplete;
import org.springframework.ai.chat.model.frame.ChatModelFrame.ReasoningDelta;
import org.springframework.ai.chat.model.frame.ChatModelFrame.TextComplete;
import org.springframework.ai.chat.model.frame.ChatModelFrame.TextDelta;
import org.springframework.ai.chat.model.frame.ChatModelFrame.ToolCallComplete;
import org.springframework.ai.streamsource.SourceAdapter;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

/**
 * Utilities adapting Spring AI's {@link ChatResponse} from and to {@link ChatModelFrame
 * frames}. This is the only type of the frames API exposing {@link ChatResponse}.
 *
 * @author Sebastien Deleuze
 * @author Eric Bottard
 * @author Christian Tzolov
 */
public final class ChatModelFrames {

	private ChatModelFrames() {
	}

	/**
	 * Return the frames of a streamed {@link org.springframework.ai.chat.model.ChatModel}
	 * call: a {@link TextDelta} or a {@link ReasoningDelta} for each piece of text or
	 * reasoning of the given chunks, then, once they complete, the
	 * {@link #from(ChatResponse) frames} of the response aggregated by Spring AI's
	 * {@link MessageAggregator}.
	 * <p>
	 * The deltas add up to the texts and reasoning of the aggregated response: a part
	 * stamped with a {@link StreamingParts#partIndex(MessagePart) content block index} is
	 * not emitted as a delta if it is the complete content of a block that already had
	 * content of the same type. Tool call parts are only emitted as the
	 * {@link ToolCallComplete} frames of the aggregated response. Other parts are only
	 * available from the response returned by {@link #consume(Flux)}, except media parts
	 * without a content block index, which the {@link MessageAggregator} drops.
	 * @param chunks the responses of the streamed call, each one a chunk of the response
	 * @return the frames of the response, only an {@link End} holding an empty response
	 * if the model returned no chunk
	 */
	public static Flux<ChatModelFrame> from(Flux<ChatResponse> chunks) {
		return Flux.defer(() -> {
			AtomicReference<@Nullable ChatResponse> aggregated = new AtomicReference<>();
			Blocks blocks = new Blocks();
			// Hidden to disable fusion, with which Reactor may signal completion twice to
			// the aggregator, the second time with an empty response
			return new MessageAggregator().aggregate(chunks.hide(), aggregated::set)
				.concatMapIterable(chunk -> deltas(chunk, blocks))
				// The aggregator provides the response on completion, even of an empty
				// stream
				.concatWith(Flux.defer(() -> Flux.fromIterable(from(Objects.requireNonNull(aggregated.get())))));
		});
	}

	/**
	 * Return the complete frames of a whole response, typically a non-streamed one: a
	 * {@link TextComplete}, a {@link ReasoningComplete} or a {@link ToolCallComplete} for
	 * each text, reasoning or tool call part with content, in the order of the parts,
	 * then an {@link End} holding the response. A tool-call argument delta, a
	 * {@link ToolCallPart} marked {@link StreamingParts#isPartial(MessagePart) partial},
	 * is not a tool call and is skipped.
	 * @param response the whole response
	 * @return the frames of the response
	 */
	public static List<ChatModelFrame> from(ChatResponse response) {
		List<ChatModelFrame> frames = new ArrayList<>();
		Generation result = response.getResult();
		if (result != null) {
			for (MessagePart part : result.getOutput().getParts()) {
				Complete complete = complete(part);
				if (complete != null) {
					frames.add(complete);
				}
			}
		}
		frames.add(new End(response));
		return frames;
	}

	/**
	 * Read the frames of a streamed model response on the current thread, blocking until
	 * they complete, and return the whole response held by their {@link End}.
	 * @param frames the frames of the response
	 * @return the whole response
	 * @throws CancellationException if the thread is interrupted, the interrupt flag
	 * being set again
	 */
	public static ChatResponse consume(Flux<ChatModelFrame> frames) {
		return consume(frames, frame -> {
		});
	}

	/**
	 * Variant of {@link #consume(Flux)} giving each {@link Content content} frame, that
	 * is each frame but the {@link End}, to the given consumer, as it arrives.
	 * @param frames the frames of the response
	 * @param consumer the consumer of the content frames
	 * @return the whole response
	 * @throws CancellationException if the thread is interrupted, the interrupt flag
	 * being set again
	 */
	public static ChatResponse consume(Flux<ChatModelFrame> frames, Consumer<? super Content> consumer) {
		return consume(SourceAdapter.toSource(frames), consumer);
	}

	/**
	 * Variant of {@link #consume(Flux, Consumer)} reading the frames from a
	 * {@link Source}, closed once they complete or on failure.
	 * @param frames the frames of the response
	 * @param consumer the consumer of the content frames
	 * @return the whole response
	 * @throws CancellationException if the thread is interrupted, the interrupt flag
	 * being set again
	 */
	public static ChatResponse consume(Source<ChatModelFrame> frames, Consumer<? super Content> consumer) {
		ChatResponse response = null;
		try (Source<ChatModelFrame> source = frames) {
			while (source.receiveNext()) {
				ChatModelFrame frame = source.next();
				Assert.state(response == null, "The End frame must be the last one");
				if (frame instanceof Content content) {
					consumer.accept(content);
				}
				else {
					response = ((End) frame).response();
				}
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			CancellationException cancellation = new CancellationException("Model response consumption cancelled");
			cancellation.initCause(ex);
			throw cancellation;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		Assert.state(response != null, "The model response has no End frame");
		return response;
	}

	/**
	 * The deltas of a response chunk, skipping the complete content of a block whose
	 * deltas were already emitted.
	 * @param chunk the response chunk
	 * @param blocks the blocks of the stream so far
	 */
	private static List<ChatModelFrame> deltas(ChatResponse chunk, Blocks blocks) {
		Generation result = chunk.getResult();
		if (result == null) {
			return List.of();
		}
		String responseId = (chunk.getMetadata() != null ? chunk.getMetadata().getId() : null);
		List<ChatModelFrame> deltas = new ArrayList<>();
		for (MessagePart part : result.getOutput().getParts()) {
			Integer index = StreamingParts.partIndex(part);
			boolean emitted = (index == null || blocks.accept(responseId, index, part));
			Delta delta = delta(part);
			if (emitted && delta != null) {
				deltas.add(delta);
			}
		}
		return deltas;
	}

	/**
	 * The delta of a text or reasoning part, if it has content.
	 */
	private static @Nullable Delta delta(MessagePart part) {
		if (part instanceof TextPart text && !text.text().isEmpty()) {
			return new TextDelta(text.text());
		}
		if (part instanceof ReasoningPart reasoning && hasContent(reasoning)) {
			return new ReasoningDelta(reasoning.text(), reasoning.summary());
		}
		return null;
	}

	/**
	 * The complete frame of a text, reasoning or tool call part, if it has content.
	 */
	private static @Nullable Complete complete(MessagePart part) {
		if (part instanceof TextPart text && !text.text().isEmpty()) {
			return new TextComplete(text.text());
		}
		if (part instanceof ReasoningPart reasoning && hasContent(reasoning)) {
			return new ReasoningComplete(reasoning.text(), reasoning.summary());
		}
		if (part instanceof ToolCallPart toolCall && !StreamingParts.isPartial(toolCall)) {
			return new ToolCallComplete(toolCall.toolCall());
		}
		return null;
	}

	private static boolean hasContent(ReasoningPart reasoning) {
		return (hasContent(reasoning.text()) || hasContent(reasoning.summary()));
	}

	private static boolean hasContent(@Nullable String text) {
		return (text != null && !text.isEmpty());
	}

	/**
	 * The content blocks of a stream, grouped like {@link MessageAggregator} groups the
	 * parts stamped with a content block index: by response id, or, without one, in a new
	 * group when the index goes backwards or when the block at this index cannot be
	 * continued.
	 */
	private static final class Blocks {

		private final List<Group> groups = new ArrayList<>();

		/**
		 * Add an indexed part to its block.
		 * @return {@code false} if the part is the complete content of a block that
		 * already had content of the same type, which it replaces, {@code true} otherwise
		 */
		boolean accept(@Nullable String responseId, int index, MessagePart part) {
			Group group = groupFor((StringUtils.hasText(responseId) ? responseId : ""), index, part);
			group.maxIndex = Math.max(group.maxIndex, index);
			Block block = group.blocks.get(index);
			boolean partial = StreamingParts.isPartial(part);
			if (block != null && partial && block.type() == part.getClass()) {
				return true;
			}
			group.blocks.put(index, new Block(part.getClass(), !partial));
			return (partial || block == null || block.type() != part.getClass());
		}

		private Group groupFor(String responseId, int index, MessagePart part) {
			if (!responseId.isEmpty()) {
				for (Group group : this.groups) {
					if (responseId.equals(group.id)) {
						return group;
					}
				}
				return newGroup(responseId);
			}
			if (this.groups.isEmpty()) {
				return newGroup("");
			}
			Group last = this.groups.get(this.groups.size() - 1);
			if (!last.id.isEmpty() || index < last.maxIndex) {
				return newGroup("");
			}
			Block block = last.blocks.get(index);
			if (block != null && (block.complete() || block.type() != part.getClass())) {
				return newGroup("");
			}
			return last;
		}

		private Group newGroup(String id) {
			Group group = new Group(id);
			this.groups.add(group);
			return group;
		}

		private static final class Group {

			private final String id;

			private final Map<Integer, Block> blocks = new HashMap<>();

			private int maxIndex = -1;

			Group(String id) {
				this.id = id;
			}

		}

		/**
		 * A content block, with the type of its last part, complete unless it was started
		 * by a delta.
		 */
		private record Block(Class<?> type, boolean complete) {
		}

	}

}
