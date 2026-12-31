# Plan: soporte de @PersistenceContext en OpenXava

Estado: pendiente de aprobar. No hay nada implementado.

## 1. Objetivo

Poder usar `@PersistenceContext` en acciones, calculadores, validadores y entidades:

```java
// Acciones, calculadores y validadores
@PersistenceContext
private EntityManager em;

// Clases JPA: @Entity, @Embeddable y @MappedSuperclass
@PersistenceContext
private static EntityManager em;
```

Y usar `em.persist(invoice)` como equivalente exacto de `XPersistence.getManager().persist(invoice)`.

### Decisiones tomadas

- Se usa `@PersistenceContext`, no `@Inject`.
- El campo `static` solo es obligatorio en clases JPA, para que funcione también en objetos creados con `new`. Sin `static` producen un error claro.
- En acciones, calculadores y validadores el campo puede ser de instancia, como se escribiría en Spring. `static` también se admite.
- Las clases transitorias usadas como modelo de UI siguen la regla de las clases JPA, porque también se crean con `new`.
- Se conserva la semántica de `XPersistence`: un manager por hilo, una transacción por petición y manager nuevo tras `commit()`.
- No hacen falta `@Transactional`, `@ApplicationScoped` ni otras anotaciones.
- `XPersistence` sigue siendo válido y no se marca como obsoleto.
- Los atributos de la anotación, incluido `unitName`, no se admiten en la primera versión: si se indican, error claro.

### Fuera de alcance

- `@Inject EntityManager` y `@PersistenceUnit`.
- Varias unidades de persistencia mediante `unitName`.
- Modificación de bytecode.
- Inyección en otras clases: formateadores, filtros, conversores, servicios propios, etc.

## 2. Situación actual del código

Rutas relativas a `openxava/src/main/java`.

| Qué | Dónde |
|---|---|
| Manager por hilo | `org/openxava/jpa/XPersistence.java`, `getManager()` |
| Creación de la factoría | `XPersistence.getEntityManagerFactory()` |
| `@PreCreate`, `@PostCreate`, `@PreDelete` | `org/openxava/jpa/impl/EntityManagerDecorator.java` |
| `@Inject` en acciones | `org/openxava/controller/ModuleManager.java`, `setObjectsInAction()` |
| Creación de calculadores | `org/openxava/model/meta/MetaCalculator.java`, 2 métodos |
| Creación de validadores | `org/openxava/validators/meta/MetaValidator.java`, 3 métodos, y `MetaValidatorFor.java` |
| `ValidatorFactory` de Bean Validation | `org/openxava/model/impl/MapFacadeBean.java`, `getValidatorFactory()` |
| Campos anotados, con superclases | `org/openxava/util/Classes.java`, `getFieldsAnnotatedWith()` |
| Inicio de cada petición | `com/openxava/naviox/web/NaviOXFilter.java`, llama a `XPersistence.reset()` |

Hoy no hay ningún uso de `@PersistenceContext` en `openxava` ni en `openxavatest`.

## 3. Diseño

### 3.1. Proxy

Nueva clase `org.openxava.jpa.impl.PersistenceContextInjector`, con un único proxy de `EntityManager` sin estado:

```java
private static final EntityManager PROXY = (EntityManager) Proxy.newProxyInstance(
    EntityManager.class.getClassLoader(),
    new Class<?>[] { EntityManager.class },
    new Handler()
);

// Handler: clase anidada estática, InvocationHandler y Serializable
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
```

- El proxy debe ser serializable: `ICalculator`, `IValidator` e `IPropertyValidator` son `Serializable`, y con un campo de instancia el proxy forma parte del objeto.
- `equals()`, `hashCode()` y `toString()` no abren una transacción.
- Se lanza la excepción original, por ejemplo `NoResultException`, no la de reflexión.
- Delega en `EntityManagerDecorator`, así que `@PreCreate` y similares siguen funcionando.
- `close()` y `getTransaction()` se delegan igual que hoy. En un contenedor Jakarta EE estarían restringidos, pero aquí prima conservar la semántica.

### 3.2. Inyección y validación

`PersistenceContextInjector` tiene dos entradas:

- `inject(Class<?> theClass)`, para clases JPA y de modelo: exige `static`.
- `inject(Object instance)`, para acciones, calculadores y validadores: admite campos de instancia y `static`.

Ambas buscan los campos con `Classes.getFieldsAnnotatedWith()`, que incluye superclases, validan cada uno y le asignan el proxy.

Los campos validados se guardan por clase, para no repetir la reflexión en cada instancia. La caché debe ser segura entre hilos y solo se rellena si todo ha ido bien. Inyectar dos veces es inocuo, porque el proxy es siempre el mismo.

