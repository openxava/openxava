package org.openxava.chat.impl;

import java.util.*;
import java.util.regex.*;

import org.apache.commons.logging.*;

import jakarta.servlet.http.HttpSession;

import org.openxava.chat.ChatReports;
import org.openxava.controller.*;
import org.openxava.jpa.XPersistence;
import org.openxava.util.Is;
import org.openxava.util.Messages;
import org.openxava.view.View;
import org.openxava.web.WebEditors;
import org.openxava.model.*;
import org.openxava.tab.Tab;
import org.openxava.tab.impl.IXTableModel;
import org.openxava.application.meta.MetaModule;
import org.openxava.component.MetaComponent;
import org.openxava.model.meta.MetaCollection;
import org.openxava.model.meta.MetaProperty;

import com.openxava.naviox.Modules;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * Generic tools for accessing OpenXava entity data using LangChain4j.
 * Works with any entity in any OpenXava application.
 *
 * @since 7.7
 * @author Javier Paniza
 */
public class EntityTools extends BaseEntityTools {
	
	private static Log log = LogFactory.getLog(EntityTools.class);

	// Threshold of 600 records for 128k window. 600 to be a multiple of 120.
	private final static int MAX_RECORDS = 600;
	
	private Map<String, String> pendingFilterValues = null;
	private List<PendingReport> pendingReports = null;
	
	/**
	 * Constructor that receives the ModuleContext, HttpSession and application name.
	 * 
	 * @param context The ModuleContext to access session and application context
	 * @param session The HttpSession to assign to the manager
	 * @param application The application name
	 */
	public EntityTools(ModuleContext context, HttpSession session, String application) {
		super(context, session, application);
	}
	
