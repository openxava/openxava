package org.openxava.chat.impl;

import java.util.*;

import jakarta.servlet.http.HttpSession;

import org.apache.commons.logging.*;
import org.openxava.controller.*;
import org.openxava.model.MapFacade;
import org.openxava.model.meta.MetaModel;
import org.openxava.view.View;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * Tools for modifying OpenXava entity data using LangChain4j.
 * Separated from EntityTools to allow disabling data modification via configuration.
 * 
 * @author Javier Paniza
 * @since 7.7
 */
public class EntityModifyTools extends BaseEntityTools {
	
	private static Log log = LogFactory.getLog(EntityModifyTools.class);

	/**
	 * Constructor that receives the ModuleContext, HttpSession and application name.
	 * 
	 * @param context The ModuleContext to access session and application context
	 * @param session The HttpSession to assign to the manager
	 * @param application The application name
	 */
	public EntityModifyTools(ModuleContext context, HttpSession session, String application) {
		super(context, session, application);
	}
	
	/**
	 * Updates one or more fields of an entity.
	 * The key can be obtained from the hiddenKey field returned by findEntities methods.
	 * 
	 * @param entity The entity name (e.g., "Customer", "Invoice", "Product")
	 * @param key The entity key as a Map (obtained from hiddenKey)
	 * @param values A map with the field names and their new values
	 * @return A confirmation message or error description
	 */
	@Tool("Update one or more fields of an entity. Use this to modify data like changing a customer name, invoice date, or any other field. The key is obtained from the hiddenKey field returned by findFirst600Entities or findEntitiesByCondition. The values parameter is a map where keys are property names and values are the new values to set.")
	public String updateEntity(
			@P("The entity name, e.g. Customer, Invoice, Product") String entity, 
			@P("The entity key as a JSON object, exactly the hiddenKey field value, e.g. {\"number\": 10}") String keyJson,
			@P("JSON object with property names and their new values, e.g. {\"name\": \"New Name\", \"email\": \"new@email.com\"}") String valuesJson) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] updateEntity(entity=" + entity + ", key=" + keyJson + ", values=" + valuesJson + ") called");
		try {
			Map<String, Object> key = toMap(keyJson);
			Map<String, Object> values = toMap(valuesJson);
			if (key == null || key.isEmpty()) {
				return "ERROR: Key cannot be null or empty. Use hiddenKey from findFirst600Entities or findEntitiesByCondition.";
			}
			if (values == null || values.isEmpty()) {
				return "ERROR: Values cannot be null or empty. Specify at least one field to update.";
			}
			
			View view = getView(entity);
			String modelName = view.getModelName();
			MetaModel metaModel = MetaModel.get(modelName);
			
			// Filter out fields that are not editable or not present in the view, and convert values
			FilteredValues filtered = filterAndConvertValues(view, metaModel, values);
			Map<String, Object> convertedValues = filtered.values;
			List<String> skippedFields = filtered.skippedFields;
			
			if (convertedValues.isEmpty()) {
				String message = "ERROR: No editable fields to update.";
				if (!skippedFields.isEmpty()) {
					message += " Skipped fields: " + skippedFields;
				}
				log.debug("[TOOL] updateEntity() returning: " + message);
				return message;
			}
			
			MapFacade.setValues(modelName, key, convertedValues);
			
			// Mark that UI needs refresh
			refreshUINeeded = true;
			
			String result = "Successfully updated " + convertedValues.size() + " field(s) in " + entity + ": " + convertedValues.keySet();
			if (!skippedFields.isEmpty()) {
				result += ". Skipped fields: " + skippedFields;
			}
			log.debug("[TOOL] updateEntity() returning: " + result);
			log.debug("[TOOL] updateEntity() took " + (System.currentTimeMillis() - startTime) + " ms");
			return result;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			String errorMessage = "ERROR updating " + entity + ": " + ex.getMessage();
			log.debug("[TOOL] updateEntity() returning: " + errorMessage);
			log.debug("[TOOL] updateEntity() took " + (System.currentTimeMillis() - startTime) + " ms");
			return errorMessage;
		}
	}
	
}
