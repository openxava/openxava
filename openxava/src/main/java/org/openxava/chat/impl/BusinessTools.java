package org.openxava.chat.impl;

import java.lang.reflect.*;
import java.math.*;
import java.time.*;
import java.time.temporal.*;
import java.util.*;

import jakarta.persistence.Entity;
import jakarta.servlet.http.*;

import org.apache.commons.logging.*;
import org.json.*;
import org.openxava.controller.*;
import org.openxava.jpa.*;
import org.openxava.model.*;
import org.openxava.model.meta.*;
import org.openxava.tab.*;
import org.openxava.util.*;
import org.openxava.view.*;

import dev.langchain4j.agent.tool.*;
import dev.langchain4j.service.tool.*;

/**
 * Executes the business methods annotated with {@code @ChatTool}.
 * One instance per chat session, like the other entity tools.
 *
 * @author Javier Paniza
 * @since 8.1
 */
public class BusinessTools extends BaseEntityTools {
	
	private static final int MAX_ENTITY_RESULTS = 600;
	private static final int LOAD_BLOCK_SIZE = 500;
	private static Log log = LogFactory.getLog(BusinessTools.class);
	private final EntityTools entityTools;
	
	public BusinessTools(ModuleContext context, HttpSession session, String application, EntityTools entityTools) {
		super(context, session, application);
		this.entityTools = entityTools;
	}
	
	/**
	 * Returns the business tools specifications and their executors, filtered
	 * by the entities available to the user and by chatModifyDataAvailable.
	 */
	public Map<ToolSpecification, ToolExecutor> getTools() {
		Set<String> availableEntities = getAvailableEntityNames();
		boolean modifyDataAvailable = XavaPreferences.getInstance().isChatModifyDataAvailable();
		Map<ToolSpecification, ToolExecutor> result = new LinkedHashMap<>();
		for (ChatToolsRegistry.ChatToolMethod tool: ChatToolsRegistry.getTools()) {
			if (!availableEntities.isEmpty() && !availableEntities.contains(tool.getEntityName())) continue;
			if (tool.modifiesData() && !modifyDataAvailable) continue;
			result.put(tool.getSpecification(), (request, memoryId) -> execute(tool, request));
		}
		return result;
	}
	
	private String execute(ChatToolsRegistry.ChatToolMethod tool, ToolExecutionRequest request) {
		long startTime = System.currentTimeMillis();
		String toolName = tool.getSpecification().name();
		log.debug("[TOOL] " + toolName + "(" + request.arguments() + ") called");
		try {
			setupWindowId();
			checkEntityAvailable(tool.getEntityName());
			JSONObject argumentsJson = jsonToObject(request.arguments());
			Object[] arguments = convertArguments(tool, argumentsJson);
			Object target = null;
			if (tool.isInstanceMethod()) target = loadTarget(tool, argumentsJson);
			Object result = tool.getMethod().invoke(target, arguments);
			Object preparedResult = prepareResult(result);
			if (tool.modifiesData()) XPersistence.commit();
			else XPersistence.rollback();
			if (tool.modifiesData()) refreshUINeeded = true;
			String formattedResult = formatResult(tool.getMethod(), preparedResult);
			log.debug("[TOOL] " + toolName + " returning: " + formattedResult);
			log.debug("[TOOL] " + toolName + " took " + (System.currentTimeMillis() - startTime) + " ms");
			return formattedResult;
		}
		catch (InvocationTargetException ex) {
			XPersistence.rollback();
			String message = errorMessage(ex.getTargetException());
			log.debug("[TOOL] " + toolName + " returning: " + message);
			return message;
		}
		catch (Exception ex) {
			XPersistence.rollback();
			log.error(ex.getMessage(), ex);
			String message = "ERROR: " + rootMessage(ex);
			log.debug("[TOOL] " + toolName + " returning: " + message);
			return message;
		}
	}
	
	private JSONObject jsonToObject(String json) {
		return json == null || json.isBlank()?new JSONObject():new JSONObject(json);
	}
	
