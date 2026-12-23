package org.openxava.chat.impl;

import java.lang.reflect.*;
import java.math.*;
import java.time.*;
import java.util.*;

import jakarta.persistence.Entity;

import org.apache.commons.logging.*;
import org.openxava.annotations.*;
import org.openxava.component.parse.*;
import org.openxava.hotswap.*;
import org.openxava.model.meta.*;

import dev.langchain4j.agent.tool.*;
import dev.langchain4j.model.chat.request.json.*;

/**
 * Registry of the business methods annotated with {@link ChatTool}.
 * It discovers the methods in the JPA entities, validates their signatures
 * and builds the LangChain4j tool specifications.
 *
 * @author Javier Paniza
 * @since 8.1
 */
public class ChatToolsRegistry {
	
	private static final int MAX_TOOL_NAME_LENGTH = 64;
	private static Log log = LogFactory.getLog(ChatToolsRegistry.class);
	private static Collection<ChatToolMethod> tools;
	private static int modelVersion = Integer.MIN_VALUE;
	
	/**
	 * Returns the discovered and validated business tools.
	 */
	public static synchronized Collection<ChatToolMethod> getTools() {
		int currentModelVersion = Hotswap.getPersistentModelVersion();
		if (tools == null || modelVersion != currentModelVersion) {
			modelVersion = currentModelVersion;
			tools = Collections.unmodifiableCollection(discoverTools());
		}
		return tools;
	}
	
	private static Collection<ChatToolMethod> discoverTools() {
		List<ChatToolMethod> result = new ArrayList<>();
		Set<String> usedNames = new HashSet<>();
		try {
			for (String className: AnnotatedClassParser.getManagedClassNames()) {
				Class<?> entityClass = loadClass(className);
				if (entityClass == null || !entityClass.isAnnotationPresent(Entity.class)) continue;
				discoverTools(entityClass, result, usedNames);
			}
		}
		catch (Exception ex) {
			log.warn("Could not discover @ChatTool methods: " + ex.getMessage(), ex);
		}
		return result;
	}
	
	private static Class<?> loadClass(String className) {
		try {
			return Class.forName(className);
		}
		catch (Throwable ex) {
			log.warn("Could not load entity class " + className + " to search @ChatTool methods: " + ex.getMessage());
			return null;
		}
	}
	
	private static void discoverTools(Class<?> entityClass, List<ChatToolMethod> result, Set<String> usedNames) {
		List<Method> methods = new ArrayList<>();
		for (Method method: entityClass.getMethods()) {
			if (method.isSynthetic() || method.isBridge()) continue;
			if (method.isAnnotationPresent(ChatTool.class)) methods.add(method);
		}
		warnAboutNonPublicMethods(entityClass);
		methods.sort(Comparator.comparing(Method::getName).thenComparing(Method::toGenericString));
		Map<String, Integer> overloadCounters = new HashMap<>();
		for (Method method: methods) {
			String validationError = validateMethod(method);
			if (validationError != null) {
				log.warn("@ChatTool method " + signature(method) + " is not published: " + validationError);
				continue;
			}
			String baseName = entityClass.getSimpleName() + "_" + method.getName();
			int overload = overloadCounters.merge(baseName, 1, Integer::sum);
			String name = overload == 1?baseName:baseName + "_" + overload;
			if (overload > 1) {
				log.warn("@ChatTool overloaded method " + signature(method) + " is published as " + name);
			}
			result.add(new ChatToolMethod(entityClass, method, createSpecification(entityClass, method, uniqueName(name, usedNames))));
		}
	}
	
	private static void warnAboutNonPublicMethods(Class<?> entityClass) {
		Class<?> currentClass = entityClass;
		while (currentClass != null && !Object.class.equals(currentClass)) {
			for (Method method: currentClass.getDeclaredMethods()) {
				if (!method.isAnnotationPresent(ChatTool.class)) continue;
				if (!Modifier.isPublic(method.getModifiers())) {
					log.warn("@ChatTool method " + signature(method) + " is not published: it must be public");
				}
			}
			currentClass = currentClass.getSuperclass();
		}
	}
	
