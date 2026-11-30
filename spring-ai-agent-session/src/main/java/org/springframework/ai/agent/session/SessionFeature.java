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
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.compaction.CompactionStrategy;
import org.springframework.ai.session.compaction.CompactionTrigger;
import org.springframework.util.Assert;

/**
 * {@link Feature} that persists the main {@link Conversation} in a
 * {@link SessionService}.
 *
 * <p>
 * Runs with the same {@link RunIdentification#sessionId() session identifier} continue
 * the conversation. Restores or creates the session at run start, then persists the
 * messages of the run and applies configured compaction once it completes.
 *
 * <p>
 * Conversation updates must be append-only. The private conversations of subagents and
 * agent system instructions are not persisted.
 *
 * <p>
 * Enable it on the top-level agent: invoking a subagent with this feature enabled fails,
 * since its run hooks would not be invoked.
 *
 * @author Eric Bottard
 * @author Sebastien Deleuze
 * @author Christian Tzolov
 * @see ConversationInterceptor
 */
public class SessionFeature implements Feature, RunHook, ConversationInterceptor {

	private final SessionService sessionService;

	private final @Nullable CompactionTrigger trigger;

	private final @Nullable CompactionStrategy strategy;

	/**
	 * Keep conversations in the given service, without compaction.
	 */
	public SessionFeature(SessionService sessionService) {
		Assert.notNull(sessionService, "sessionService must not be null");
		this.sessionService = sessionService;
		this.trigger = null;
		this.strategy = null;
	}

	/**
	 * Keep conversations in the given service, compacted with {@code strategy} after each
	 * run when {@code trigger} says so.
	 */
	public SessionFeature(SessionService sessionService, CompactionTrigger trigger, CompactionStrategy strategy) {
		Assert.notNull(sessionService, "sessionService must not be null");
		Assert.notNull(trigger, "trigger must not be null");
		Assert.notNull(strategy, "strategy must not be null");
		this.sessionService = sessionService;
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
		Assert.state(
				newMessages.size() >= oldMessages.size()
						&& newMessages.subList(0, oldMessages.size()).equals(oldMessages),
				"Only appending messages to a conversation kept in a session is supported");
		return jp.proceed(oldMessages, newMessages, runId);
	}

	@Override
	public void onRunStart(ExecutionContext context) {
		String sessionId = context.getRunId().sessionId();
		if (this.sessionService.findById(sessionId) == null) {
			this.sessionService.create(CreateSessionRequest.builder().id(sessionId).build());
		}
		else {
			context.getConversation().reset(this.sessionService.getActiveMessages(sessionId));
		}
	}

	@Override
	public void onRunCompletion(Object output, ExecutionContext context) {
		String sessionId = context.getRunId().sessionId();
		int stored = this.sessionService.getActiveMessages(sessionId).size();
		List<Message> messages = context.getConversation().getMessages();
		Assert.state(messages.size() >= stored,
				() -> "Session '%s' was changed by another run while run %s was executing".formatted(sessionId,
						context.getRunId()));
		messages.subList(stored, messages.size())
			.forEach(message -> this.sessionService.appendMessage(sessionId, message));
		if (this.trigger != null && this.strategy != null) {
			this.sessionService.compact(sessionId, this.trigger, this.strategy);
		}
	}

}