	private Object loadTarget(ChatToolsRegistry.ChatToolMethod tool, JSONObject arguments) throws Exception {
		if (!arguments.has("key")) {
			throw new IllegalArgumentException("Missing required argument 'key'");
		}
		Object keyValue = arguments.get("key");
		Map<String, Object> key = convertKey(keyValue, tool.getEntityName());
		Object entity = MapFacade.findEntity(tool.getEntityName(), key);
		if (entity == null) throw new IllegalArgumentException("No " + tool.getEntityName() + " found with key " + key);
		return entity;
	}
	
	private Object[] convertArguments(ChatToolsRegistry.ChatToolMethod tool, JSONObject arguments) throws Exception {
		Parameter[] parameters = tool.getMethod().getParameters();
		Object[] result = new Object[parameters.length];
		for (int i = 0; i < parameters.length; i++) {
			String name = ChatToolsRegistry.argumentName(parameters[i], i);
			if (!arguments.has(name)) {
				throw new IllegalArgumentException("Missing required argument '" + name + "'");
			}
			Class<?> elementClass = ChatToolsRegistry.getCollectionElementClass(parameters[i]);
			result[i] = elementClass == null?
				convertArgument(parameters[i].getType(), arguments.get(name), name):
				loadEntities(elementClass, arguments.optString(name, ""));
		}
		return result;
	}
	
	private Object convertArgument(Class<?> type, Object value, String name) throws Exception {
		if (value == null || JSONObject.NULL.equals(value)) {
			if (type.isPrimitive()) throw new IllegalArgumentException("Argument '" + name + "' cannot be null");
			return null;
		}
		if (String.class.equals(type)) return String.valueOf(value);
		if (boolean.class.equals(type) || Boolean.class.equals(type)) return convertBoolean(value, name);
		if (int.class.equals(type) || Integer.class.equals(type)) return convertInteger(value, name).intValueExact();
		if (long.class.equals(type) || Long.class.equals(type)) return convertInteger(value, name).longValueExact();
		if (short.class.equals(type) || Short.class.equals(type)) return convertInteger(value, name).shortValueExact();
		if (BigDecimal.class.equals(type)) return new BigDecimal(value.toString());
		if (double.class.equals(type) || Double.class.equals(type)) return new BigDecimal(value.toString()).doubleValue();
		if (float.class.equals(type) || Float.class.equals(type)) return new BigDecimal(value.toString()).floatValue();
		if (LocalDate.class.equals(type)) return LocalDate.parse(String.valueOf(value));
		if (LocalDateTime.class.equals(type)) return LocalDateTime.parse(String.valueOf(value));
		if (java.util.Date.class.equals(type)) return java.sql.Date.valueOf(LocalDate.parse(String.valueOf(value)));
		if (type.isEnum()) return convertEnum(type, value, name);
		if (type.isAnnotationPresent(Entity.class)) {
			Map<String, Object> key = convertKey(value, type.getSimpleName());
			Object entity = MapFacade.findEntity(type.getSimpleName(), key);
			if (entity == null) throw new IllegalArgumentException("No " + type.getSimpleName() + " found with key " + key);
			return entity;
		}
		throw new IllegalArgumentException("Argument '" + name + "' has unsupported type " + type.getName());
	}
	
