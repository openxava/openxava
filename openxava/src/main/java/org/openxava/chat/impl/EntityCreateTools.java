package org.openxava.chat.impl;

import java.util.*;

import jakarta.servlet.http.HttpSession;

import org.apache.commons.logging.*;
import org.openxava.controller.*;
import org.openxava.jpa.XPersistence;
import org.openxava.model.MapFacade;
import org.openxava.model.meta.MetaModel;
import org.openxava.view.View;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * Tools for creating OpenXava entity data using LangChain4j.
 * Separated from EntityTools and EntityModifyTools to allow disabling data creation via configuration.
 * 
 * @author Javier Paniza
 * @since 8.1
 */
public class EntityCreateTools extends BaseEntityTools {
	
	private static Log log = LogFactory.getLog(EntityCreateTools.class);

	/**
	 * Constructor that receives the ModuleContext, HttpSession and application name.
	 * 
	 * @param context The ModuleContext to access session and application context
	 * @param session The HttpSession to assign to the manager
	 * @param application The application name
	 */
	public EntityCreateTools(ModuleContext context, HttpSession session, String application) {
		super(context, session, application);
	}
	
	/**
	 * Creates a new entity record with the given values.
	 * Default values are calculated automatically. Collections are not supported.
	 * 
	 * @param entity The entity name (e.g., "Customer", "Invoice", "Product")
	 * @param valuesJson A JSON object with the field names and their values
	 * @return A confirmation message with the created key or error description
	 */
	@Tool("Create a new record of an entity. Use this when the user asks to create/add a new customer, invoice, product, etc. The values parameter is a JSON object where keys are property names and values are the values to set. RULES: 1) For manual keys (like Customer.number) if the user does not provide the key, calculate the next one using findEntitiesByCondition or ask the user. 2) For generated keys (entities with an 'id' property, UUID or auto-increment), do NOT send the key. 3) For references use a nested JSON object with the hiddenKey of the referenced entity, e.g. {\"category\": {\"id\": \"abc123\"}}, obtained with findEntitiesByCondition. 4) Use ISO format yyyy-MM-dd for dates. 5) Do NOT send properties annotated with (has default value) unless the user specifies a value, they are calculated automatically. 6) When in doubt TRY the creation instead of asking: if a required property is missing, validation fails and you get an error telling exactly what is missing, then ask the user or fix it and retry. Only ask preventively for data with no default that the user clearly must decide (e.g. the customer of an invoice). Never invent data unless the user leaves the decision to you (e.g. 'your choice'). 7) Collections (like invoice details) are not supported; create the header record anyway and mention it.")
	public String createEntity(
			@P("The entity name, e.g. Customer, Invoice, Product") String entity, 
			@P("JSON object with property names and their values, e.g. {\"name\": \"New Name\", \"email\": \"new@email.com\"}") String valuesJson) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] createEntity(entity=" + entity + ", values=" + valuesJson + ") called");
		try {
			Map<String, Object> values = toMap(valuesJson);
			if (values == null) values = new HashMap<>();
			
			View view = getView(entity); // Also checks module access
			String modelName = view.getModelName();
			MetaModel metaModel = MetaModel.get(modelName);
			
			// Calculate default values
			view.setKeyEditable(true);
			view.reset();
			Map<String, Object> valuesToCreate = new HashMap<>();
			addNonEmptyValues(valuesToCreate, view.getValues());
			
			// LLM values have priority over default values
			addNonEmptyValues(valuesToCreate, values);
			
			// Filter out fields that are not editable or not present in the view, and convert values
			FilteredValues filtered = filterAndConvertValues(view, metaModel, valuesToCreate);
			Map<String, Object> convertedValues = filtered.values;
			List<String> skippedFields = filtered.skippedFields;
			
			Map<String, Object> key = MapFacade.createReturningKey(modelName, convertedValues);
			XPersistence.commit();
			
			refreshUIIfNeeded(modelName);
			
			String result = "Successfully created " + entity + " with key " + key;
			if (!skippedFields.isEmpty()) {
				result += ". Skipped fields: " + skippedFields;
			}
			log.debug("[TOOL] createEntity() returning: " + result);
			log.debug("[TOOL] createEntity() took " + (System.currentTimeMillis() - startTime) + " ms");
			return result;
		} catch (Exception ex) {
			XPersistence.rollback();
			log.error(ex.getMessage(), ex);
			String errorMessage = "ERROR creating " + entity + ": " + ex.getMessage();
			log.debug("[TOOL] createEntity() returning: " + errorMessage);
			log.debug("[TOOL] createEntity() took " + (System.currentTimeMillis() - startTime) + " ms");
			return errorMessage;
		}
	}
	
	/**
	 * Copies the non-empty values from source to target. Null values, empty strings
	 * and empty maps (references without key) are not copied.
	 */
	private void addNonEmptyValues(Map<String, Object> target, Map<String, Object> source) {
		for (Map.Entry<String, Object> entry : source.entrySet()) {
			Object value = entry.getValue();
			if (value == null) continue;
			if (value instanceof String && ((String) value).isEmpty()) continue;
			if (value instanceof Map && ((Map<?, ?>) value).isEmpty()) continue;
			if (value instanceof Collection && ((Collection<?>) value).isEmpty()) continue;
			target.put(entry.getKey(), value);
		}
	}
	
	/**
	 * Marks the UI for refresh only if the user is in list mode of a module
	 * whose model is the created entity. In detail mode or in a module of
	 * another entity the UI is not refreshed.
	 */
	private void refreshUIIfNeeded(String modelName) {
		try {
			ModuleManager manager = getCurrentModuleManager();
			if (manager == null) return;
			if (!manager.isListMode()) return;
			if (modelName.equals(manager.getModelName())) {
				refreshUINeeded = true;
			}
		} catch (Exception ex) {
			log.warn("Could not determine if UI refresh is needed: " + ex.getMessage());
		}
	}

}
