package org.openxava.jpa.impl;

import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;

import jakarta.persistence.*;

import org.openxava.jpa.*;
import org.openxava.util.*;

/**
 * Injects the EntityManager in fields annotated with <code>@PersistenceContext</code>. <p>
 * 
 * The injected value is not a real EntityManager, but a stateless proxy that
 * delegates in <code>XPersistence.getManager()</code>, so it preserves the OpenXava
 * semantics: one manager per thread, one transaction per request and a new manager
 * after commit(). Therefore a field injected with the proxy is thread safe, even
 * when it is static.<p>
 * 
 * @author Javier Paniza
 * @since 8.1
 */
public class PersistenceContextInjector {
	
	private static final EntityManager PROXY = (EntityManager) Proxy.newProxyInstance(
		EntityManager.class.getClassLoader(),
		new Class<?>[] { EntityManager.class },
		new Handler()
	);
	
	private static final Map<Class<?>, Collection<Field>> fieldsForClasses = new ConcurrentHashMap<>(); 
	private static final Map<Class<?>, Collection<Field>> fieldsForInstances = new ConcurrentHashMap<>();
	
	private static class Handler implements InvocationHandler, Serializable {
		
		private static final long serialVersionUID = 1L;

		public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
			if (method.getDeclaringClass() == Object.class) {
				switch (method.getName()) {
					case "equals": return proxy == args[0];
					case "hashCode": return System.identityHashCode(proxy);
					default: return "EntityManager proxy for XPersistence.getManager()";
				}
			}
			try {
				return method.invoke(XPersistence.getManager(), args);
			}
			catch (InvocationTargetException ex) {
				throw ex.getCause();
			}
		}
		
	}
	
	/**
	 * Injects the proxy in the static fields of the given class annotated with 
	 * <code>@PersistenceContext</code>. <p>
	 * 
	 * For classes whose instances can be created with <code>new</code>, such as 
	 * JPA entities and transient model classes: if an annotated field is not 
	 * static an XavaException is thrown.
	 * 
	 * @since 8.1
	 */
	public static void inject(Class<?> theClass) {
		inject(theClass, null, true, fieldsForClasses);
	}
	
	/**
	 * Injects the proxy in the fields of the given instance annotated with 
	 * <code>@PersistenceContext</code>. <p>
	 * 
	 * For actions, calculators and validators created by OpenXava: static fields 
	 * are injected too.
	 * 
	 * @since 8.1
	 */
	public static void inject(Object instance) {
		inject(instance.getClass(), instance, false, fieldsForInstances);
	}
	
	private static void inject(Class<?> theClass, Object instance, boolean staticRequired, Map<Class<?>, Collection<Field>> cache) {
		Collection<Field> fields = cache.get(theClass);
		if (fields == null) {
			fields = validateAndCollect(theClass, staticRequired);
			cache.put(theClass, fields);
		}
		for (Field field: fields) {
			try {
				field.setAccessible(true);
				if (Modifier.isStatic(field.getModifiers())) field.set(null, PROXY);
				else if (instance != null) field.set(instance, PROXY);
			}
			catch (IllegalAccessException ex) {
				throw new XavaException("persistence_context_injection_error", field.getName(), theClass.getName());
			}
		}
	}
	
	private static Collection<Field> validateAndCollect(Class<?> theClass, boolean staticRequired) {
		for (Method method: Classes.getMethodsAnnotatedWith(theClass, PersistenceContext.class)) {
			throw new XavaException("persistence_context_method_not_supported", method.getName(), theClass.getName());
		}
		Collection<Field> fields = Classes.getFieldsAnnotatedWith(theClass, PersistenceContext.class);
		for (Field field: fields) {
			validateField(theClass, field, staticRequired);
		}
		return fields;
	}
	
	private static void validateField(Class<?> theClass, Field field, boolean staticRequired) {
		if (staticRequired && !Modifier.isStatic(field.getModifiers())) {
			throw new XavaException("persistence_context_static_required", field.getName(), theClass.getName());
		}
		if (Modifier.isFinal(field.getModifiers())) {
			throw new XavaException("persistence_context_final_field", field.getName(), theClass.getName());
		}
		if (!EntityManager.class.equals(field.getType())) {
			throw new XavaException("persistence_context_type_not_supported", field.getName(), theClass.getName(), field.getType().getName());
		}
		PersistenceContext annotation = field.getAnnotation(PersistenceContext.class);
		if (!Is.emptyString(annotation.unitName())) {
			throw new XavaException("persistence_context_attributes_not_supported", "unitName", field.getName(), theClass.getName());
		}
		if (!Is.emptyString(annotation.name())) {
			throw new XavaException("persistence_context_attributes_not_supported", "name", field.getName(), theClass.getName());
		}
		if (annotation.properties().length > 0) {
			throw new XavaException("persistence_context_attributes_not_supported", "properties", field.getName(), theClass.getName());
		}
		if (annotation.type() != PersistenceContextType.TRANSACTION) {
			throw new XavaException("persistence_context_attributes_not_supported", "type", field.getName(), theClass.getName());
		}
		if (annotation.synchronization() != SynchronizationType.SYNCHRONIZED) {
			throw new XavaException("persistence_context_attributes_not_supported", "synchronization", field.getName(), theClass.getName());
		}
	}
	
	/**
	 * Clears the cache of validated fields, so the next injection validates again. <p>
	 * 
	 * Needed for hot reloading, when a class can change its annotated fields. 
	 * 
	 * @since 8.1
	 */
	public static void resetCache() { 
		fieldsForClasses.clear();
		fieldsForInstances.clear();
	}

}
