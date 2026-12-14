package org.openxava.chat;

import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;

import jakarta.servlet.http.HttpSession;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.OnMessage;
import jakarta.websocket.OnOpen;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerEndpoint;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.openxava.jpa.XPersistence;
import org.openxava.util.Is;
import org.openxava.util.Users;
import org.openxava.util.XavaResources;

/**
 * WebSocket endpoint for chat functionality.
 * Uses ServiceLoader to find an IChatService implementation.
 * If no implementation is found (Java 17 module not present), returns a generic message.
 * 
 * @author Javier Paniza
 */
@ServerEndpoint(value = "/chat-ws", configurator = GetHttpSessionConfigurator.class)
public class ChatEndpoint {
	
	private static final Log log = LogFactory.getLog(ChatEndpoint.class);
	private static Set<Session> sessions = Collections.synchronizedSet(new HashSet<>());
	private static IChatService chatService;
	private static boolean chatServiceInitialized = false;
	private HttpSession httpSession;
	
	@OnOpen
	public void onOpen(Session session, EndpointConfig config) {
		sessions.add(session);
		this.httpSession = (HttpSession) config.getUserProperties().get(HttpSession.class.getName());
		log.info("WebSocket opened: " + session.getId());
	}
	
	@OnMessage
	public void onMessage(String rawMessage, Session session) {
		long startTime = System.currentTimeMillis();
		try {
			log.info("Received message: " + rawMessage);
			Users.setCurrent(httpSession);
			org.openxava.controller.ModuleManager.resetPersistence(httpSession); // To set the organization schema in multitenancy
			
			if (Is.emptyString(rawMessage)) {
				session.getBasicRemote().sendText("Error: Message is required");
				return;
			}
			
			String sessionId = httpSession.getId();
			
			// Handle new conversation command
			if ("__NEW_CONVERSATION__".equals(rawMessage)) {
				IChatService service = getChatService();
				if (service != null) {
					service.clearMemory(sessionId);
				}
				log.info("Chat memory cleared for session: " + sessionId);
				return;
			}
			
			// Check if chat service is available
			IChatService service = getChatService();
			if (service == null) {
				// No implementation available - return generic message
				String message = XavaResources.getString("no_chat_service_implementation");
				String disableHint = XavaResources.getString("chat_disable_hint");
				session.getBasicRemote().sendText("<p>" + message + "<br/><br/>" + disableHint + "</p>");
				return;
			}
			
			// Process the message with the chat service (returns HTML)
			String htmlResponse = service.chat(sessionId, httpSession, rawMessage);
			
			if (log.isDebugEnabled() && htmlResponse != null) {
				String plainResponse = htmlResponse.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
				log.debug("Response to the user: " + plainResponse.substring(0, Math.min(500, plainResponse.length())));
			}
			
			// Check if filter list is needed
			Map<String, String> filterValues = service.consumePendingFilterValues(sessionId);
			if (filterValues != null) {
				StringBuilder json = new StringBuilder("{");
				boolean first = true;
				for (Map.Entry<String, String> entry : filterValues.entrySet()) {
					if (!first) json.append(",");
					json.append("\"").append(entry.getKey()).append("\":\"").append(entry.getValue()).append("\"");
					first = false;
				}
				json.append("}");
				session.getBasicRemote().sendText("__FILTER_LIST__:" + json);
			}
			// Check if UI refresh is needed after update. The flag is consumed even when
			// a filter was sent, because that filter already refreshes the list
			if (service.consumeRefreshUINeeded(sessionId) && filterValues == null) {
				session.getBasicRemote().sendText("__REFRESH_UI__");
			}
			
			if (htmlResponse != null) {
				// Send response after UI commands, so clients can synchronize with the refresh
				session.getBasicRemote().sendText(htmlResponse);
			}
			
		} catch (ChatException e) {
			log.error("Error processing AI message", e);
			String sessionId = httpSession.getId();
			// If the error is due to orphan tool_calls in memory, clear and retry
			if (e.getMessage() != null && e.getMessage().contains("tool_call") && 
				e.getMessage().contains("did not have response messages")) {
				log.info("Detected orphan tool_calls in memory, clearing session and retrying: " + sessionId);
				IChatService service = getChatService();
				if (service != null) {
					service.clearMemory(sessionId);
				}
				try {
					// Retry the message with clean memory
					onMessage(rawMessage, session);
					return;
				} catch (Exception retryEx) {
					log.error("Retry also failed", retryEx);
				}
			}
			try {
				session.getBasicRemote().sendText("Error: " + e.getMessage());
			} catch (IOException ioe) {
				log.error("Error sending error message", ioe);
			}
		} catch (IOException e) {
			log.error("Error sending message", e);
		} catch (Exception e) {
			log.error("Error processing AI message", e);
			try {
				session.getBasicRemote().sendText("Error: " + e.getMessage());
			} catch (IOException ioe) {
				log.error("Error sending error message", ioe);
			}
		} finally {
			XPersistence.commit();
			log.info("onMessage() took " + (System.currentTimeMillis() - startTime) + " ms");
		}
	}
	
	@OnClose
	public void onClose(Session session) {
		sessions.remove(session);
		// Don't clear memory or assistant to maintain context between module changes
		log.info("WebSocket closed: " + session.getId());
	}
	
	@OnError
	public void onError(Session session, Throwable throwable) {
		log.error("WebSocket error for session " + session.getId(), throwable);
	}
	
	/**
	 * Gets the chat service implementation using ServiceLoader.
	 * Returns null if no implementation is available.
	 */
	private static synchronized IChatService getChatService() {
		if (!chatServiceInitialized) {
			chatServiceInitialized = true;
			try {
				ServiceLoader<IChatService> loader = ServiceLoader.load(IChatService.class);
				Iterator<IChatService> iterator = loader.iterator();
				if (iterator.hasNext()) {
					chatService = iterator.next();
					log.info("Chat service implementation found: " + chatService.getClass().getName());
				} else {
					log.info("No chat service implementation found.");
				}
			} catch (Throwable e) {
				// Catches both Exception and Error
				log.error(XavaResources.getString("no_chat_service_implementation"), e);
			}
		}
		return chatService;
	}
	
	
}