Casos que lanzan `XavaException`:

| Caso | Mensaje |
|---|---|
| Campo no `static` en clase JPA o de modelo | Indica clase y campo, y la declaración correcta |
| Campo `final` | No se puede inyectar |
| Tipo distinto de `EntityManager` | Tipo no admitido |
| `unitName`, `name`, `properties`, `type` o `synchronization` con valor no predeterminado | Atributo no admitido; remite a `XPersistence.setPersistenceUnit()` |
| Anotación en un método | Solo se admite en campos |

Los mensajes se añaden a `Messages_en.properties` y `Messages_es.properties`. Hay que ver cómo se trata el resto de idiomas al añadir claves nuevas.

### 3.3. Puntos de inyección

En acciones, calculadores y validadores se inyecta la instancia, justo después de crearla y antes de usarla.

**Acciones.** Una llamada en `ModuleManager.setObjectsInAction()`. Pasan por ahí la ejecución normal, `isActionAvailable()` y las acciones entregadas ya creadas a `executeAction(IAction, ...)`.

**Calculadores.** En los 2 métodos de creación de `MetaCalculator`, después de `newInstance()`.

**Validadores de OpenXava.** En los 3 métodos de creación de `MetaValidator` y en `MetaValidatorFor`, después de `newInstance()`.

**Validadores de Bean Validation.** Los `ConstraintValidator` los crea Hibernate Validator. Se usa un `ConstraintValidatorFactory` que delega la creación en el predeterminado e inyecta la instancia. Debe aplicarse en dos sitios:

- `MapFacadeBean.getValidatorFactory()`.
- La validación que lanza Hibernate al guardar, pasando la factoría con `jakarta.persistence.validation.factory` desde `EntityManagerFactoryProvider`.

Hay que respetar un `ConstraintValidatorFactory` que la aplicación tenga configurado.

**Entidades.** En `XPersistence.getEntityManagerFactory()`, justo después de crear la factoría, recorriendo `getMetamodel().getManagedTypes()`. Se incluyen `@Entity`, `@Embeddable` y `@MappedSuperclass`. No sirve `AnnotatedClassParser.getManagedClassNames()`, que excluye las `@MappedSuperclass`.

**Clases transitorias usadas como modelo de UI.** No están en el metamodelo de JPA. Se inyectan cuando `AnnotatedClassParser` las analiza.

### 3.4. Inyectar antes del primer uso

Es el punto más delicado: `em` no puede ser `null` en un `new Invoice()`.

**En la aplicación web.** `NaviOXFilter.doFilter()` llama a `Initializer.init()`, cuya implementación predeterminada pide las clases gestionadas y crea la factoría. El filtro no cubre `/xava/*`, por donde se ejecutan las acciones, así que depende de que antes se haya cargado una página o se haya usado JPA. Un `initializerProviderClass` propio podría no hacerlo, así que hay que comprobarlo con XavaPro.

**En JUnit.** Este test fallaría, porque `setPersistenceUnit()` no siempre crea la factoría:

```java
XPersistence.setPersistenceUnit("junit");
Invoice invoice = new Invoice();
invoice.metodoQueUsaEm(); // em sería null
```

Propuesta: que `setPersistenceUnit()` fuerce la inyección la primera vez que se usa cada unidad. Es un buen punto porque los tests JPA actuales ya lo llaman al empezar. Condiciones:

- Una sola vez por unidad, para no penalizar cada petición.
- Al final del método, con el esquema predeterminado ya resuelto.
- Si no hay conexión, registrar un aviso y continuar: hoy el método no exige conexión en todos los casos.

**Límite conocido.** Una acción, un calculador o un validador creado a mano con `new` tendrá `em` a `null`, por ejemplo en un test que haga `new MiCalculador().calculate()`. Con un campo de instancia ocurre siempre, como en Spring. Con `static` depende de si OpenXava ha creado antes alguno de esa clase. Ver la decisión 1 en el apartado 7.

### 3.5. Entidad sin static

Con acceso por campo, Hibernate puede fallar al mapear `em` **antes** de que haya metamodelo, y el programador vería un error poco claro. Por eso:

- Si falla la creación de la factoría, se revisan las clases de `AnnotatedClassParser.getManagedClassNamesFromFileClassPath()`. Si alguna tiene un campo mal declarado, se lanza nuestro error con el original como causa.
- Si la factoría se crea, por ejemplo con un campo `transient`, el error lo da la validación normal.

Ese método solo encuentra `@Entity` en el directorio de clases de la aplicación. Para el resto quedaría el error de Hibernate.

