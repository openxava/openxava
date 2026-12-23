package org.openxava.chat.impl;

import java.util.*;

import dev.langchain4j.data.message.*;
import dev.langchain4j.memory.*;

/**
 * Chat memory that keeps the last messages, but never evicts the messages of
 * the current turn, from the last user message on. <p>
 * 
 * A turn with many tool calls can exceed the maximum number of messages, and
 * evicting a tool call while its results are still arriving makes the LLM
 * reject the request.
 * 
 * @author Javier Paniza
 * @since 8.1
 */
class TurnChatMemory implements ChatMemory {
	
	private final int maxMessages;
	private final List<ChatMessage> messages = new ArrayList<>();
	
	TurnChatMemory(int maxMessages) {
		this.maxMessages = maxMessages;
	}
	
	@Override
	public Object id() {
		return "default";
	}
	
	@Override
	public synchronized void add(ChatMessage message) {
		if (message instanceof SystemMessage) {
			messages.removeIf(m -> m instanceof SystemMessage);
			messages.add(0, message);
		}
		else messages.add(message);
		evictOldMessages();
	}
	
	@Override
	public synchronized List<ChatMessage> messages() {
		return new ArrayList<>(messages);
	}
	
	@Override
	public synchronized void clear() {
		messages.clear();
	}
	
	private void evictOldMessages() {
		int first = !messages.isEmpty() && messages.get(0) instanceof SystemMessage?1:0;
		while (messages.size() > maxMessages && first < currentTurnStart()) {
			ChatMessage evicted = messages.remove(first);
			if (evicted instanceof AiMessage && ((AiMessage) evicted).hasToolExecutionRequests()) {
				while (messages.size() > first && messages.get(first) instanceof ToolExecutionResultMessage) {
					messages.remove(first);
				}
			}
		}
	}
	
	private int currentTurnStart() {
		for (int i = messages.size() - 1; i >= 0; i--) {
			if (messages.get(i) instanceof UserMessage) return i;
		}
		return 0;
	}
	
}