	private static String validateMethod(Method method) {
		boolean instanceMethod = !Modifier.isStatic(method.getModifiers());
		Parameter[] parameters = method.getParameters();
		for (int i = 0; i < parameters.length; i++) {
			Parameter parameter = parameters[i];
			if (instanceMethod && "key".equals(parameterName(parameter, i))) {
				return "parameter name 'key' is reserved for the entity key";
			}
			if (!isSupportedParameter(parameter.getType()) && getCollectionElementClass(parameter) == null) {
				return "parameter " + parameterName(parameter, i) + " has unsupported type " + parameter.getParameterizedType().getTypeName();
			}
		}
		return null;
	}
	
	private static boolean isSupportedParameter(Class<?> type) {
		if (type.isPrimitive()) return type != void.class && type != char.class && type != byte.class;
		if (String.class.equals(type) || Boolean.class.equals(type)) return true;
		if (Number.class.isAssignableFrom(type)) {
			return Integer.class.equals(type) || Long.class.equals(type) || Short.class.equals(type) ||
				BigDecimal.class.equals(type) || Double.class.equals(type) || Float.class.equals(type);
		}
		if (LocalDate.class.equals(type) || LocalDateTime.class.equals(type) || java.util.Date.class.equals(type)) return true;
		if (type.isEnum()) return true;
		if (type.isAnnotationPresent(Entity.class)) return true;
		return false;
	}
	
	/**
	 * The entity class of a Collection or List of entities parameter, or null
	 * if the parameter is not of this kind.
	 */
	static Class<?> getCollectionElementClass(Parameter parameter) {
		if (!Collection.class.equals(parameter.getType()) && !List.class.equals(parameter.getType())) return null;
		if (!(parameter.getParameterizedType() instanceof ParameterizedType)) return null;
		Type elementType = ((ParameterizedType) parameter.getParameterizedType()).getActualTypeArguments()[0];
		if (!(elementType instanceof Class)) return null;
		Class<?> elementClass = (Class<?>) elementType;
		return elementClass.isAnnotationPresent(Entity.class)?elementClass:null;
	}
	
	/**
	 * The name of the argument the LLM has to send for the parameter.
	 */
	static String argumentName(Parameter parameter, int index) {
		String name = parameterName(parameter, index);
		return getCollectionElementClass(parameter) == null?name:name + "Condition";
	}
	
	private static ToolSpecification createSpecification(Class<?> entityClass, Method method, String name) {
		ChatTool annotation = method.getAnnotation(ChatTool.class);
		String description = "[Business tool of " + entityClass.getSimpleName() + "] " + annotation.value();
		JsonObjectSchema.Builder parameters = JsonObjectSchema.builder().additionalProperties(false);
		List<String> required = new ArrayList<>();
		if (!Modifier.isStatic(method.getModifiers())) {
			description += " This tool acts on an existing " + entityClass.getSimpleName() +
				" and requires its key: NEVER guess which record the user means. If the user refers to the current record, first call getCurrentDisplayedEntity; " +
				"if it returns another entity (e.g. an Invoice), call getEntityDetails on it and use the key inside the " +
				entityClass.getSimpleName() + " reference. Otherwise use findEntitiesByCondition.";
			parameters.addProperty("key", createKeySchema(entityClass.getSimpleName()));
			required.add("key");
		}
		Parameter[] methodParameters = method.getParameters();
		for (int i = 0; i < methodParameters.length; i++) {
			Parameter parameter = methodParameters[i];
			parameters.addProperty(argumentName(parameter, i), createParameterSchema(parameter));
			required.add(argumentName(parameter, i));
		}
		parameters.required(required);
		return ToolSpecification.builder()
			.name(name)
			.description(description)
			.parameters(parameters.build())
			.build();
	}
	
	private static JsonSchemaElement createParameterSchema(Parameter parameter) {
		Class<?> type = parameter.getType();
		if (type.isEnum()) {
			List<String> values = new ArrayList<>();
			for (Object constant: type.getEnumConstants()) values.add(((Enum<?>) constant).name());
			return JsonEnumSchema.builder().enumValues(values).build();
		}
		if (type.isAnnotationPresent(Entity.class)) return createKeySchema(type.getSimpleName());
		Class<?> elementClass = getCollectionElementClass(parameter);
		if (elementClass != null) {
			return JsonStringSchema.builder()
				.description("SQL-style condition with ${property} as in findEntitiesByCondition to select the " +
					elementClass.getSimpleName() + " records. Empty string for the list as the user sees it in the current module, " +
					"or all records otherwise")
				.build();
		}
		if (LocalDate.class.equals(type)) {
			return JsonStringSchema.builder().description("Date in ISO format yyyy-MM-dd").build();
		}
		if (LocalDateTime.class.equals(type)) {
			return JsonStringSchema.builder().description("Date and time in ISO format, e.g. 2025-01-31T15:30:00").build();
		}
		if (java.util.Date.class.equals(type)) {
			return JsonStringSchema.builder().description("Date in ISO format yyyy-MM-dd").build();
		}
		if (String.class.equals(type)) return JsonStringSchema.builder().build();
		if (boolean.class.equals(type) || Boolean.class.equals(type)) return JsonBooleanSchema.builder().build();
		if (isIntegerType(type)) return JsonIntegerSchema.builder().build();
		return JsonNumberSchema.builder().build();
	}
	
