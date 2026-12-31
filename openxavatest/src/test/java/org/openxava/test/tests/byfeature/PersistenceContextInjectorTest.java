package org.openxava.test.tests.byfeature;

import java.io.*;

import jakarta.persistence.*;

import org.openxava.jpa.*;
import org.openxava.jpa.impl.*;
import org.openxava.util.*;

import junit.framework.*;

/**
 * Unit tests for PersistenceContextInjector: injection mechanics, validation 
 * errors and proxy behavior that does not require a database. 
 * 
 * @author Javier Paniza
 */
public class PersistenceContextInjectorTest extends TestCase {
	
	static class StaticHolder {
		@PersistenceContext static EntityManager em;
	}
	
	static class InstanceHolder implements Serializable {
		private static final long serialVersionUID = 1L;
		@PersistenceContext private EntityManager em;
		@PersistenceContext static EntityManager staticEm;
	}
	
	static class BaseHolder {
		@PersistenceContext EntityManager baseEm;
	}
	
	static class InheritedHolder extends BaseHolder {
	}
	
	static class StaticBaseHolder {
		@PersistenceContext static EntityManager baseEm;
	}
	
	static class InheritedStaticHolder extends StaticBaseHolder {
	}
	
	static class InstanceInJPAStyleClass {
		@PersistenceContext EntityManager em;
	}
	
	static class FinalField {
		@PersistenceContext static final EntityManager em = null;
	}
	
	static class WrongType {
		@PersistenceContext static Object em;
	}
	
	static class WithUnitName {
		@PersistenceContext(unitName="default") static EntityManager em;
	}
	
	static class WithName {
		@PersistenceContext(name="jdbc/em") static EntityManager em;
	}
	
	static class WithProperties {
		@PersistenceContext(properties=@PersistenceProperty(name="a", value="b")) static EntityManager em;
	}
	
	static class WithExtendedType {
		@PersistenceContext(type=PersistenceContextType.EXTENDED) static EntityManager em;
	}
	
	static class WithUnsynchronized {
		@PersistenceContext(synchronization=SynchronizationType.UNSYNCHRONIZED) static EntityManager em;
	}
	
	static class OnMethod {
		private EntityManager em;
		@PersistenceContext
		public void setEm(EntityManager em) {
			this.em = em;
		}
		public EntityManager getEm() {
			return em;
		}
	}
	
	static class WithoutAnnotation {
		EntityManager em;
	}
	
	protected void setUp() throws Exception {
		PersistenceContextInjector.resetCache(); 
		StaticHolder.em = null;
		InstanceHolder.staticEm = null;
		StaticBaseHolder.baseEm = null;
	}
	
	public void testInjectInStaticFieldOfClass() throws Exception {
		assertNull(StaticHolder.em);
		PersistenceContextInjector.inject(StaticHolder.class);
		assertNotNull(StaticHolder.em);
		EntityManager first = StaticHolder.em;
		PersistenceContextInjector.inject(StaticHolder.class); // Twice is harmless
		assertSame(first, StaticHolder.em);
	}
	
	public void testInjectInInstanceAndStaticFields() throws Exception {
		InstanceHolder holder = new InstanceHolder();
		assertNull(holder.em);
		assertNull(InstanceHolder.staticEm);
		PersistenceContextInjector.inject(holder);
		assertNotNull(holder.em);
		assertNotNull(InstanceHolder.staticEm);
		assertSame(holder.em, InstanceHolder.staticEm);
	}
	
	public void testInjectInheritedFields() throws Exception {
		InheritedHolder holder = new InheritedHolder();
		PersistenceContextInjector.inject(holder);
		assertNotNull(holder.baseEm);
		
		assertNull(StaticBaseHolder.baseEm);
		PersistenceContextInjector.inject(InheritedStaticHolder.class);
		assertNotNull(StaticBaseHolder.baseEm);
	}
	
	public void testInstanceFieldNotAllowedInClassInjection() throws Exception {
		// XavaException.getMessage() returns the localized message, so we cannot compare 
		// the id directly; we assert that the message cites the class and the field
		try {
			PersistenceContextInjector.inject(InstanceInJPAStyleClass.class);
			fail("XavaException expected");
		}
		catch (XavaException ex) {
			assertTrue(ex.getMessage().contains("em"));
			assertTrue(ex.getMessage().contains(InstanceInJPAStyleClass.class.getName()));
		}
		
		// But instance injection allows non static fields
		InstanceInJPAStyleClass instance = new InstanceInJPAStyleClass();
		PersistenceContextInjector.inject(instance);
		assertNotNull(instance.em);
	}
	
	public void testWrongDeclarations() throws Exception {
		assertInjectionError(() -> PersistenceContextInjector.inject(FinalField.class), "em");
		assertInjectionError(() -> PersistenceContextInjector.inject(WrongType.class), "em", Object.class.getName());
		assertInjectionError(() -> PersistenceContextInjector.inject(WithUnitName.class), "em", "unitName");
		assertInjectionError(() -> PersistenceContextInjector.inject(WithName.class), "em", "name");
		assertInjectionError(() -> PersistenceContextInjector.inject(WithProperties.class), "em", "properties");
		assertInjectionError(() -> PersistenceContextInjector.inject(WithExtendedType.class), "em", "type");
		assertInjectionError(() -> PersistenceContextInjector.inject(WithUnsynchronized.class), "em", "synchronization");
		assertInjectionError(() -> PersistenceContextInjector.inject(new OnMethod()), "setEm");
		assertInjectionError(() -> PersistenceContextInjector.inject(OnMethod.class), "setEm");
	}
	
	public void testErrorMessagesCiteClassAndField() throws Exception {
		try {
			PersistenceContextInjector.inject(WrongType.class);
			fail("XavaException expected");
		}
		catch (XavaException ex) {
			String message = ex.getMessage();
			assertTrue(message.contains("em"));
			assertTrue(message.contains(WrongType.class.getName()));
			assertTrue(message.contains(Object.class.getName()));
		}
	}
	
	public void testProxyObjectMethodsDoNotOpenManager() throws Exception {
		PersistenceContextInjector.inject(StaticHolder.class);
		EntityManager em = StaticHolder.em;
		boolean managerActiveBefore = XPersistence.isManagerActive();
		assertTrue(em.toString().contains("proxy"));
		assertTrue(em.equals(em));
		assertFalse(em.equals(null));
		assertEquals(System.identityHashCode(em), em.hashCode());
		assertEquals(managerActiveBefore, XPersistence.isManagerActive());
	}
	
	public void testProxyIsSerializable() throws Exception {
		InstanceHolder holder = new InstanceHolder();
		PersistenceContextInjector.inject(holder);
		ByteArrayOutputStream buffer = new ByteArrayOutputStream();
		ObjectOutputStream out = new ObjectOutputStream(buffer);
		out.writeObject(holder);
		out.close();
		ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(buffer.toByteArray()));
		InstanceHolder copy = (InstanceHolder) in.readObject();
		in.close();
		assertNotNull(copy.em);
	}
	
	public void testClassWithoutAnnotationDoesNothing() throws Exception {
		PersistenceContextInjector.inject(WithoutAnnotation.class);
		PersistenceContextInjector.inject(new WithoutAnnotation());
	}
	
	private void assertInjectionError(Runnable injection, String ... expectedInMessage) {
		try {
			injection.run();
			fail("XavaException expected");
		}
		catch (XavaException ex) {
			for (String expected: expectedInMessage) {
				assertTrue("<" + expected + "> not in: " + ex.getMessage(), ex.getMessage().contains(expected));
			}
		}
	}
	
}
