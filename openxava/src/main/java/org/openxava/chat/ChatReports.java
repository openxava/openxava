package org.openxava.chat;

import java.io.*;
import java.util.*;

import jakarta.servlet.http.*;

import org.openxava.jpa.*;
import org.openxava.tab.*;

/**
 * Registry of the reports generated from the AI chat, stored in the user session. <p>
 * 
 * The chat tool generates a {@link Tab} for each requested report and registers it
 * here. The download link in the chat response references the report by its id, and
 * the report servlet uses this registry to find the tab. Only the last 20 reports
 * per session are kept, and an id is only valid inside its own session.
 * 
 * @author Javier Paniza
 * @since 8.1
 */
public class ChatReports {
	
	private static final String SESSION_ATTRIBUTE = "xava_chatReports";
	private static final int MAX_ENTRIES = 20;
	
	/**
	 * A registered report: the tab with the data and the schema used when it was registered.
	 */
	public static class Entry implements Serializable {
		
		private Tab tab;
		private String schema;
		
		public Entry(Tab tab, String schema) {
			this.tab = tab;
			this.schema = schema;
		}
		
		/**
		 * @since 8.1
		 */
		public Tab getTab() {
			return tab;
		}
		
		/**
		 * @since 8.1
		 */
		public String getSchema() {
			return schema;
		}
	}
	
	/**
	 * Register a report tab in the session and return its id. <p>
	 * 
	 * The current default schema is stored with the tab, so the report is generated
	 * with the same schema the user had when asking for it, needed for multitenancy.
	 * 
	 * @param session The user session
	 * @param tab The tab with the report data
	 * @return The id to use in the chatReport parameter of the report servlet
	 * @since 8.1
	 */
	public static String register(HttpSession session, Tab tab) {
		String id = UUID.randomUUID().toString();
		getReports(session).put(id, new Entry(tab, XPersistence.getDefaultSchema()));
		return id;
	}
	
	/**
	 * Get a registered report.
	 * 
	 * @param session The user session
	 * @param id The id returned by {@link #register}
	 * @return The entry, or null if it does not exist (expired session or out of the last 20)
	 * @since 8.1
	 */
	public static Entry get(HttpSession session, String id) {
		return getReports(session).get(id);
	}
	
	@SuppressWarnings("serial")
	private static Map<String, Entry> getReports(HttpSession session) {
		synchronized (session) {
			Map<String, Entry> reports = (Map<String, Entry>) session.getAttribute(SESSION_ATTRIBUTE);
			if (reports == null) {
				reports = Collections.synchronizedMap(new LinkedHashMap<String, Entry>() {
					protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
						return size() > MAX_ENTRIES;
					}
				});
				session.setAttribute(SESSION_ATTRIBUTE, reports);
			}
			return reports;
		}
	}

}