	private static JsonSchemaElement createKeySchema(String modelName) {
		JsonObjectSchema.Builder schema = JsonObjectSchema.builder()
			.description("The " + modelName + " key as a JSON object, exactly the hiddenKey field value, e.g. {\"number\": 10}")
			.additionalProperties(false);
		try {
			MetaModel metaModel = MetaModel.get(modelName);
			for (MetaProperty property: metaModel.getMetaPropertiesKey()) {
				schema.addProperty(property.getName(), createScalarSchema(property.getType()));
			}
			for (MetaReference reference: metaModel.getMetaReferencesKey()) {
				schema.addProperty(reference.getName(), createKeySchema(reference.getReferencedModelName()));
			}
		}
		catch (Exception ex) {
			log.warn("Could not build key schema for " + modelName + ": " + ex.getMessage());
			schema.additionalProperties(true);
		}
		return schema.build();
	}
	
	private static JsonSchemaElement createScalarSchema(Class<?> type) {
		if (String.class.equals(type)) return JsonStringSchema.builder().build();
		if (boolean.class.equals(type) || Boolean.class.equals(type)) return JsonBooleanSchema.builder().build();
		if (isIntegerType(type)) return JsonIntegerSchema.builder().build();
		if (LocalDate.class.equals(type) || java.util.Date.class.isAssignableFrom(type)) {
			return JsonStringSchema.builder().description("Date in ISO format yyyy-MM-dd").build();
		}
		if (LocalDateTime.class.equals(type)) return JsonStringSchema.builder().build();
		if (type.isEnum()) return JsonStringSchema.builder().build();
		return JsonNumberSchema.builder().build();
	}
	
	private static boolean isIntegerType(Class<?> type) {
		return int.class.equals(type) || long.class.equals(type) || short.class.equals(type) ||
			Integer.class.equals(type) || Long.class.equals(type) || Short.class.equals(type);
	}
	
	private static String parameterName(Parameter parameter, int index) {
		return parameter.isNamePresent()?parameter.getName():"arg" + index;
	}
	
	private static String uniqueName(String name, Set<String> usedNames) {
		String result = name.replaceAll("[^a-zA-Z0-9_-]", "_");
		if (result.isEmpty()) result = "tool";
		result = result.substring(0, Math.min(result.length(), MAX_TOOL_NAME_LENGTH));
		String candidate = result;
		int suffix = 1;
		while (usedNames.contains(candidate)) {
			String suffixText = "_" + ++suffix;
			candidate = result.substring(0, Math.min(result.length(), MAX_TOOL_NAME_LENGTH - suffixText.length())) + suffixText;
		}
		usedNames.add(candidate);
		return candidate;
	}
	
	private static String signature(Method method) {
		return method.getDeclaringClass().getName() + "." + method.getName() + Arrays.toString(method.getParameterTypes());
	}
	
	/**
	 * Immutable descriptor of a method published as a business tool.
	 */
	public static class ChatToolMethod {
		private final Class<?> entityClass;
		private final Method method;
		private final ToolSpecification specification;
		
		private ChatToolMethod(Class<?> entityClass, Method method, ToolSpecification specification) {
			this.entityClass = entityClass;
			this.method = method;
			this.specification = specification;
		}
		
		public String getEntityName() {
			return entityClass.getSimpleName();
		}
		
		public Class<?> getEntityClass() {
			return entityClass;
		}
		
		public Method getMethod() {
			return method;
		}
		
		public ToolSpecification getSpecification() {
			return specification;
		}
		
		public boolean isInstanceMethod() {
			return !Modifier.isStatic(method.getModifiers());
		}
		
		public boolean modifiesData() {
			return method.getAnnotation(ChatTool.class).modifiesData();
		}
	}
	
}
