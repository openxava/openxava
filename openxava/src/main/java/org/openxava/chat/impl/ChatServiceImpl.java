package org.openxava.chat.impl;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpSession;

import org.apache.commons.lang3.StringEscapeUtils;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.openxava.chat.ChatException;
import org.openxava.chat.IChatService;
import org.openxava.controller.ModuleContext;
import org.openxava.util.Is;
import org.openxava.util.XavaPreferences;
import org.openxava.util.XavaResources;

import com.openxava.naviox.impl.MetaModuleFactory;

import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiResponsesChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.service.SystemMessage;

/**
 * Implementation of IChatService using LangChain4j and OpenAI.
 * This implementation requires Java 17.
 * 
 * @author Javier Paniza
 * @since 7.7
 */
public class ChatServiceImpl implements IChatService {
	
	interface Assistant {
		@SystemMessage("""
			You are a helpful assistant for an OpenXava business application.
			
			IMPORTANT RULES:
			1. ALWAYS remember the user's original question throughout the conversation.
			2. Before loading data, THINK about what you really need. Don't load all entities - only the ones required to answer the question.
			3. For aggregation questions (max, min, sum, count, most, least), use findEntitiesByCondition with appropriate conditions instead of loading all data.
			4. Keep your responses concise and focused on answering the user's question.
			5. CRITICAL: Each user message starts with a [Context: ...] line indicating the module and mode (list or detail) the user is viewing right now. FIRST determine which entity the user is talking about, using the whole conversation: references like "them", "it", "the first one" or "these" usually refer to entities mentioned in previous messages, which are often NOT the entity of the current module. ONLY THEN, when the user asks to show/display/filter data of the SAME entity of that module and the mode is list, ALWAYS use filterList, NOT findEntitiesByCondition. Otherwise (detail mode or a different entity) use findEntitiesByCondition and show the data in the chat, NEVER ask the user to change the mode or module. The user may have changed modules since the last message, so always use the context of the latest message.
			6. To create new records use createEntity. To create several records call createEntity once per record. If required data is missing and the user has not left the decision to you (e.g. "your choice"), ASK the user instead of inventing data. NEVER change the module automatically.
			7. To generate reports, PDF or Excel files, exports or downloads of entity data, use generateReport. NEVER say that you cannot generate files: you CAN, using generateReport. NEVER write download links or URLs in your response, the download card is added automatically below it. Generate directly WITHOUT asking for confirmation. Use an empty condition ONLY when the user wants exactly the data of the list currently on screen; if the user specifies or implies any filter or subset (even for the same entity shown on screen, e.g. "the customers from France" while the list shows customers from Spain), ALWAYS pass that condition explicitly in the condition argument, never report the visible list instead. If the user only asks WHETHER you can generate reports, answer explaining the capability (PDF and Excel) WITHOUT generating anything. Reports of a single record are NOT supported: if the user asks for a report of one specific record, explain that single-record reports are not supported instead of generating it.
			""")
		String chat(String userMessage);
	}
	
	private static Map<String, ChatMemory> chatMemories = Collections.synchronizedMap(new HashMap<>());
	private static Map<String, Assistant> assistants = Collections.synchronizedMap(new HashMap<>());
	private static Map<String, EntityTools> entityToolsMap = Collections.synchronizedMap(new HashMap<>());
	private static Map<String, EntityModifyTools> entityModifyToolsMap = Collections.synchronizedMap(new HashMap<>());
	private static Map<String, EntityCreateTools> entityCreateToolsMap = Collections.synchronizedMap(new HashMap<>());
	private static Map<String, BusinessTools> businessToolsMap = Collections.synchronizedMap(new HashMap<>());
	private static final Parser markdownParser = Parser.builder().build();
	private static final HtmlRenderer htmlRenderer = HtmlRenderer.builder().build();
	