	/**
	 * All the entities for the condition, with no limit: they go to the Java
	 * method, not to the LLM.
	 */
	private List<Object> loadEntities(Class<?> entityClass, String condition) throws Exception {
		String entityName = entityClass.getSimpleName();
		checkEntityAvailable(entityName);
		Tab tab = entityTools.createListTab(entityName, condition, "execute the business tool");
		if (!Is.emptyString(tab.getGroupBy())) {
			throw new IllegalStateException("The list is grouped, use a condition to select the records");
		}
		if (tab.getTableModel().getTotalSize() < 0) {
			throw new IllegalArgumentException("Invalid condition: " + condition + ". Check that the property names exist and that the values match the property types");
		}
		Map<String, Object>[] keys = tab.getAllKeys();
		MetaModel metaModel = MetaModel.get(entityName);
		Collection<String> keyNames = metaModel.getAllKeyPropertiesNames();
		String keyName = keyNames.size() == 1?keyNames.iterator().next():null;
		if (keyName == null || keyName.contains(".")) {
			List<Object> result = new ArrayList<>();
			for (Map<String, Object> key: keys) result.add(MapFacade.findEntity(entityName, key));
			return result;
		}
		List<Object> ids = new ArrayList<>();
		for (Map<String, Object> key: keys) ids.add(key.get(keyName));
		Map<Object, Object> entitiesById = new HashMap<>();
		for (int i = 0; i < ids.size(); i += LOAD_BLOCK_SIZE) {
			List<?> block = XPersistence.getManager()
				.createQuery("from " + entityName + " e where e." + keyName + " in :ids")
				.setParameter("ids", ids.subList(i, Math.min(i + LOAD_BLOCK_SIZE, ids.size())))
				.getResultList();
			for (Object entity: block) entitiesById.put(metaModel.toKeyMap(entity).get(keyName), entity);
		}
		List<Object> result = new ArrayList<>();
		for (Object id: ids) {
			Object entity = entitiesById.get(id);
			if (entity == null) throw new IllegalStateException("No " + entityName + " found with " + keyName + " " + id);
			result.add(entity);
		}
		return result;
	}
	
	private Boolean convertBoolean(Object value, String name) {
		if (value instanceof Boolean) return (Boolean) value;
		String text = String.valueOf(value);
		if ("true".equalsIgnoreCase(text) || "false".equalsIgnoreCase(text)) return Boolean.valueOf(text);
		throw new IllegalArgumentException("Argument '" + name + "' must be a boolean");
	}
	
	private BigInteger convertInteger(Object value, String name) {
		try {
			return new BigDecimal(value.toString()).toBigIntegerExact();
		}
		catch (ArithmeticException | NumberFormatException ex) {
			throw new IllegalArgumentException("Argument '" + name + "' must be an integer");
		}
	}
	
	@SuppressWarnings({ "unchecked", "rawtypes" })
	private Object convertEnum(Class<?> type, Object value, String name) {
		try {
			return Enum.valueOf((Class<? extends Enum>) type, String.valueOf(value));
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalArgumentException("Argument '" + name + "' must be one of " + Arrays.toString(type.getEnumConstants()));
		}
	}
	
	@SuppressWarnings("unchecked")
	private Map<String, Object> convertKey(Object value, String entityName) {
		if (value instanceof Map) return (Map<String, Object>) value;
		if (value instanceof JSONObject) return ((JSONObject) value).toMap();
		if (value instanceof String) return new JSONObject((String) value).toMap();
		throw new IllegalArgumentException("The " + entityName + " key must be a JSON object");
	}
	
	private String parameterName(Parameter parameter, int index) {
		return parameter.isNamePresent()?parameter.getName():"arg" + index;
	}
	
	private Object prepareResult(Object result) {
		if (result == null) return null;
		if (isEntity(result.getClass())) return new EntityResult(result);
		if (result instanceof Map) {
			Map<Object, Object> prepared = new LinkedHashMap<>();
			for (Map.Entry<?, ?> entry: ((Map<?, ?>) result).entrySet()) {
				prepared.put(entry.getKey(), prepareResult(entry.getValue()));
			}
			return prepared;
		}
		if (result instanceof Collection) {
			List<Object> prepared = new ArrayList<>();
			int entityCount = 0;
			for (Object element: (Collection<?>) result) {
				if (element != null && isEntity(element.getClass()) && ++entityCount > MAX_ENTITY_RESULTS) continue;
				prepared.add(prepareResult(element));
			}
			return prepared;
		}
		if (result.getClass().isArray()) {
			List<Object> prepared = new ArrayList<>();
			int entityCount = 0;
			for (int i = 0; i < Array.getLength(result); i++) {
				Object element = Array.get(result, i);
				if (element != null && isEntity(element.getClass()) && ++entityCount > MAX_ENTITY_RESULTS) continue;
				prepared.add(prepareResult(element));
			}
			return prepared;
		}
		if (isSimpleResult(result)) return result;
		if (result instanceof JSONObject || result instanceof JSONArray) return result;
		return new JSONObject(result);
	}
	