### 3.6. Recarga en caliente

`HotswapPlugin` no cuenta los campos `static` como persistentes. Añadir `em` en caliente a una entidad no recrea la factoría y quedaría a `null`.

Solución: en `XPersistence.reset()`, que se ejecuta al inicio de cada petición, comparar `Hotswap.getModelVersion()` con la última versión vista. Si ha cambiado, volver a inyectar las entidades conocidas y vaciar la caché de campos. Sin HotswapAgent, `getModelVersion()` devuelve 0 inmediatamente.

Las entidades nuevas ya incrementan `persistentModelVersion`, que recrea la factoría.

Falta comprobar si `getModelVersion()` cambia al modificar solo una acción, un calculador o un validador. Si no, la caché de campos no se vaciaría y hará falta otra señal.

## 4. Fases

Cada fase termina con `mvn compile`. Los tests los ejecuta Javier desde el IDE, según `AGENTS.md`.

### Fase 0. Prueba de viabilidad

Código desechable para responder a:

- [x] ¿Hibernate y Envers ignoran el campo `static` anotado? **Sí**, en `@Entity`, `@Embeddable` y `@MappedSuperclass`, sin columnas nuevas. `getManagedTypes()` devuelve los tres.
- [x] ¿Qué error da Hibernate con el campo sin `static`? Con acceso por campo, `Could not determine recommended JdbcType for Java type 'jakarta.persistence.EntityManager'`, sin clase ni campo. Con acceso por propiedad o `transient` la factoría se crea, y debe fallar nuestra validación.
- [ ] ¿Está inyectado `em` antes de la primera acción en Tomcat embebido, WAR, Spring Boot y XavaPro? Solo revisado en el código (apartado 3.4). Falta probarlo arrancando, y XavaPro.
- [x] ¿Forzar la inyección en `setPersistenceUnit()` rompe o ralentiza los tests actuales? Según el código, con `hibernate.default_schema` el método ya crea una factoría, y la inyección al crearla la cubre. Sin él (`companyA`, `companyB`) se adelanta la creación. No medido.
- [x] ¿Funciona `jakarta.persistence.validation.factory`? **Sí**, al guardar. La factoría de `validation.xml` se puede envolver, obteniendo su nombre con `getBootstrapConfiguration()`.

**Criterio de parada:** si no se puede garantizar `em` en entidades creadas con `new`, tanto en web como en JUnit, no se sigue y nos quedamos con `XPersistence`.

### Fase 1. Núcleo

- [x] Tests unitarios de `PersistenceContextInjector`. `PersistenceContextInjectorTest` en `byfeature`, sin base de datos.
- [x] Proxy, inyección, validaciones y mensajes. `org.openxava.jpa.impl.PersistenceContextInjector`. Mensajes en los 14 idiomas; ja, zh y ru estan en ingles, pendientes de traduccion real.

### Fase 2. Entidades

- [ ] Tests de entidades.
- [ ] Inyección al crear la factoría y desde `setPersistenceUnit()`.
- [ ] Diagnóstico del campo sin `static`.
- [ ] Clases transitorias.

### Fase 3. Acciones, calculadores y validadores

- [ ] Adaptar los ejemplos de `openxavatest` del apartado 5.2.
- [ ] Enganches en `ModuleManager`, `MetaCalculator`, `MetaValidator` y `MetaValidatorFor`.
- [ ] `ConstraintValidatorFactory` en sus dos puntos.

### Fase 4. Recarga en caliente

- [ ] Reinyección en `XPersistence.reset()`.
- [ ] Invalidar la caché al cambiar acciones, calculadores y validadores.
- [ ] Prueba manual del apartado 5.3.

### Fase 5. Documentación y cierre

- [ ] Documentación en inglés y español, y changelog.
- [ ] Suite completa de `openxavatest` y pruebas con XavaPro.
- [ ] Borrar este fichero.

## 5. Tests

Se agrupan casos en pocos métodos, para no alargar las suites.

### 5.1. Nuevo `PersistenceContextTest`

En `org.openxava.test.tests.byfeature`, sin navegador y con la unidad `junit`.

**`testEntityManagerInjectedInEntities`**
- Un `new` de una entidad que usa `em` funciona sin haber llamado a `getManager()`.
- Funciona también en un método estático y con `em` heredado de una `@MappedSuperclass`.

**`testSameSemanticsAsXPersistence`**
- Lo guardado con `em` se ve desde `XPersistence.getManager()`, y al revés.
- Tras `commit()`, `em` sigue funcionando con un manager nuevo.
- Tras `rollback()`, no queda nada guardado.
- Dos hilos usan managers distintos (se compara `em.getDelegate()`).
- `getSingleResult()` sin datos lanza `NoResultException`.
- `toString()` no activa un manager, comprobado con `isManagerActive()`.
- `persist()` ejecuta `@PreCreate`.

