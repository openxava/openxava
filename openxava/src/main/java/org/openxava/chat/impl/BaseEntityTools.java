package org.openxava.chat.impl;

import java.util.*;
import java.util.stream.Collectors;

import jakarta.servlet.http.HttpSession;

import org.apache.commons.logging.*;
import org.json.JSONObject;
import org.openxava.application.meta.*;
import org.openxava.component.MetaComponent;
import org.openxava.controller.*;
import org.openxava.model.meta.MetaModel;
import org.openxava.model.meta.MetaProperty;
import org.openxava.tab.Tab;
import org.openxava.util.XavaResources;
import org.openxava.view.View;

import com.openxava.naviox.Modules;

/**
 * Base class with common functionality for EntityTools and EntityModifyTools.
 * Provides shared methods for creating View and Tab instances with proper XavaPro permissions support.
 * 
 * @author Javier Paniza
 * @since 7.7
 */
public abstract class BaseEntityTools {
	
	private static Log log = LogFactory.getLog(BaseEntityTools.class);

	protected ModuleContext context;
	protected HttpSession session;
	protected String application;
	protected Map<String, Tab> tabs = new HashMap<>();
	protected Map<String, View> views = new HashMap<>();
	protected boolean refreshUINeeded = false;
	
	/**
	 * Constructor that receives the ModuleContext, HttpSession and application name.
	 * 
	 * @param context The ModuleContext to access session and application context
	 * @param session The HttpSession to assign to the manager
	 * @param application The application name
	 */
	public BaseEntityTools(ModuleContext context, HttpSession session, String application) {
		this.context = context;
		this.session = session;
		this.application = application;
	}
	
	/**
	 * Gets a Tab from the private map and creates it if it doesn't exist.
	 * 
	 * @param entity The entity name
	 * @return The Tab
	 */
	protected Tab getTab(String entity) {
		if (entity == null) {
			throw new IllegalArgumentException("Entity cannot be null.");
		}

		Tab tab = tabs.get(entity);
		if (tab == null) {
			checkEntityAvailable(entity);
			tab = new Tab();
			// This code is also in ModuleExecutor, should we refactor?
			ModuleManager manager = (ModuleManager) context.get(application, entity, "manager", "org.openxava.controller.ModuleManager");
			manager.setSession(session);
			log.debug("BaseEntityTools.getTab() application=" + application + ", entity=" + entity);
			manager.setApplicationName(application);
			manager.setModuleName(entity);
			tab.setModelName(manager.getModelName());
			if (tab.getTabName() == null) { 
				tab.setTabName(manager.getTabName());
			}
			tab.setModuleManager(manager); // In this point so the Tab.refine() is not done twice
			tab.setPropertiesNames("*");
			tabs.put(entity, tab);
		}
		tab.reset();
		return tab;
	}
	
	/**
	 * Gets a View from the private map and creates it if it doesn't exist.
	 * 
	 * @param module The module name
	 * @return The View
	 */
	protected View getView(String module) {
		View view = views.get(module);
		if (view == null) {
			checkEntityAvailable(module);
			view = new View();
			ModuleManager manager = (ModuleManager) context.get(application, module, "manager", "org.openxava.controller.ModuleManager");
			manager.setSession(session);
			manager.setApplicationName(application);
			manager.setModuleName(module);
			view.setModuleManager(manager);
			view.setModelName(manager.getModelName());
			view.setViewName(manager.getXavaViewName());
			view.setRequest(null);
			views.put(module, view);
		}
		return view;
	}
	
	protected void checkEntityAvailable(String entity) {
		Set<String> availableEntities = getAvailableEntityNames();
		if (!availableEntities.isEmpty() && !availableEntities.contains(entity)) {
			throw new SecurityException(XavaResources.getString("module_not_available_for_user", entity));
		}
	}
	
	/**
	 * Returns the set of entity names the current user has access to.
	 * Uses Modules from session to get the list.
	 * Excludes transient entities and removes duplicates.
	 * 
	 * @since 7.7.1
	 */
	protected Set<String> getAvailableEntityNames() {
		try {
			Modules modules = (Modules) session.getAttribute("modules");
			if (modules == null) {
				modules = new Modules();
				session.setAttribute("modules", modules);
			}
			List<MetaModule> allModules = modules.getAll(null);
			Set<String> result = new LinkedHashSet<>();
			for (MetaModule module : allModules) {
				String modelName = module.getModelName();
				if (modelName == null) continue;
				try {
					MetaComponent component = MetaComponent.get(modelName);
					if (component.isTransient()) {
						continue;
					}
				} catch (Exception ex) {
					// If we can't get the component, include it
				}
				result.add(modelName);
			}
			return result;
		} catch (Exception ex) {
			log.warn(XavaResources.getString("could_not_get_available_entities", ex.getMessage()));
			return Collections.emptySet();
		}
	}
	
	protected Map<String, Object> toMap(String json) {
		if (json == null || json.isBlank()) return Collections.emptyMap();
		return new JSONObject(json).toMap();
	}
	