	/**
	 * Returns the list of available entities in the application.
	 * Only returns modules that the current user has permission to access.
	 * 
	 * @return A list of entity names the user can access
	 */
	@Tool("Get the list of available entities in the application. Use this when you need to know what data is available. Only returns entities the current user has permission to access.")
	public Collection<String> getAvailableEntities() {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] getAvailableEntities() called");
		try {
			Collection<String> entityNames = getAvailableEntityNames();
			
			log.debug("[TOOL] getAvailableEntities() returning: " + entityNames);
			log.debug("[TOOL] getAvailableEntities() took " + (System.currentTimeMillis() - startTime) + " ms");
			return entityNames;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			log.debug("[TOOL] getAvailableEntities() took " + (System.currentTimeMillis() - startTime) + " ms");
			throw ex;
		}
	}
	
	/**
	 * Returns the list of available properties for an entity.
	 * Use this to know which properties can be used in conditions.
	 * 
	 * @param entity The entity name (e.g., "Customer", "Invoice", "Product")
	 * @return A list of property names available for the entity
	 */
	@Tool("Get the list of available properties for an entity. Use this before building conditions to know which property names you can use wrapped in ${}. Each property may be annotated with (required) if it is mandatory and (has default value) if it is filled automatically when not specified on creation.")
	public List<String> getEntityProperties(
			@P("The entity name, e.g. Customer, Invoice, Product. Get valid names from getAvailableEntities()") String entity) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] getEntityProperties(entity=" + entity + ") called");
		try {
			Tab tab = getTab(entity);
			List<String> properties = new ArrayList<>();
			for (org.openxava.model.meta.MetaProperty p : tab.getMetaProperties()) {
				StringBuilder sb = new StringBuilder(p.getQualifiedName());
				if (p.isRequired()) sb.append(" (required)");
				if (p.hasDefaultValueCalculator()) sb.append(" (has default value)");
				properties.add(sb.toString());
			}
			log.debug("[TOOL] getEntityProperties(entity=" + entity + ") returning: " + properties);
			log.debug("[TOOL] getEntityProperties() took " + (System.currentTimeMillis() - startTime) + " ms");
			return properties;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			log.debug("[TOOL] getEntityProperties() took " + (System.currentTimeMillis() - startTime) + " ms");
			throw ex;
		}
	}
	
	/**
	 * Returns the list of collections for an entity with their properties.
	 * Use this to know which collections an entity has and what properties each collection contains.
	 * Collections cannot be used in conditions, only to understand the entity structure.
	 * 
	 * @param entity The entity name (e.g., "Customer", "Invoice", "Product")
	 * @return A map where keys are collection names and values are lists of property names in each collection
	 */
	@Tool("Get the collections of an entity with their properties. Use this to understand the entity structure and know what related data exists. IMPORTANT: Collections CANNOT be used in conditions for findEntitiesByCondition, they are only for understanding the data model. To get collection data use getEntityDetails with the hiddenKey of a specific record.")
	public Map<String, List<String>> getEntityCollections(
			@P("The entity name, e.g. Customer, Invoice, Product. Get valid names from getAvailableEntities()") String entity) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] getEntityCollections(entity=" + entity + ") called");
		try {
			View view = getView(entity);
			Map<String, List<String>> collections = new LinkedHashMap<>();
			for (MetaCollection metaCollection : view.getMetaModel().getMetaCollections()) {
				String collectionName = metaCollection.getName();
				List<String> collectionProperties = new ArrayList<>();
				for (org.openxava.model.meta.MetaProperty p : metaCollection.getMetaReference().getMetaModelReferenced().getMetaProperties()) {
					collectionProperties.add(p.getName());
				}
				collections.put(collectionName, collectionProperties);
			}
			log.debug("[TOOL] getEntityCollections(entity=" + entity + ") returning: " + collections);
			log.debug("[TOOL] getEntityCollections() took " + (System.currentTimeMillis() - startTime) + " ms");
			return collections;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			log.debug("[TOOL] getEntityCollections() took " + (System.currentTimeMillis() - startTime) + " ms");
			throw ex;
		}
	}
	
	/**
	 * Returns the total number of records in an entity.
	 * 
	 * @param entity The entity name (e.g., "Customer", "Invoice", "Product")
	 * @return The count of records in the entity
	 */
	@Tool("Get the total number of records in an entity. Specify the entity name like Customer, Invoice, or Product.")
	public long getEntityCount(
			@P("The entity name, e.g. Customer, Invoice, Product. Get valid names from getAvailableEntities()") String entity) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] getEntityCount(entity=" + entity + ") called");
		try {
			long result = getTab(entity).getTotalSize();
			log.debug("[TOOL] getEntityCount(entity=" + entity + ") returning: " + result);
			log.debug("[TOOL] getEntityCount() took " + (System.currentTimeMillis() - startTime) + " ms");
			return result;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			log.debug("[TOOL] getEntityCount() took " + (System.currentTimeMillis() - startTime) + " ms");
			throw ex;
		}
	}
	
	/**
	 * Returns the first 600 records from an entity.
	 * 
	 * @param entity The entity name (e.g., "Customer", "Invoice", "Product")
	 * @return A list with up to 600 records
	 */
	@Tool("Get the first 600 records from an entity. IMPORTANT: First call getAvailableEntities() to get valid entity names. Use this for small entities or to get a sample. For large entities use findEntitiesByCondition to filter results. Don't show hiddenKey to the user.")
	public List<Map<String, Object>> findFirst600Entities(
			@P("The entity name, e.g. Customer, Invoice, Product. Get valid names from getAvailableEntities()") String entity) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] findFirst600Entities(entity=" + entity + ") called");
		List<Map<String, Object>> result = findEntities(entity, null);
		log.debug("[TOOL] findFirst600Entities() took " + (System.currentTimeMillis() - startTime) + " ms");
		return result;
	}
	
	/**
	 * Returns records from an entity that match a SQL-style condition.
	 * The condition uses property names wrapped in ${}, e.g., "${name} = 'John'" or "${price} > 100".
	 * 
	 * @param entity The entity name (e.g., "Customer", "Invoice", "Product")
	 * @param condition SQL-style condition with property names in ${}, e.g., "${status} = 'active' AND ${amount} > 1000"
	 * @return A list of records matching the condition (up to 600)
	 */
	@Tool("Get records from an entity and return data in the chat. Use this when the user ASKS FOR SPECIFIC DATA (e.g., 'give me the address of customer 2', 'what is the price of product X', 'tell me the total of invoice Y'). Also use this to access collection data by getting the hiddenKey first, then calling getEntityDetails. For simply DISPLAYING/FILTERING the list in the UI without returning data, use filterList instead. Specify the entity name and a SQL-style condition where property names are wrapped in ${}, like: ${name} = 'John' or ${price} > 100. For partial text matching use LIKE with %, e.g. ${description} LIKE '%BMW%'. NEVER use 'contains' - it is not valid SQL/JPQL. Returns up to 600 records. Don't show hiddenKey to the user.")
	public List<Map<String, Object>> findEntitiesByCondition(
			@P("The entity name, e.g. Customer, Invoice, Product. Get valid names from getAvailableEntities()") String entity, 
			@P("SQL-style condition with property names in ${}, e.g. ${name} = 'John' or ${description} LIKE '%BMW%'. Use LIKE with % for partial matching, NEVER use 'contains'.") String condition) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] findEntitiesByCondition(entity=" + entity + ", condition=" + condition + ") called");
		List<Map<String, Object>> result = findEntities(entity, condition);
		log.debug("[TOOL] findEntitiesByCondition() took " + (System.currentTimeMillis() - startTime) + " ms");
		return result;
	}
	
	private List<Map<String, Object>> findEntities(String entity, String condition) {
		try {
			Tab tab = getTab(entity);
			condition = normalizeCondition(condition, tab);
			String originalBaseCondition = tab.getBaseCondition();
			tab.setBaseCondition(condition);
			List<Map<String, Object>> records = new ArrayList<>();
			
			// TODO Optimize to load the first 600 records at once
			try {
				IXTableModel tableModel = tab.getTableModel();
				if (tableModel.getTotalSize() < 0) {
					XPersistence.rollback();
					throw new IllegalArgumentException("ERROR: Invalid condition: " + condition + ". The query failed, so it is unknown whether there are matching records. Check that the property names exist and that the values match the property types.");
				}
				int columnCount = tableModel.getColumnCount();
				
				for (int row = 0; row < tableModel.getRowCount() && row < MAX_RECORDS; row++) {
					Map<String, Object> record = new HashMap<>();				
					for (int col = 0; col < columnCount; col++) {
						String columnName = tab.getMetaProperty(col).getQualifiedName();
						Object value = tableModel.getValueAt(row, col);
						record.put(columnName, value);
					}
					try {
						record.put("hiddenKey", tableModel.getObjectAt(row));
					} catch (FinderException ex) {
						log.warn(ex.getMessage(), ex); // TODO Handle this better
					}
					records.add(record);
				}
			}
			finally {
				tab.setBaseCondition(originalBaseCondition); // The tab is cached and reused by other tools, so restore its condition
			}
			
			log.debug("[TOOL] findEntities(entity=" + entity + ") returning " + records.size() + " records");
			return records;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			throw ex;
		}
	}
	
	/**
	 * Returns the details of an entity given its key.
	 * The key can be obtained from the hiddenKey field returned by findEntities methods.
	 * 
	 * @param entity The entity name (e.g., "Customer", "Invoice", "Product")
	 * @param key The entity key as a Map (obtained from hiddenKey)
	 * @return A map with all the entity details
	 */
	@SuppressWarnings("unchecked")
	@Tool("Get the details of an entity given its key. The key is obtained from the hiddenKey field returned by findFirst600Entities or findEntitiesByCondition. Use this to get complete information about a specific record.")
	public Map<String, Object> getEntityDetails(
			@P("The entity name, e.g. Customer, Invoice, Product") String entity, 
			@P("The entity key as a JSON object, exactly the hiddenKey field value, e.g. {\"number\": 10}") String keyJson) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] getEntityDetails(entity=" + entity + ", key=" + keyJson + ") called");
		try {
			Map<String, Object> key = toMap(keyJson);
			View view = getView(entity);
			Map<String, Object> result = MapFacade.getValues(view.getModelName(), key, view.getMembersNames());
			log.debug("[TOOL] getEntityDetails(entity=" + entity + ") returning: " + result);
			log.debug("[TOOL] getEntityDetails() took " + (System.currentTimeMillis() - startTime) + " ms");
			return result;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			log.debug("[TOOL] getEntityDetails() took " + (System.currentTimeMillis() - startTime) + " ms");
			throw new RuntimeException(ex);
		}
	}
	
	
	
	/**
	 * Returns the pending filter values and clears them.
	 * The keys are in the format "conditionValue___N" for JavaScript.
	 */
	public Map<String, String> consumePendingFilterValues() {
		Map<String, String> result = pendingFilterValues;
		pendingFilterValues = null;
		return result;
	}
	
	public String getCurrentModuleContext() {
		try {
			setupWindowId();
			Modules modules = (Modules) session.getAttribute("modules");
			if (modules == null) return null;
			String currentModuleName = modules.getCurrentModuleName();
			if (currentModuleName == null) return null;
			ModuleManager manager = (ModuleManager) context.get(application, currentModuleName, "manager");
			String mode = manager.isDetailMode() ? "detail" : "list";
			StringBuilder sb = new StringBuilder("[Context: today is ");
			sb.append(java.time.LocalDate.now()); // ISO format yyyy-MM-dd
			sb.append(". The user is currently viewing the ").append(currentModuleName);
			sb.append(" module in ").append(mode).append(" mode");
			if ("list".equals(mode)) {
				Tab tab = (Tab) context.get(application, currentModuleName, "xava_tab");
				if (tab != null) {
					String orderBy = tab.getOrderBy();
					if (orderBy == null) {
						sb.append(", ordered by the default order");
					}
					else {
						sb.append(", ordered by ").append(orderBy);
						sb.append(tab.isOrderDescending(orderBy) ? " descending" : " ascending");
					}
				}
			}
			sb.append("]");
			return sb.toString();
		} catch (Exception ex) {
			log.warn(ex.getMessage(), ex);
			return null;
		}
	}
	
	/**
	 * Filters the list of the current module by setting condition values for the filterable properties.
	 * 
	 * @param entity The entity name the user is asking about
	 * @param valuesJson JSON object with property names and their filter values
	 * @param comparatorsJson JSON object with property names and their comparators (optional)
	 * @return A confirmation message or error description
	 */
	@Tool("Filter the visible list in the UI. Use this ONLY when the user wants to VISUALIZE/DISPLAY data in the list (e.g., 'show me customers from Madrid', 'display invoices from 2024', 'filter products by category'). This tool updates the UI but does NOT return data. If the user ASKS FOR SPECIFIC DATA to answer in the chat (e.g., 'give me the address', 'what is the price', 'tell me the total'), use findEntitiesByCondition instead to get the data. Before calling, use getEntityProperties to get the exact property names. If the entity does not match the current module or user is in detail mode, this tool will fail. IMPORTANT: For date values, ALWAYS use ISO format yyyy-MM-dd (e.g., 2024-08-13). Available comparators: For numbers/dates: eq (=, default), ne (<>), gt (>), lt (<), ge (>=), le (<=). For strings: contains (default), starts, ends, not_contains, empty, not_empty. For dates also: year, month, year_month. To clear the filter, call with empty JSON objects {}. This tool does NOT change the list order: to sort the list use orderList.")
	public String filterList(
			@P("The entity the user is asking about, e.g. Invoice, Customer, Product") String entity,
			@P("JSON object with property names and their filter values, e.g. {\"year\": \"2023\", \"amount\": \"60000\"}. Use {} to clear the filter.") String valuesJson,
			@P("JSON object with property names and their comparators, e.g. {\"amount\": \"gt\"} for greater than. Optional, use {} for defaults: 'eq' for numbers, 'contains' for strings.") String comparatorsJson) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] filterList(entity=" + entity + ", values=" + valuesJson + ", comparators=" + comparatorsJson + ") called");
		try {
			Map<String, String> values = toStringMap(valuesJson);
			Map<String, String> comparators = toStringMap(comparatorsJson);
			
			CurrentModuleTab currentModuleTab = validateCurrentModuleListAccess(entity, "filter");
			if (currentModuleTab.error != null) return currentModuleTab.error;
			Tab tab = currentModuleTab.tab;
			String currentModuleName = currentModuleTab.moduleName;
			
			List<MetaProperty> filterableProperties = tab.getMetaPropertiesNotCalculated();
			int propertyCount = filterableProperties.size();
			
			// Check if all requested filter properties are visible in the list
			if (values != null && !values.isEmpty()) {
				Set<String> visiblePropertyNames = new HashSet<>();
				for (MetaProperty mp : filterableProperties) {
					visiblePropertyNames.add(mp.getQualifiedName());
				}
				for (String requestedProperty : values.keySet()) {
					if (!visiblePropertyNames.contains(requestedProperty)) {
						log.debug("[DEBUG] Property '" + requestedProperty + "' is not visible in the list columns");
						return "ERROR: Cannot filter. The property '" + requestedProperty + "' is not a visible column in the list. Use findEntitiesByCondition to return data in the chat instead.";
					}
				}
			}
			
			// Build the filter values map for JavaScript
			pendingFilterValues = new LinkedHashMap<>();
			for (int i = 0; i < propertyCount; i++) {
				MetaProperty prop = filterableProperties.get(i);
				String propertyName = prop.getQualifiedName();
				
				String value = values != null ? values.get(propertyName) : null;
				log.debug("[DEBUG] Processing property: " + propertyName + ", value: " + value);
				
				// Resolve the comparator first, because it affects the expected value format
				String comparator = comparators != null ? comparators.get(propertyName) : null;
				String comparatorValue = null;
				if (comparator != null && !comparator.isEmpty()) {
					comparatorValue = mapComparator(comparator);
					if (!(isDate(prop) && prop.isDateType()) && (Tab.YEAR_COMPARATOR.equals(comparatorValue) ||
							Tab.MONTH_COMPARATOR.equals(comparatorValue) ||
							Tab.YEAR_MONTH_COMPARATOR.equals(comparatorValue))) {
						log.debug("[DEBUG] Ignoring comparator " + comparatorValue + " for non-date property " + propertyName);
						comparatorValue = null; // These comparators only exist for date properties
					}
				}
				
				// Convert date values from yyyy-MM-dd to the format expected by the filter
				if (value != null && !value.isEmpty() && prop.isDateType()) {
					// TODO Move this to a method
					try {
						java.time.LocalDate localDate = java.time.LocalDate.parse(value); // ISO format yyyy-MM-dd
						if (Tab.MONTH_COMPARATOR.equals(comparatorValue)) {
							value = String.valueOf(localDate.getMonthValue()); // month_comparator expects just the month number
						}
						else if (Tab.YEAR_COMPARATOR.equals(comparatorValue)) {
							value = String.valueOf(localDate.getYear()); // year_comparator expects just the year number
						}
						else if (Tab.YEAR_MONTH_COMPARATOR.equals(comparatorValue)) {
							value = localDate.getYear() + "/" + localDate.getMonthValue(); // year first, then month
						}
						else {
							Class<?> type = prop.getType();
							log.debug("[DEBUG] Current locale: " + org.openxava.util.Locales.getCurrent());
							if (java.time.LocalDate.class.isAssignableFrom(type)) {
								value = WebEditors.format(null, prop, localDate, new Messages(), currentModuleName, true);
							} else {
								java.util.Date utilDate = java.sql.Date.valueOf(localDate);
								value = WebEditors.format(null, prop, utilDate, new Messages(), currentModuleName, true);
							}
							log.debug("[DEBUG] Converted date to UI format: " + value);
						}
					} catch (Exception e) {
						log.debug("[DEBUG] Could not parse date: " + value + ", error: " + e.getMessage());
					}
				}
				
				pendingFilterValues.put("conditionValue___" + i, value != null ? value : "");
				
				if (comparatorValue != null) {
					pendingFilterValues.put("conditionComparator___" + i, comparatorValue);
				}
			}
			
			String result;
			if (values == null || values.isEmpty()) {
				result = "Filter cleared for " + currentModuleName + ". Showing all records.";
			} else {
				result = "Filter applied to " + currentModuleName + " with values: " + values + (comparators != null && !comparators.isEmpty() ? " and comparators: " + comparators : "");
			}
			log.debug("[TOOL] filterList() returning: " + result);
			log.debug("[TOOL] filterList() took " + (System.currentTimeMillis() - startTime) + " ms");
			return result;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			String errorMessage = "ERROR filtering list: " + ex.getMessage();
			log.debug("[TOOL] filterList() returning: " + errorMessage);
			log.debug("[TOOL] filterList() took " + (System.currentTimeMillis() - startTime) + " ms");
			return errorMessage;
		}
	}
	
	/**
	 * Sorts the visible list in the UI by a property, or clears the sorting.
	 * 
	 * @param entity The entity name the user is asking about
	 * @param property The property to sort by, or empty to clear the sorting
	 * @param descending true for descending order, false for ascending
	 * @return A confirmation message or error description
	 */
	@Tool("Sort the visible list in the UI. Use this when the user wants to ORDER/SORT the list displayed in the current module (e.g., 'sort by name', 'order the invoices by date descending', 'show all sorted descending'). This tool updates the UI but does NOT return data. Before calling, use getEntityProperties to get the exact property names. The property must be a visible column of the list. If the user does not specify a property, use the property of the current order shown in the context. For 'latest', 'recent' or 'newest' use descending order by the date property; use the today's date from the context for relative periods (e.g. 'last month'). If the entity does not match the current module or the user is in detail mode, this tool will fail. This tool does NOT filter: only when the user asks to sort AND in the same request asks to filter or to show all records, call filterList as well (with {} for all records).")
	public String orderList(
			@P("The entity the user is asking about, e.g. Invoice, Customer, Product") String entity,
			@P("The property to sort by, e.g. name, date, total. Use exact names from getEntityProperties. Use an empty string to remove the sorting and go back to the default order.") String property,
			@P("true for descending order, false for ascending order") boolean descending) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] orderList(entity=" + entity + ", property=" + property + ", descending=" + descending + ") called");
		try {
			CurrentModuleTab currentModuleTab = validateCurrentModuleListAccess(entity, "sort");
			if (currentModuleTab.error != null) return currentModuleTab.error;
			Tab tab = currentModuleTab.tab;
			String currentModuleName = currentModuleTab.moduleName;
			
			String result;
			if (property == null || property.isBlank()) {
				tab.clearOrder();
				result = "Sorting removed for " + currentModuleName + ". Back to the default order.";
			}
			else {
				String orderError = validateAndApplyOrder(tab, property, descending);
				if (orderError != null) return orderError;
				result = "List of " + currentModuleName + " sorted by " + property + (descending ? " descending" : " ascending") + ".";
			}
			refreshUINeeded = true;
			log.debug("[TOOL] orderList() returning: " + result);
			log.debug("[TOOL] orderList() took " + (System.currentTimeMillis() - startTime) + " ms");
			return result;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			String errorMessage = "ERROR sorting list: " + ex.getMessage();
			log.debug("[TOOL] orderList() returning: " + errorMessage);
			log.debug("[TOOL] orderList() took " + (System.currentTimeMillis() - startTime) + " ms");
			return errorMessage;
		}
	}
	
	/**
	 * Generates a PDF or Excel report and registers it so the user gets a download link.
	 * 
	 * @param entity The entity name the user is asking about
	 * @param format pdf or excel, pdf if empty
	 * @param condition SQL-style condition, or empty for the list as the user sees it
	 * @param orderBy Property to sort by, or empty for the current/default order
	 * @param descending true for descending order
	 * @return A confirmation message or error description
	 */
	@Tool("Generate a PDF or Excel report. Use this when the user asks for a report, PDF, Excel, spreadsheet, export or download of entity data. If the data is the visible list of the current module, use an empty condition so the report matches exactly what the user sees (filter, order, columns). If the data comes from the conversation, use the same condition you would use in findEntitiesByCondition. Generate directly, WITHOUT asking for confirmation. The download link is shown to the user automatically below your answer: NEVER write any link or URL yourself. Use pdf format if the user does not specify one.")
	public String generateReport(
			@P("The entity, e.g. Invoice, Customer, Product") String entity,
			@P("pdf or excel. Use pdf if the user does not specify a format") String format,
			@P("SQL-style condition with ${property} as in findEntitiesByCondition. Empty string for the list as the user sees it in the current module, or all records otherwise") String condition,
			@P("Property to sort by, or empty string for the current/default order") String orderBy,
			@P("true for descending order") boolean descending) {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] generateReport(entity=" + entity + ", format=" + format + ", condition=" + condition + ", orderBy=" + orderBy + ", descending=" + descending + ") called");
		try {
			// Validate format
			boolean excel = false;
			if (!Is.emptyString(format)) {
				String f = format.trim().toLowerCase();
				if (f.equals("excel") || f.equals("xls")) excel = true;
				else if (!f.equals("pdf")) {
					return "ERROR: Invalid format '" + format + "'. Valid formats are pdf and excel.";
				}
			}
			
			Tab tab = createListTab(entity, condition, "generate a report");
			
			// Apply the requested order
			if (!Is.emptyString(orderBy)) {
				String orderError = validateAndApplyOrder(tab, orderBy, descending);
				if (orderError != null) return orderError;
			}
			
			// Check the data before registering
			int totalSize = tab.getTableModel().getTotalSize();
			if (totalSize < 0) {
				XPersistence.rollback();
				return "ERROR: Invalid condition: " + condition + ". The query failed, so it is unknown whether there are matching records. Check that the property names exist and that the values match the property types.";
			}
			if (totalSize == 0) {
				return "No records match the condition, so no report was generated. Tell the user there is no data for the report.";
			}
			
			String id = ChatReports.register(session, tab);
			String title = tab.getTitle();
			if (pendingReports == null) pendingReports = new ArrayList<>();
			pendingReports.add(new PendingReport(id, excel, title));
			
			String result = "Report generated: " + title + (excel ? ".xls" : ".pdf") + " (" + totalSize + " records). The download link is shown to the user automatically below your answer. Do not write any link or URL.";
			log.debug("[TOOL] generateReport() returning: " + result);
			log.debug("[TOOL] generateReport() took " + (System.currentTimeMillis() - startTime) + " ms");
			return result;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			String errorMessage = "ERROR generating report: " + ex.getMessage();
			log.debug("[TOOL] generateReport() returning: " + errorMessage);
			log.debug("[TOOL] generateReport() took " + (System.currentTimeMillis() - startTime) + " ms");
			return errorMessage;
		}
	}
	
	/**
	 * Returns a tab with the records for the condition. With an empty condition it
	 * is a clone of the list the user is viewing, if it is of the requested entity,
	 * or all records otherwise.
	 * 
	 * @since 8.1
	 */
	Tab createListTab(String entity, String condition, String action) {
		boolean emptyCondition = Is.emptyString(condition);
		
		// Path 1a: clone the tab of the current module, so we get the list
		// exactly as the user sees it (filter, order, columns)
		if (emptyCondition) {
			CurrentModuleTab currentModuleTab = validateCurrentModuleListAccess(entity, action);
			if (currentModuleTab.error == null) {
				Tab tab = currentModuleTab.tab.clone();
				tab.deselectAll();
				return tab;
			}
		}
		
		// Path 1b: a new tab with the default list columns
		Tab tab = createNewListTab(entity);
		if (!emptyCondition) {
			tab.setBaseCondition(normalizeCondition(condition, tab));
		}
		return tab;
	}
	
	/**
	 * Creates a new tab with the default list columns.
	 * It is never the cached tab of the tools, to avoid condition contamination.
	 */
	private Tab createNewListTab(String entity) {
		checkEntityAvailable(entity);
		Tab tab = new Tab(true);
		ModuleManager manager = (ModuleManager) context.get(application, entity, "manager", "org.openxava.controller.ModuleManager");
		manager.setSession(session);
		manager.setApplicationName(application);
		manager.setModuleName(entity);
		tab.setModelName(manager.getModelName());
		if (tab.getTabName() == null) {
			tab.setTabName(manager.getTabName());
		}
		tab.setModuleManager(manager);
		return tab;
	}
	
	/**
	 * A report generated during the current turn, pending to be shown as a card in the chat.
	 */
	public static class PendingReport {
		public final String id;
		public final boolean excel;
		public final String title;
		
		public PendingReport(String id, boolean excel, String title) {
			this.id = id;
			this.excel = excel;
			this.title = title;
		}
	}
	
	/**
	 * Returns the pending reports and clears them.
	 */
	public List<PendingReport> consumePendingReports() {
		List<PendingReport> result = pendingReports;
		pendingReports = null;
		return result;
	}
	
	/**
	 * Validates that the property can be used to sort the tab and applies the order.
	 * 
	 * @return An error message, or null if the order was applied
	 */
	private String validateAndApplyOrder(Tab tab, String property, boolean descending) {
		if (!Is.emptyString(tab.getGroupBy())) {
			return "ERROR: Cannot sort. The list is grouped, sorting is not available for grouped lists.";
		}
		MetaProperty metaProperty = null;
		for (MetaProperty mp : tab.getMetaProperties()) {
			if (mp.getQualifiedName().equals(property)) {
				metaProperty = mp;
				break;
			}
		}
		if (metaProperty == null) {
			log.debug("[DEBUG] Property '" + property + "' is not visible in the list columns");
			return "ERROR: Cannot sort. The property '" + property + "' is not a visible column in the list. Only visible columns can be used for sorting.";
		}
		if (!tab.isOrderCapable(metaProperty)) {
			log.debug("[DEBUG] Property '" + property + "' is not sortable");
			return "ERROR: Cannot sort. The property '" + property + "' cannot be used for sorting.";
		}
		tab.orderBy(property, descending);
		return null;
	}
	
	/**
	 * Validates that the user is viewing the list of the module for the requested entity
	 * and returns its tab. Used by filterList and orderList.
	 */
	private CurrentModuleTab validateCurrentModuleListAccess(String entity, String action) {
		CurrentModuleTab result = new CurrentModuleTab();
		setupWindowId();
		
		Modules modules = (Modules) session.getAttribute("modules");
		if (modules == null) {
			result.error = "ERROR: No modules available in session.";
			return result;
		}
		
		String currentModuleName = modules.getCurrentModuleName();
		if (currentModuleName == null) {
			log.debug("[DEBUG] No current module selected");
			result.error = "ERROR: No current module selected.";
			return result;
		}

		// Check if the requested entity matches the current module
		if (entity != null && !entity.equalsIgnoreCase(currentModuleName)) {
			log.debug("[DEBUG] Entity mismatch - current: " + currentModuleName + ", requested: " + entity);
			result.error = "ERROR: Cannot " + action + ". The user is viewing '" + currentModuleName + "' but asked about '" + entity + "'. Use findEntitiesByCondition to get data from a different entity.";
			return result;
		}

		// Check if the user is in list mode (not detail mode)
		ModuleManager manager = (ModuleManager) context.get(application, currentModuleName, "manager");
		if (manager != null && !manager.isListMode()) {
			log.debug("[DEBUG] User is in detail mode, not list mode");
			result.error = "ERROR: Cannot " + action + ". The user is in detail mode, not viewing the list. Use findEntitiesByCondition to return data in the chat.";
			return result;
		}

		Tab tab = (Tab) context.get(application, currentModuleName, "xava_tab");
		if (tab == null) {
			log.debug("[DEBUG] No tab available for module: " + currentModuleName);
			result.error = "ERROR: No tab available for module " + currentModuleName;
			return result;
		}
		
		result.tab = tab;
		result.moduleName = currentModuleName;
		return result;
	}
	
	private static class CurrentModuleTab {
		Tab tab;
		String moduleName;
		String error;
	}
	
	private Map<String, String> toStringMap(String json) {
		Map<String, String> result = new LinkedHashMap<>();
		for (Map.Entry<String, Object> entry : toMap(json).entrySet()) {
			if (entry.getValue() != null) result.put(entry.getKey(), entry.getValue().toString());
		}
		return result;
	}
	
	private String mapComparator(String comparator) {
		if (comparator == null) return null;
		switch (comparator.toLowerCase()) {
			case "eq": case "=": case "equals": return "eq_comparator";
			case "ne": case "<>": case "!=": case "not_equals": return "ne_comparator";
			case "gt": case ">": case "greater": case "greater_than": return "gt_comparator";
			case "lt": case "<": case "less": case "less_than": return "lt_comparator";
			case "ge": case ">=": case "greater_or_equal": return "ge_comparator";
			case "le": case "<=": case "less_or_equal": return "le_comparator";
			case "contains": return "contains_comparator";
			case "starts": case "starts_with": return "starts_comparator";
			case "ends": case "ends_with": return "ends_comparator";
			case "not_contains": return "not_contains_comparator";
			case "empty": case "is_empty": return "empty_comparator";
			case "not_empty": case "is_not_empty": return "not_empty_comparator";
			case "range": case "between": return "range_comparator";
			case "in": case "in_group": return "in_comparator";
			case "not_in": case "not_in_group": return "not_in_comparator";
			case "year": case "year_equals": return "year_comparator";
			case "month": case "month_equals": return "month_comparator";
			case "year_month": return "year_month_comparator";
			default: return null;
		}
	}
	
	/**
	 * Returns information about the entity currently being displayed in detail mode.
	 * This allows the LLM to know which record the user is viewing/editing,
	 * so the user can say things like "change the address of the current record".
	 * 
	 * @return A map with "entity" (module name) and "key" (the entity key), or null if not in detail mode
	 */
	@Tool("Get the module (entity) the user is currently viewing. Use this to determine if filterList should be used instead of findEntitiesByCondition. Returns the module name that the user is currently on.")
	public String getCurrentModule() {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] getCurrentModule() called");
		try {
			setupWindowId();
			
			Modules modules = (Modules) session.getAttribute("modules");
			if (modules == null) return null;
			
			String currentModuleName = modules.getCurrentModuleName();
			log.debug("[TOOL] getCurrentModule() returning: " + currentModuleName);
			log.debug("[TOOL] getCurrentModule() took " + (System.currentTimeMillis() - startTime) + " ms");
			return currentModuleName;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			log.debug("[TOOL] getCurrentModule() took " + (System.currentTimeMillis() - startTime) + " ms");
			return null;
		}
	}
	
	/**
	 * Returns information about the entity currently being displayed in detail mode.
	 * This allows the LLM to know which record the user is viewing/editing,
	 * so the user can say things like "change the address of the current record".
	 * 
	 * @return A map with "entity" (module name) and "key" (the entity key), or null if not in detail mode
	 */
	@Tool("Get the entity currently being displayed or edited in detail mode. Use this when the user refers to 'current record', 'this record', or similar. Returns the entity name and key that can be used with getEntityDetails or updateEntity. Returns null if the user is not viewing a specific record in detail mode.")
	public Map<String, Object> getCurrentDisplayedEntity() {
		long startTime = System.currentTimeMillis();
		log.debug("[TOOL] getCurrentDisplayedEntity() called");
		try {
			setupWindowId();
			
			Modules modules = (Modules) session.getAttribute("modules");
			if (modules == null) return null;
			
			String currentModuleName = modules.getCurrentModuleName();
			if (currentModuleName == null) return null;
			
			ModuleManager manager = (ModuleManager) context.get(application, currentModuleName, "manager");
			if (!manager.isDetailMode()) return null;
			
			View view = (View) context.get(application, currentModuleName, "xava_view");
			if (view == null) return null;
			
			Map<String, Object> keyValues = view.getKeyValues();
			if (keyValues == null || keyValues.isEmpty()) return null;
			
			Map<String, Object> result = new HashMap<>();
			result.put("entity", currentModuleName);
			result.put("key", keyValues);
			log.debug("[TOOL] getCurrentDisplayedEntity() returning: " + result);
			log.debug("[TOOL] getCurrentDisplayedEntity() took " + (System.currentTimeMillis() - startTime) + " ms");
			return result;
		} catch (Exception ex) {
			log.error(ex.getMessage(), ex);
			log.debug("[TOOL] getCurrentDisplayedEntity() took " + (System.currentTimeMillis() - startTime) + " ms");
			return null;
		}
	}
	
	/**
	 * Normalizes a condition string so quoted literals for numeric or boolean
	 * properties are unquoted. This avoids Hibernate 7 type mismatch errors
	 * when comparing Integer, Long, BigDecimal, etc. with string literals.
	 */
	private String normalizeCondition(String condition, Tab tab) {
		if (condition == null || !condition.contains("'")) return condition;
		Pattern propertyPattern = Pattern.compile("\\$\\{([^}]+)\\}");
		Matcher m = propertyPattern.matcher(condition);
		while (m.find()) {
			String property = m.group(1);
			try {
				MetaProperty metaProperty = tab.getMetaTab().getMetaModel().getMetaProperty(property);
				if (metaProperty.isNumber() || isBoolean(metaProperty)) {
					condition = removeQuotesForProperty(condition, property);
				}
				else if (isDate(metaProperty)) {
					condition = toDateLiteralsForProperty(condition, property, metaProperty.isDateTimeType());
				}
				else if (String.class.equals(metaProperty.getType())) {
					condition = ignoreCaseInLikeForProperty(condition, property);
				}
			} catch (Exception ex) {
				// Unknown property, leave condition unchanged
			}
		}
		return condition;
	}
	
	private boolean isDate(MetaProperty p) {
		Class<?> type = p.getType();
		return type != null && (java.util.Date.class.isAssignableFrom(type) || 
			java.time.LocalDate.class.equals(type) || 
			java.time.LocalDateTime.class.equals(type) || 
			java.util.Calendar.class.isAssignableFrom(type));
	}
	
	private boolean isBoolean(MetaProperty p) {
		Class<?> type = p.getType();
		return type != null && (boolean.class.equals(type) || Boolean.class.equals(type));
	}
	
	private String ignoreCaseInLikeForProperty(String condition, String property) {
		String regex = "(\\$\\{" + Pattern.quote(property) + "\\})(\\s+(?:not\\s+)?like\\s+)('(?:[^']|'')*')";
		return Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(condition).replaceAll("upper($1)$2upper($3)");
	}
	
	private String removeQuotesForProperty(String condition, String property) {
		String regex = "(\\$\\{" + Pattern.quote(property) + "\\})(\\s*(?:=|!=|<>|>=|<=|>|<)\\s*)'([^']*)'";
		Pattern p = Pattern.compile(regex);
		Matcher m = p.matcher(condition);
		StringBuffer sb = new StringBuffer();
		while (m.find()) {
			String value = m.group(3);
			if (value.isEmpty()) {
				m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
			} else {
				m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + m.group(2) + value));
			}
		}
		m.appendTail(sb);
		return sb.toString();
	}
	
	private String toDateLiteralsForProperty(String condition, String property, boolean dateTime) {
		String regex = "(\\$\\{" + Pattern.quote(property) + "\\})(\\s*(?:=|!=|<>|>=|<=|>|<)\\s*)'(\\d{4}-\\d{2}-\\d{2})(?:[T ](\\d{2}:\\d{2}(?::\\d{2})?))?'";
		Pattern p = Pattern.compile(regex);
		Matcher m = p.matcher(condition);
		StringBuffer sb = new StringBuffer();
		while (m.find()) {
			String date = m.group(3);
			String time = m.group(4);
			String literal;
			if (dateTime) {
				if (time == null) time = "00:00:00";
				else if (time.length() == 5) time = time + ":00";
				literal = "{ts '" + date + " " + time + "'}";
			}
			else {
				literal = "{d '" + date + "'}";
			}
			m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + m.group(2) + literal));
		}
		m.appendTail(sb);
		return sb.toString();
	}
	
}