**`testInstanceInjection`**
- Un calculador y un validador creados por OpenXava reciben `em` en un campo de instancia, también heredado.
- Un campo `static` también funciona en ellos.
- El calculador sigue siendo serializable después de inyectarlo.

**`testWrongDeclarations`**
- Un caso por fila de la tabla del apartado 3.2, comprobando que el mensaje cita clase y campo.
- Usa clases normales dentro del test. Una entidad mal declarada en el modelo impediría arrancar toda la aplicación.

Los campos `static` conservan su valor durante toda la JVM. El primer caso solo demuestra algo si `PersistenceContextTest` se ejecuta **solo, en una JVM nueva**.

### 5.2. Ejemplos adaptados en openxavatest

Se convierten unos pocos para probar el recorrido real, y el resto sigue con `XPersistence` para probar que conviven.

| Tipo | Clase | Cobertura |
|---|---|---|
| Acción | `CreateUsingJPAAction` | `ApplicantTest`, que ejecuta `JPACRUD.create` |
| Calculador | `NextNumberForHunterAndHound` | Localizar su test de módulo, o añadirlo |
| Entidad | `Carrier`, con usos en métodos de instancia y estáticos | Localizar sus tests |
| Validador de OpenXava | Por elegir | Ampliar un test de módulo existente |
| `ConstraintValidator` | Por elegir | Probar al guardar desde un módulo y con `em.persist()` |

### 5.3. Pruebas manuales

- Recarga en caliente: con la aplicación arrancada, añadir `em` a una entidad y a una acción, y usarlo sin reiniciar.
- Quitar `static` en una entidad y comprobar que el error es comprensible.
- Arrancar con Spring Boot y con WAR en Tomcat.

### 5.4. Regresión mínima

`JPATest`, `POJOTest`, `AnnotatedPOJOTest`, `MapFacadeTest`, `DescriptionsListTest`, `ApplicantTest`, `AuthorTest` y los tests multiesquema.

## 6. Documentación

En `openxava-doc/web/docs`, siempre en `_en` y `_es`.

| Fichero | Cambio |
|---|---|
| `jpa` | Sección principal: declaración, equivalencia con `XPersistence`, transacción por petición, por qué es `static`, hilos y limitaciones |
| `controllers` | Apartado `@PersistenceContext` tras `@Inject`, con una acción de ejemplo y enlace a `jpa` |
| `model` | Ejemplo en una entidad, y mención en calculadores y validadores |

Texto base para explicar el `static`:

> En entidades el campo es `static` para que funcione también en los objetos que creas con `new`. Es seguro entre hilos: `em` no es el `EntityManager` real, sino un proxy que usa el del hilo actual.

Debe quedar claro que:

- Es la anotación de JPA con las reglas de transacción de OpenXava, no las de Spring.
- `@Inject` es para objetos de sesión y `@PersistenceContext` para el `EntityManager`.
- `XPersistence` sigue siendo necesario para `commit()`, `rollback()` y para cambiar de unidad o esquema.
- Dentro de un proyecto conviene elegir un estilo y mantenerlo.

No se reescriben los ejemplos existentes en esta entrega.

Changelog de `openxava`:

```text
- @PersistenceContext to inject the EntityManager in actions, calculators, validators and entities.
```

El `@since` se toma de la versión en desarrollo al implementar.

## 7. Decisiones pendientes

1. **Calculadores, validadores y acciones creados con `new`.** Propongo documentar la limitación y recomendar `XPersistence` en ese caso.
2. **`unitName = "default"`.** Propongo dar error, como cualquier otro `unitName`. La alternativa es admitirlo si coincide con la unidad predeterminada, pero sería engañoso tras cambiar de unidad en ejecución.
3. **Validación con usuarios.** Antes de la fase 1, enseñar una entidad y una acción de ejemplo a dos o tres programadores de Spring que no conozcan OpenXava.

## 8. Riesgos

| Riesgo | Mitigación |
|---|---|
| `em` a `null` por inyectar tarde | Fase 0 con criterio de parada |
| `setPersistenceUnit()` más lento o con efectos nuevos | Una vez por unidad, y sin fallar si no hay conexión |
| Olvidar `static` en una clase JPA | Error claro y diagnóstico al fallar Hibernate |
| Asignar un campo `static` inicializa la clase | Solo afecta a clases que usan la anotación |
| Conflicto con un `ConstraintValidatorFactory` propio | Delegar en el configurado |