	/**
	 * Parses a String value to the correct type for the property.
	 * Handles ISO date format (yyyy-MM-dd) as fallback for dates since LLMs typically use this format.
	 * 
	 * @since 8.1
	 */
	protected Object parseValue(MetaProperty metaProperty, String value) throws Exception {
		try {
			return metaProperty.parse(value);
		} catch (Exception ex) {
			// If standard parsing fails, try ISO format for date types
			Class<?> type = metaProperty.getType();
			if (java.time.LocalDate.class.isAssignableFrom(type)) {
				return java.time.LocalDate.parse(value); // ISO format yyyy-MM-dd
			}
			if (java.util.Date.class.isAssignableFrom(type)) {
				java.time.LocalDate localDate = java.time.LocalDate.parse(value);
				return java.sql.Date.valueOf(localDate);
			}
			throw ex;
		}
	}
	
	/**
	 * Result of filtering and converting values: the converted values and the skipped fields.
	 * 
	 * @since 8.1
	 */
	protected static class FilteredValues {
		public final Map<String, Object> values;
		public final List<String> skippedFields;
		
		public FilteredValues(Map<String, Object> values, List<String> skippedFields) {
			this.values = values;
			this.skippedFields = skippedFields;
		}
	}
	
	/**
	 * Filters out the members that are not in the view or are not editable, and converts
	 * the String values to the correct type using parseValue. Values that are maps
	 * (references) are not passed through parseValue.
	 * 
	 * @since 8.1
	 */
	protected FilteredValues filterAndConvertValues(View view, MetaModel metaModel, Map<String, Object> values) {
		Map<String, Object> editableValues = new HashMap<>();
		List<String> skippedFields = new ArrayList<>();
		// getMembersNamesWithHidden() also includes hidden members and the editable
		// properties of collection totals (e.g. taxPercentage in Invoice), both
		// legitimately editable from the module UI
		Map<String, Object> membersInView = view.getMembersNamesWithHidden();
		
		for (Map.Entry<String, Object> entry : values.entrySet()) {
			String propertyName = entry.getKey();
			
			// Collections are not supported: they are not editable properties
			if (metaModel.containsMetaCollection(propertyName)) {
				skippedFields.add(propertyName + " (collections not supported)");
				log.debug("[TOOL] filterAndConvertValues() - Skipping " + propertyName + ": collections not supported");
				continue;
			}
			
			// Check if property is in the view
			if (!membersInView.containsKey(propertyName)) {
				skippedFields.add(propertyName + " (not in view)");
				log.debug("[TOOL] filterAndConvertValues() - Skipping " + propertyName + ": not present in view");
				continue;
			}
			
			// Check if property is editable
			if (!view.isEditable(propertyName)) {
				skippedFields.add(propertyName + " (read-only)");
				log.debug("[TOOL] filterAndConvertValues() - Skipping " + propertyName + ": read-only field");
				continue;
			}
			
			editableValues.put(propertyName, entry.getValue());
		}
		
		// Convert String values to the correct type using parseValue
		Map<String, Object> convertedValues = new HashMap<>();
		for (Map.Entry<String, Object> entry : editableValues.entrySet()) {
			String propertyName = entry.getKey();
			Object value = entry.getValue();
			
			if (value instanceof String) {
				try {
					MetaProperty metaProperty = metaModel.getMetaProperty(propertyName);
					value = parseValue(metaProperty, (String) value);
				} catch (Exception ex) {
					// If parsing fails, keep the original value
					log.debug("[TOOL] filterAndConvertValues() - Could not parse property " + propertyName + ": " + ex.getMessage());
				}
			}
			
			log.debug("[TOOL] filterAndConvertValues() - Key: " + propertyName + 
				", Value: " + value + 
				", Class: " + (value != null ? value.getClass() : "null"));
			convertedValues.put(propertyName, value);
		}
		
		return new FilteredValues(convertedValues, skippedFields);
	}
	
	/**
	 * Returns true if a UI refresh is needed and resets the flag.
	 * 
	 * @since 8.1
	 */
	public boolean consumeRefreshUINeeded() {
		boolean result = refreshUINeeded;
		refreshUINeeded = false;
		return result;
	}
	
	/**
	 * Cleans the current window id so the module context reads the current module.
	 * 
	 * @since 8.1
	 */
	protected void setupWindowId() {
		context.cleanCurrentWindowId();
	}
	
	/**
	 * Returns the name of the module the user is currently viewing, or null if none.
	 * 
	 * @since 8.1
	 */
	protected String getCurrentModuleName() {
		setupWindowId();
		Modules modules = (Modules) session.getAttribute("modules");
		if (modules == null) return null;
		return modules.getCurrentModuleName();
	}
	
	/**
	 * Returns the ModuleManager of the module the user is currently viewing, or null if none.
	 * 
	 * @since 8.1
	 */
	protected ModuleManager getCurrentModuleManager() {
		String currentModuleName = getCurrentModuleName();
		if (currentModuleName == null) return null;
		return (ModuleManager) context.get(application, currentModuleName, "manager");
	}
	
	/**
	 * Updates the HTTP session (needed for each request in ChatServiceImpl).
	 * 
	 * @param session The HTTP session
	 */
	public void setSession(HttpSession session) {
		this.session = session;
	}
	
}