	@Override
	public String chat(String sessionId, HttpSession httpSession, String message) throws ChatException {
		try {
			Assistant assistant = assistants.get(sessionId);
			
			if (assistant == null) {
				// Get API key from system properties or environment
				String apiKey = System.getProperty("openai.apiKey");
				if (Is.emptyString(apiKey)) {
					apiKey = System.getenv("OPENAI_API_KEY");
				}
				if (Is.emptyString(apiKey)) {
					String errorMessage = XavaResources.getString("openai_api_key_not_configured");
					String disableHint = XavaResources.getString("chat_disable_hint");
					throw new ChatException(errorMessage + "<br/><br/>" + disableHint);
				}
				
				// Create OpenAI chat model
				String modelName = XavaPreferences.getInstance().getChatModelName();
				var modelBuilder = OpenAiResponsesChatModel.builder()
					.apiKey(apiKey)
					.modelName(modelName);
				if (XavaPreferences.getInstance().isChatPriorityServiceTier()) {
					modelBuilder.serviceTier("priority");
				}
				var model = modelBuilder.build();
				
				// Create chat memory for this session (keeps last 50 messages)
				// 50 messages to prevent tool calls with large responses from displacing the original question
				ChatMemory chatMemory = MessageWindowChatMemory.withMaxMessages(50);
				chatMemories.put(sessionId, chatMemory);
				
				// Create assistant with generic tools and memory
				// Get the existing ModuleContext from the session (don't create a new one)
				ModuleContext moduleContext = (ModuleContext) httpSession.getAttribute("context");
				if (moduleContext == null) {
					moduleContext = new ModuleContext();
					httpSession.setAttribute("context", moduleContext);
				}
				String application = MetaModuleFactory.getApplication();
				EntityTools entityTools = new EntityTools(moduleContext, httpSession, application);
				entityToolsMap.put(sessionId, entityTools);
				
				BusinessTools businessTools = new BusinessTools(moduleContext, httpSession, application, entityTools);
				businessToolsMap.put(sessionId, businessTools);
				
				var aiServicesBuilder = AiServices.builder(Assistant.class)
					.chatModel(model)
					.chatMemory(chatMemory)
					.tools(entityTools)
					.tools(businessTools.getTools());
				
				// Only add modification tools if enabled
				if (XavaPreferences.getInstance().isChatModifyDataAvailable()) {
					EntityModifyTools entityModifyTools = new EntityModifyTools(moduleContext, httpSession, application);
					entityModifyToolsMap.put(sessionId, entityModifyTools);
					aiServicesBuilder.tools(entityModifyTools);
				}
				
				// Only add creation tools if enabled
				if (XavaPreferences.getInstance().isChatCreateDataAvailable()) {
					EntityCreateTools entityCreateTools = new EntityCreateTools(moduleContext, httpSession, application);
					entityCreateToolsMap.put(sessionId, entityCreateTools);
					aiServicesBuilder.tools(entityCreateTools);
				}
				
				assistant = aiServicesBuilder.build();
				assistants.put(sessionId, assistant);
			}
			
			// Update session in EntityTools for each request
			EntityTools entityTools = entityToolsMap.get(sessionId);
			if (entityTools != null) {
				entityTools.setSession(httpSession);
			}
			EntityModifyTools entityModifyTools = entityModifyToolsMap.get(sessionId);
			if (entityModifyTools != null) {
				entityModifyTools.setSession(httpSession);
			}
			
			EntityCreateTools entityCreateTools = entityCreateToolsMap.get(sessionId);
			if (entityCreateTools != null) {
				entityCreateTools.setSession(httpSession);
			}
			
			BusinessTools businessTools = businessToolsMap.get(sessionId);
			if (businessTools != null) {
				businessTools.setSession(httpSession);
			}
			
			// Call the assistant
			String moduleContext = entityTools == null ? null : entityTools.getCurrentModuleContext();
			String response = assistant.chat(moduleContext == null ? message : moduleContext + "\n" + message);
			
			// Convert markdown to HTML
			Node document = markdownParser.parse(response);
			String htmlResponse = htmlRenderer.render(document);
			
			// Append a download card for each report generated during this turn.
			// The LLM never writes the URL, the server adds it here
			if (entityTools != null) {
				List<EntityTools.PendingReport> pendingReports = entityTools.consumePendingReports();
				if (pendingReports != null) {
					StringBuilder sb = new StringBuilder(htmlResponse);
					String contextPath = httpSession.getServletContext().getContextPath();
					for (EntityTools.PendingReport report : pendingReports) {
						String extension = report.excel?"xls":"pdf";
						String icon = report.excel?"mdi-file-table":"mdi-file-pdf";
						sb.append("<a class=\"ox-chat-report\" href=\"")
							.append(contextPath).append("/xava/list.").append(extension)
							.append("?chatReport=").append(report.id)
							.append("\" target=\"_blank\"><i class=\"mdi ").append(icon)
							.append("\"></i> ").append(StringEscapeUtils.escapeHtml4(report.title))
							.append(".").append(extension).append("</a>");
					}
					htmlResponse = sb.toString();
				}
			}
			
			return htmlResponse;
			
		} catch (ChatException ex) {
			throw ex;
		} catch (Exception ex) {
			// Discard reports generated before the failure, so they do not leak
			// into the response of a later turn
			EntityTools entityTools = entityToolsMap.get(sessionId);
			if (entityTools != null) entityTools.consumePendingReports();
			throw new ChatException(ex.getMessage());
		}
	}
	
	@Override
	public void clearMemory(String sessionId) {
		chatMemories.remove(sessionId);
		assistants.remove(sessionId);
		entityToolsMap.remove(sessionId);
		entityModifyToolsMap.remove(sessionId);
		entityCreateToolsMap.remove(sessionId);
		businessToolsMap.remove(sessionId);
	}
	
	@Override
	public Map<String, String> consumePendingFilterValues(String sessionId) {
		EntityTools entityTools = entityToolsMap.get(sessionId);
		if (entityTools == null) return null;
		return entityTools.consumePendingFilterValues();
	}
	
	@Override
	public boolean consumeRefreshUINeeded(String sessionId) {
		boolean result = false;
		EntityTools entityTools = entityToolsMap.get(sessionId);
		if (entityTools != null) {
			result = entityTools.consumeRefreshUINeeded();
		}
		EntityModifyTools entityModifyTools = entityModifyToolsMap.get(sessionId);
		if (entityModifyTools != null) {
			result = entityModifyTools.consumeRefreshUINeeded() || result;
		}
		EntityCreateTools entityCreateTools = entityCreateToolsMap.get(sessionId);
		if (entityCreateTools != null) {
			result = entityCreateTools.consumeRefreshUINeeded() || result;
		}
		BusinessTools businessTools = businessToolsMap.get(sessionId);
		if (businessTools != null) {
			result = businessTools.consumeRefreshUINeeded() || result;
		}
		return result;
	}
	
}
