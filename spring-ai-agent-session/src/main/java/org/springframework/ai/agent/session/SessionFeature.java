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

package org.springframework.ai.agent.session;

import java.util.List;

import org.jspecify.annotations.Nullable;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.ExecutionPipeline;
import org.springframework.ai.agent.Feature;
import org.springframework.ai.agent.RunHook;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.conversation.Conversation;
import org.springframework.ai.agent.conversation.ConversationInterceptor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.compaction.CompactionStrategy;
import org.springframework.ai.session.compaction.CompactionTrigger;
import org.springframework.util.Assert;

/**
 * A {@link Feature} keeping the main {@link Conversation} of each run in a
 * {@link SessionService}, keyed by the {@link RunIdentification#sessionId() session id}
 * of the run: a new run on the same session continues the conversation of the previous
 * ones.
 * <ul>
 * <li>When a run starts, the conversation is restored from the active events of the
 * session, or the session is created for the configured user with the messages the
 * conversation already has, if any.</li>
 * <li>Each update of the conversation, which must only append messages, appends the new
 * messages to the session. If compaction is configured, the session is then compacted and
 * the conversation becomes its active window.</li>
 * </ul>
 * Only the main conversation of a run, shared by its subgraphs, is kept in the session,
 * see {@link ConversationInterceptor}. The instructions of the agents are sent with each
 * model call rather than stored in the conversation, so they are not kept in the session
 * either.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 */
public class SessionFeature implements Feature, RunHook, ConversationInterceptor {

	private final SessionService sessionService;

	private final String userId;

	private final @Nullable CompactionTrigger trigger;

	private final @Nullable CompactionStrategy strategy;

	/**
	 * Keep conversations in the given service, in sessions owned by {@code userId},
	 * without compaction.
	 */
	public SessionFeature(SessionService sessionService, String userId) {
		Assert.notNull(sessionService, "sessionService must not be null");
		Assert.hasText(userId, "userId must not be empty");
		this.sessionService = sessionService;
		this.userId = userId;
		this.trigger = null;
		this.strategy = null;
	}

	/**
	 * Keep conversations in the given service, in sessions owned by {@code userId},
	 * compacted with {@code strategy} after each update when {@code trigger} says so.
	 */
	public SessionFeature(SessionService sessionService, String userId, CompactionTrigger trigger,
			CompactionStrategy strategy) {
		Assert.notNull(sessionService, "sessionService must not be null");
		Assert.hasText(userId, "userId must not be empty");
		Assert.notNull(trigger, "trigger must not be null");
		Assert.notNull(strategy, "strategy must not be null");
		this.sessionService = sessionService;
		this.userId = userId;
		this.trigger = trigger;
		this.strategy = strategy;
	}

	@Override
	public void install(ExecutionPipeline.Builder pipeline) {
		pipeline.installHook(this);
		pipeline.installInterceptor(this);
	}

	@Override
	public List<Message> aroundUpdate(Joinpoint jp, List<Message> oldMessages, List<Message> newMessages,
			RunIdentification runId) {
		String sessionId = runId.sessionId();
		appendedMessages(oldMessages, newMessages)
			.forEach(message -> this.sessionService.appendMessage(sessionId, message));
		if (this.trigger == null || this.strategy == null) {
			return jp.proceed(oldMessages, newMessages, runId);
		}
		List<Message> compacted = this.sessionService.compact(sessionId, this.trigger, this.strategy)
			.compactedEvents()
			.stream()
			.map(SessionEvent::getMessage)
			.toList();
		return jp.proceed(oldMessages, compacted, runId);
	}

	@Override
	public void onRunStart(ExecutionContext context) {
		Conversation conversation = context.getConversation();
		String sessionId = context.getRunId().sessionId();
		if (this.sessionService.findById(sessionId) == null) {
			this.sessionService.create(CreateSessionRequest.builder().id(sessionId).userId(this.userId).build());
			conversation.getMessages().forEach(message -> this.sessionService.appendMessage(sessionId, message));
		}
		else {
			conversation.reset(this.sessionService.getActiveMessages(sessionId));
		}
	}

	/**
	 * The messages appended by an update: conversations are append-only, except for
	 * compaction, which this feature applies after the append.
	 */
	private static List<Message> appendedMessages(List<Message> oldMessages, List<Message> newMessages) {
		Assert.state(
				newMessages.size() >= oldMessages.size()
						&& newMessages.subList(0, oldMessages.size()).equals(oldMessages),
				"Only appending messages to a conversation kept in a session is supported");
		return newMessages.subList(oldMessages.size(), newMessages.size());
	}

}