	private String formatResult(Method method, Object preparedResult) throws Exception {
		if (Void.TYPE.equals(method.getReturnType()) || Void.class.equals(method.getReturnType())) return "Done";
		if (preparedResult == null) return "null";
		if (preparedResult instanceof EntityResult) return formatEntity((EntityResult) preparedResult);
		if (preparedResult instanceof Map) return new JSONObject(normalizeForJson(preparedResult)).toString();
		if (preparedResult instanceof Collection) return new JSONArray(normalizeForJson(preparedResult)).toString();
		if (preparedResult instanceof JSONObject || preparedResult instanceof JSONArray) return preparedResult.toString();
		if (preparedResult instanceof BigDecimal) return ((BigDecimal) preparedResult).toPlainString();
		if (preparedResult instanceof java.sql.Date) return ((java.sql.Date) preparedResult).toLocalDate().toString();
		if (preparedResult instanceof java.sql.Timestamp) return ((java.sql.Timestamp) preparedResult).toLocalDateTime().toString();
		if (preparedResult instanceof java.sql.Time) return ((java.sql.Time) preparedResult).toLocalTime().toString();
		if (preparedResult instanceof java.util.Date) return ((java.util.Date) preparedResult).toInstant().toString();
		return preparedResult.toString();
	}
	
	private Object normalizeForJson(Object value) throws Exception {
		if (value instanceof EntityResult) return ((EntityResult) value).getValues();
		if (value instanceof Map) {
			Map<Object, Object> result = new LinkedHashMap<>();
			for (Map.Entry<?, ?> entry: ((Map<?, ?>) value).entrySet()) {
				result.put(entry.getKey(), normalizeForJson(entry.getValue()));
			}
			return result;
		}
		if (value instanceof Collection) {
			List<Object> result = new ArrayList<>();
			for (Object element: (Collection<?>) value) result.add(normalizeForJson(element));
			return result;
		}
		return value;
	}
	
	private String formatEntity(EntityResult result) throws Exception {
		JSONObject json = new JSONObject(result.getValues());
		return json.toString();
	}
	
	private boolean isEntity(Class<?> type) {
		if (type.isAnnotationPresent(Entity.class)) return true;
		Class<?> superclass = type.getSuperclass();
		return superclass != null && isEntity(superclass);
	}
	
	private boolean isSimpleResult(Object result) {
		return result instanceof CharSequence || result instanceof Number || result instanceof Boolean ||
			result instanceof Character || result instanceof Temporal || result instanceof java.util.Date || result instanceof Enum;
	}
	
	private String errorMessage(Throwable ex) {
		String message = ex == null?null:ex.getMessage();
		return "ERROR: " + (message == null || message.isBlank()?String.valueOf(ex):message);
	}
	
	private String rootMessage(Throwable ex) {
		String message = ex == null?null:ex.getMessage();
		return message == null || message.isBlank()?String.valueOf(ex):message;
	}
	
	private class EntityResult {
		private final String modelName;
		private final Map<String, Object> key;
		
		private EntityResult(Object entity) {
			modelName = findEntityClass(entity.getClass()).getSimpleName();
			key = MetaModel.get(modelName).toKeyMap(entity);
		}
		
		private Map<String, Object> getValues() throws Exception {
			View view = getView(modelName);
			Map<String, Object> values = MapFacade.getValues(modelName, key, view.getMembersNames());
			values.put("hiddenKey", key);
			return values;
		}
	}
	
	private Class<?> findEntityClass(Class<?> type) {
		Class<?> current = type;
		while (current != null && !current.isAnnotationPresent(Entity.class)) current = current.getSuperclass();
		return current;
	}
	
}
