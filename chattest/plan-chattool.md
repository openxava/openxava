# Plan: tools de negocio con `@ChatTool` en el chat IA (OpenXava 8.1)

## Objetivo

Permitir que el desarrollador aporte al chat IA su conocimiento del negocio **como código**, anotando
métodos de sus entidades con `@ChatTool`. El chat los publica como tools para el LLM, que los llama en
vez de inferir reglas a partir del modelo de datos.

Caso motivador: en el detalle de un pedido, "¿cómo va el balance de este cliente?" debe
responderse con la regla contable de la empresa, no con una interpretación del LLM.

```java
@Entity
public class Customer {

    @ChatTool("Balance of the customer according to the accounts receivable rules of the company")
    public BigDecimal calculateBalance() { ... }

}

@Entity
public class Product {

    @ChatTool("Stock of the product at a given date, rebuilding the stock card")
    public BigDecimal getStockAt(LocalDate date) { ... }

    @ChatTool("Products that need to be replenished according to sales, stock and lead time")
    public static Collection<Product> getProductsToReplenish() { ... }

    @ChatTool(value="Recalculate the minimum stock of the product", modifiesData=true)
    public void recalculateMinimumStock() { ... }

}
```

## Diseño detallado

### 1. La anotación

`org.openxava.annotations.ChatTool` (`@Retention(RUNTIME)`, `@Target(METHOD)`, `@since 8.1`).

| Atributo       | Tipo      | Por defecto | Significado                                                        |
|----------------|-----------|-------------|--------------------------------------------------------------------|
| `value`        | `String`  | obligatorio | Descripción para el LLM: qué calcula y cuándo usarla. En inglés recomendado, sin i18n. |
| `modifiesData` | `boolean` | `false`     | El método modifica datos: requiere `chatModifyDataAvailable`, hace commit y refresca la UI. |

Se usa una anotación propia y no `@Tool` de langchain4j para no atar la API pública de OpenXava a una
librería que cambia de versión con frecuencia, y para poder añadir metadatos propios (`modifiesData`).

### 2. Tipos de métodos soportados

- **Método de instancia** (`public`, no estático): opera sobre un registro concreto. El framework expone
  al LLM un parámetro extra `key` (el `hiddenKey`, igual que en `getEntityDetails`/`updateEntity`),
  carga la entidad con `MapFacade.findEntity(modelName, key)` e invoca el método sobre ella.
- **Método estático** (`public static`): consultas que cruzan registros o módulos. Sin parámetro `key`.
- Se buscan también en superclases (`@MappedSuperclass`, por ejemplo `Identifiable` o una base del
  usuario), usando `getMethods()` del POJO.

### 3. Parámetros soportados

| Tipo Java                                                  | Lo que recibe el LLM                      | Conversión                                      |
|------------------------------------------------------------|-------------------------------------------|-------------------------------------------------|
| `String`                                                   | string                                    | directa                                         |
| `int/long/short/Integer/Long/Short`, `BigDecimal`, `double/float` | integer / number                   | numérica                                        |
| `boolean/Boolean`                                          | boolean                                   | directa                                         |
| `LocalDate`, `java.util.Date`, `LocalDateTime`             | string ISO (`yyyy-MM-dd`)                 | parseo ISO, como `parseValue` de `BaseEntityTools` |
| `enum`                                                     | string con `enum` de valores en el schema | `Enum.valueOf`                                  |
| Entidad (`@Entity`)                                        | objeto JSON con su `hiddenKey`            | `MapFacade.findEntity`                          |
| `Collection<Entidad>` / `List<Entidad>`                    | string `condition` (ver §7)               | lista actual o consulta por condición           |

Un método con algún parámetro de tipo no soportado **no se publica**: se emite un `log.warn` con el
motivo al arrancar y la aplicación sigue funcionando. Nunca se lanza una excepción en el arranque.

**Nombres de parámetros**: las tool specs se construyen a mano con `JsonObjectSchema`, así que el
nombre lo elegimos nosotros. Si la clase se compiló con `-parameters` (`Parameter.isNamePresent()`) se
usa el nombre real; si no, `arg0`, `arg1`… (ver D1).

### 4. Valor devuelto

Se convierte a `String` para el LLM con un formateador propio:

- `null` / `void`: `"null"` o `"Done"`.
- Tipos simples, `BigDecimal` (con `toPlainString`) y fechas (ISO): `toString`.
- Entidad: mapa con su `hiddenKey` y los miembros de su vista por defecto, usando
  `MapFacade.getValues`, igual que `getEntityDetails`. Así se evita navegar el grafo JPA entero.
- `Collection`/array de entidades: array JSON de lo anterior, con el mismo límite de 600 registros que
  las tools existentes.
- `Map`, `Collection` de simples, POJOs: JSON con `org.json` (ya es dependencia de openxava).

### 5. Nombre y descripción de la tool

- Nombre: `<Entidad>_<método>`, por ejemplo `Customer_calculateBalance`. Es válido para OpenAI
  (`^[a-zA-Z0-9_-]{1,64}$`). Si hay sobrecarga se añade un sufijo numérico y un `log.warn`.
- Descripción enviada: `"[Business tool of <Entidad>] " + value`, más una coletilla automática para
  los métodos de instancia: prohíbe inventar la clave e indica cómo obtenerla (`getCurrentDisplayedEntity`,
  la referencia en `getEntityDetails` si el registro actual es de otra entidad, o
  `findEntitiesByCondition`).

### 6. Registro y ejecución

Nuevas clases en `org.openxava.chat.impl`:

- **`ChatToolsRegistry`** (estático, con caché perezosa): recorre
  `AnnotatedClassParser.getManagedClassNames()` (público, estático, cacheado con invalidación por
  hotswap; usa el metamodelo JPA, ya usado por `AllModulesNamesProvider`), carga cada clase con
  `Class.forName`, filtra las anotadas con `@Entity` (descarta `@Embeddable`), localiza los métodos
  `@ChatTool`, los valida y construye un descriptor inmutable por método: entidad (nombre simple de la
  clase, que es el nombre de modelo en OpenXava), `Method`, instancia o estático, `ToolSpecification`,
  convertidores de parámetros y `modifiesData`. Se calcula una sola vez por versión del modelo
  (invalidar la caché cuando cambie `Hotswap.getPersistentModelVersion()`, igual que hace
  `getManagedClassNames()`). NO usar `MetaComponent.getAll()`: itera `packages.properties`, un
  mecanismo de las aplicaciones XML antiguas que no existe en las aplicaciones JPA modernas.
- **`BusinessTools extends BaseEntityTools`** (una instancia por sesión, como `EntityTools`): construye
  el `Map<ToolSpecification, ToolExecutor>` para la sesión y ejecuta las llamadas. Hereda
  `checkEntityAvailable`, `getTab`, `refreshUINeeded` y `setSession`.

Integración con langchain4j 1.18.1: `AiServices.tools(Map<ToolSpecification, ToolExecutor>)` convive con
`tools(Object...)` (verificado en la fase 0: ambos acumulan en las mismas listas internas de
`ToolService`). Se usa el mapa estático en la creación del `Assistant`, igual que el resto de tools por
sesión.

Flujo de una llamada (`ToolExecutor.execute`):

1. `setupWindowId()`.
2. **Permisos**: `checkEntityAvailable(entidad)`. Mismo criterio que `updateEntity`: acceso al módulo,
   sin comprobar acciones de XavaPro (eso se revisará en 8.1.1 junto con update y create).
3. Parsear los argumentos JSON y convertirlos (§3). Si un argumento no es válido, devolver
   `"ERROR: ..."` explicando el formato esperado, para que el LLM reintente.
4. Si es de instancia: cargar la entidad por `key`. Si no existe, devolver error.
5. Invocar por reflexión. Desenvolver la `InvocationTargetException` y devolver su mensaje como
   `"ERROR: ..."`. Las `ValidationException` de OpenXava se traducen con sus mensajes, como en
   `EntityCreateTools`.
6. **Transacción**:
   - `modifiesData=false`: `XPersistence.rollback()` siempre, para que nada que el método toque por
     error se grabe con el `commit()` del `finally` de `ChatEndpoint.onMessage`.
   - `modifiesData=true`: `XPersistence.commit()` si va bien, `rollback()` si falla. Si va bien,
     `refreshUINeeded = true`.
7. Formatear el resultado (§4) y escribir logs `[TOOL]` con tiempo, igual que el resto de tools.

En `ChatServiceImpl`:

- Crear `BusinessTools` por sesión (`businessToolsMap`), igual que `EntityModifyTools`.
- Publicar solo las tools cuya entidad esté en `getAvailableEntityNames()` de la sesión, y las
  `modifiesData` solo si `XavaPreferences.isChatModifyDataAvailable()`.
- Añadirlas a `setSession`, `clearMemory` y `consumeRefreshUINeeded`.

### 7. Contexto: registro actual y lista actual

- **Registro actual**: no requiere nada nuevo. El LLM obtiene la clave con
  `getCurrentDisplayedEntity()`. Si la tool es de otra entidad (cliente desde un pedido), sigue la
  referencia con `getEntityDetails`, comprobando en la fase 0 que el valor de la referencia incluye su
  clave. Se ejecuta sobre los **datos grabados**, no sobre los cambios sin grabar de la vista; hay que
  documentarlo. Con un registro nuevo sin clave la tool no puede ejecutarse y el LLM lo explica.
- **Lista actual**: los parámetros `Collection<Entidad>` se exponen al LLM como un string `condition`
  con la misma semántica que `generateReport`: **vacía = la lista que se ve en pantalla** (clonando el
  `xava_tab` del módulo, con su filtro, condición base y `@Tab(filter)`); si no está vacía, se crea un
  `Tab` con `setBaseCondition(normalizeCondition(...))`. Se reutiliza el código de los caminos 1a/1b de
  `generateReport`, extraído a un método común. Las claves del `Tab` se convierten en entidades
  cargadas por bloques, sin límite de registros (ver D3).

### 8. Refresco de la UI

Se reutiliza el mecanismo existente: `refreshUINeeded` → `ChatEndpoint` envía `__REFRESH_UI__` →
`chat.js` ejecuta `List.filter` en modo lista o `CRUD.refresh` en modo detalle. `CRUD.refresh` recarga
desde la base de datos y **descarta cambios sin grabar** de la vista, por eso solo se refresca con
`modifiesData=true`.

### 9. System prompt

Regla **descartada**: el experimento de la fase 4 demostró que no hace falta; la parte de obtener la
clave ya está en la descripción de las tools (§5). Se conserva como referencia:

> 8. Tools named `Entity_method` are business tools provided by the application, encoding the official
> business rules. When a business tool answers the question (balances, stocks, totals, etc.), ALWAYS
> use it instead of calculating the result from raw data, and do not ask the user to choose an
> interpretation. If it requires the key of a record, obtain it first (current record, references of
> getEntityDetails or findEntitiesByCondition).

### 10. Casos de prueba en chattest

Cambios en el modelo, con reglas **deliberadamente no deducibles** del modelo de datos, para comprobar
que el LLM usa la tool y no infiere:

- `Customer.calculateBalance()` (instancia, sin parámetros): la suma de los totales de sus facturas
  no pagadas más una tarifa interna fija por factura impagada. Implementado en la fase 1 con un nuevo
  campo `Invoice.paid` (`@Hidden`, fuera de vistas y tabs), que el LLM no puede ver ni adivinar; la
  alternativa "más de 30 días" se descartó porque todos los datos de prueba son antiguos y la regla
  degeneraría. La tarifa interna no está guardada en ninguna entidad, así que el resultado no puede
  deducirse combinando los datos visibles. El método no se llama `getBalance()` porque entonces
  OpenXava lo interpretaría como una propiedad calculada JavaBean y las tools genéricas podrían
  exponerlo incluso antes de implementar `@ChatTool`.
- `Product.getQuantitySold(int year)` (instancia, con parámetro simple): unidades en facturas
  **cobradas** (`paid`), porque la empresa solo reconoce la venta al cobrarla. La regla original
  (todas las facturas) se descartó en la fase 1 porque era deducible sumando los detalles visibles:
  `assertChatToolInstanceMethodWithParams()` salía verde sin implementar la feature.
- `Customer.getBestCustomer(LocalDate from, LocalDate to)` (estático, con parámetros fecha, devuelve
  una entidad): solo tienen en cuenta las facturas **cobradas**, usando el `paid` oculto, porque la
  empresa reconoce al mejor cliente por ventas cobradas.
- `Customer.getTotalBalance(Collection<Customer> customers)` (estático, lista actual o condición): la
  suma de los balances más una tarifa oculta fija de 12,41 por consulta. Sin una
  regla sobre el conjunto, el LLM puede llegar al resultado sumando `calculateBalance()` por cliente.
  La descripción no revela la tarifa.
- `Product.calculateLoyaltyPoints(Customer customer)` (instancia, con parámetro de tipo entidad):
  unidades en facturas cobradas multiplicadas por un factor oculto de 37.
- `Invoice.applyDiscount(BigDecimal percentage)` con `modifiesData=true` (modifica `unitPrice` de los
  detalles; el total visible cambia tras el refresco).
- Un método que lanza `ValidationException` en ciertos casos (error de negocio explicado al usuario).

Un único test nuevo en `ChatTest`, `testChatTool()`, que llama a métodos privados `assertXXX()`,
siguiendo la convención de `testFilterList`, `testOrderList` o `testGenerateReport`. Cada `assertXXX()`
empieza con `goModule(...)` y `clickNewConversation()`. Valores esperados calculados a mano sobre
`chattest/data`:

- `assertChatToolInstanceMethod()`: en el detalle de Javier Corcobado, "¿cuál es el balance de este
  cliente?" → 6.391,24 (su factura 2021/2 de 54.450,00 está pagada; queda la de 6.353,71 más 37,53 de
  tarifa interna; la suma de todas sería 60.803,71).
- `assertChatToolFollowReferenceFromInvoice()`: en el detalle de la factura 2024/1, "¿cómo va el
  balance de este cliente?" → 61.747,53 (Carlos Ann; 61.710,00 más 37,53 de tarifa interna; la suma
  de todas sería 76.968,10).
- `assertChatToolInstanceMethodWithParams()`: unidades de Learn OpenXava by example vendidas en 2025 → 12 (19 en la no cobrada 2025/1 + 12 en la cobrada 2025/3; sumar todo lo visible daría 31).
- `assertChatToolStaticMethod()`: mejor cliente de 2025 → Marissa Mayer (su factura de 17.198,94 está
  cobrada; John Cage suma 123.420,00 pero está impagada). Sumando los totales visibles saldría
  John Cage. Se pide un año concreto para que el valor esperado no dependa de la fecha actual.
- `assertChatToolModifiesData()`: descuento del 50% a la factura 2023/1: total 23.060,18 → 11.530,09.
  Restaura con un descuento del -100% (factor 2 exacto). Nota: `applyDiscount` recalcula `amount`,
  `tax` y `total` porque `@Calculation` solo actúa en la capa de UI, no en la lógica de negocio.
- `assertChatToolValidationError()`: descuento del 80% → el usuario ve el límite del 50% y la factura
  no cambia. `applyDiscount` es también el método que lanza `ValidationException`.
- `assertChatToolCurrentList()` (verde en la fase 5): filtrar clientes y preguntar "¿cuál es el
  balance total de estos clientes?" → 68.151,18 para los clientes de España (68.138,77 + 12,41);
  después con un filtro explícito distinto del visible → 23.381,16 para Bélgica (23.368,75 + 12,41).
- `assertChatToolRewordedQuestionAndRecordChange()` (fase 4): con una redacción alejada de la
  descripción, el balance de Javier Corcobado → 6.391,24; después, sin conversación nueva, en el
  detalle de Wim Mertens → 23.368,75.
- `assertChatToolEntityParameter()`: en el detalle de XavaPro Enterprise, puntos de fidelidad de Bill
  Gates → 1.628 (44 unidades cobradas en la factura 2022/2 por 37). Puede salir verde sin cambios, si
  el LLM acierta la clave a pesar del schema genérico.
- Sin XavaPro en chattest, el filtrado por permisos se prueba con un test unitario de `BusinessTools`
  o queda como prueba manual en una app con XavaPro.

## Fases

Enfoque: tests primero. La fase 1 deja el modelo y `testChatTool()` completos y en rojo; cada fase
siguiente implementa una parte e indica qué `assertXXX()` deben pasar a verde al terminarla.

Orden de ejecución: la fase 5 va antes que la 4. Se conserva la numeración original.

### Fase 0: verificaciones previas (spike) — COMPLETADA
- [x] Confirmar que `AiServices.tools(Map<ToolSpecification, ToolExecutor>)` y `tools(Object...)`
      funcionan juntos en 1.18.1. CONFIRMADO: ambos acumulan en `ToolService.toolSpecifications` y
      `toolExecutors` sin reemplazarse (fuente de 1.18.1).
- [x] Confirmar que `getEntityDetails` de `Invoice` devuelve la clave de `customer`, necesaria para
      seguir la referencia. CONFIRMADO: `customer` está en la vista de Invoice; `createMembersNames`
      produce un submapa no nulo para la referencia y `MapFacadeBean.getValues` aplica `addKey` en cada
      nivel con `includeKey=true`, así que el submapa `customer` incluye siempre su clave.
- [x] Confirmar que `MetaComponent.getAll()` es asequible en la primera creación del `Assistant`.
      NO ES EL MECANISMO CORRECTO: itera `packages.properties`, de las aplicaciones XML antiguas, que no
      existe en las aplicaciones JPA modernas. El mecanismo correcto es
      `AnnotatedClassParser.getManagedClassNames()` (público, estático, cacheado con invalidación por
      hotswap, usa el metamodelo JPA, ya usado por `AllModulesNamesProvider`). Coste asumible: cacheado
      tras el primer uso. Diseño actualizado en §6.

### Fase 1: anotación, modelo de chattest y tests en rojo — COMPLETADA
- [x] `org.openxava.annotations.ChatTool` con Javadoc y `@since 8.1` (necesaria para compilar el
      modelo).
- [x] Añadir `-parameters` al `maven-compiler-plugin` de `chattest/pom.xml` (D1).
- [x] Modificar el modelo de chattest: los métodos `@ChatTool` de §10 en `Customer`, `Product` e
      `Invoice`, y los datos de prueba necesarios en `chattest/data`. HECHO: columna `PAID` añadida a
      la tabla INVOICE del script HSQLDB (pagadas: 2021/2, 2022/2, 2023/2 y 2025/3).
- [x] Calcular a mano los valores esperados sobre los datos de prueba.
- [x] `testChatTool()` con todos los `assertXXX()` de §10, incluido el de lista actual. Todos en rojo.

### Fase 2: registro y ejecución — COMPLETADA
- [x] `ChatToolsRegistry`: descubrimiento, validación de firmas, `log.warn` en los casos no soportados,
      construcción de `ToolSpecification` (nombre, descripción, schema de parámetros).
- [x] Convertidores de parámetros (§3, salvo `Collection<Entidad>`).
- [x] Carga de la instancia por `key`, invocación y desenvolvimiento de excepciones.
- [x] Formateador de resultados (§4).
- [x] Transacciones según `modifiesData` (§6.6).
- Sin integración en el chat todavía: `testChatTool()` sigue en rojo.

### Fase 3: integración en el chat — COMPLETADA
- [x] `BusinessTools` por sesión en `ChatServiceImpl`: filtro por permisos y por
      `chatModifyDataAvailable`, `setSession`, `clearMemory`, `consumeRefreshUINeeded`.
- Resultado: `testChatTool()` completo en verde en 3 de 3 pasadas, sin system prompt nuevo. También
  `assertChatToolCurrentList()`, aunque `getTotalBalance()` no se publica: el test no detecta la
  ausencia de la fase 5 y hay que endurecerlo.

### Fase 5: parámetros `Collection<Entidad>` (lista actual / condición) — HECHA
Utilidad: reglas sobre el conjunto que no son una suma, y listas grandes, donde una llamada por
registro es lenta, cara y propensa a errores.

Primero, los tests:
- [x] Añadir la tarifa oculta por consulta a `Customer.getTotalBalance()` y ajustar los valores
      esperados de `assertChatToolCurrentList()` (§10). Debe quedar en **rojo** antes de seguir.
- [x] Añadir un método `@ChatTool` con un parámetro de tipo entidad y su `assertXXX()` dentro de
      `testChatTool()`.

Después, la implementación:
- [x] Usar `createKeySchema()` para los parámetros de tipo entidad en `ChatToolsRegistry`.
- [x] Extraer de `generateReport` la obtención del `Tab` (caminos 1a/1b) a un método común:
      `EntityTools.createListTab()`, que `BusinessTools` reutiliza.
- [x] Convertidor `Collection<Entidad>`/`List<Entidad>`: el LLM recibe un string `<parámetro>Condition`
      (p. ej. `customersCondition`).
- [x] Validación: "estos clientes" frente a filtro explícito, cubierta por
      `assertChatToolCurrentList()`. `testChatTool()` en verde 4 veces seguidas.
- Verde: `testChatTool()` completo, con los tests endurecidos.

### Fase 4: system prompt — HECHA, regla descartada
Experimento para decidir si la regla 8 (§9) hace falta. Una regla de más puede empeorar otros casos.
- [x] `assertChatToolRewordedQuestionAndRecordChange()`: redacción alejada de la descripción y
      cambio de registro sin abrir una conversación nueva.
- [x] Ejecutar `testChatTool()` varias veces **sin** la regla: verde 4 veces seguidas.
- [x] Prueba puntual con descripciones `@ChatTool` pobres, como las que escribirán algunos
      desarrolladores, restaurándolas después: verde 3 veces seguidas.
- Resultado: no se añade la regla 8 al system prompt.

### Fase 6: documentación y cierre
- [ ] Sección "Business tools with @ChatTool (new in v8.1)" / "Herramientas de negocio con @ChatTool
      (nuevo en v8.1)" en `ai-chat_en.html` y `ai-chat_es.html`, siguiendo el formato de las secciones
      v8.1 existentes. Revisar si la referencia de anotaciones de la doc debe incluirla también.
- [ ] En esa sección, explicar que hay que compilar con `-parameters` para que el LLM vea los nombres
      reales de los parámetros, con el fragmento de `maven-compiler-plugin` para añadir al `pom.xml`.
      Así lo sabe quien empezó con una versión anterior y conserva el `pom.xml` original.
- [ ] En esa sección, advertir del coste de los métodos de instancia: el LLM puede llamarlos registro a
      registro (con 11 productos hizo 55 llamadas); con cientos sería lento y caro. Recomendar métodos
      estáticos para rankings y totales.
- [ ] Añadir `-parameters` al `maven-compiler-plugin` de los arquetipos (D1).
- [ ] Entrada en `openxava/changelog.txt`.
- [ ] Revisar si el inductor `chat_welcome` debe mencionarlo (probablemente no: depende de cada app).
- [ ] Suite de chattest y openxavatest en verde.

## Decisiones

- **D1. Nombres de parámetros: DECIDIDO `-parameters`, sin anotación de parámetro.** openxava, el
  arquetipo y chattest no compilan con `-parameters`. Se añade `-parameters` al `maven-compiler-plugin`
  de los arquetipos y a chattest, y se documenta para proyectos existentes. Si la clase no se compiló
  con `-parameters`, se usan `arg0`, `arg1`… y el desarrollador puede describirlos en el texto de
  `value`. Se descarta una anotación de parámetro, ni `@P` de langchain4j (ata la API pública a
  langchain4j) ni una propia de OpenXava (código más sucio y redundante: el nombre suele bastar y el
  framework genera en el schema el formato a partir del tipo Java).
- **D2. Nombre del atributo: DECIDIDO `modifiesData`.** Verbo en 3ª persona + objeto, como `extendsView`
  (`@View`) o `depends` (`@DescriptionsList`); las mismas palabras que la propiedad
  `chatModifyDataAvailable`, que lo controla. Ninguna anotación actual tiene un atributo sobre modificar
  datos.
- **D3. Límite de registros en `Collection<Entidad>`: DECIDIDO sin límite y sin aviso en el log.** Los
  registros van al método Java, no al LLM, así que la ventana de contexto no se ve afectada (el límite
  de 600 de las tools existentes es por eso). Un límite silencioso daría resultados incorrectos (un
  total parcial presentado como total). El rendimiento de la lógica es responsabilidad del
  programador, como en acciones o calculadores; para volúmenes grandes puede usar un método estático
  sin colección con su propia consulta agregada. El framework debe cargar las entidades de forma
  eficiente (consultas por bloques, no un `findEntity` por clave).

## Diferido (fuera de 8.1)

- Tools en clases fuera de las entidades (opción 2 original), cuando la opción 1 se quede corta. Misma
  anotación y mismo `ChatToolsRegistry`, solo cambia el descubrimiento.
- `@ChatTool` en clases transitorias o embebibles.
- Comprobación de permisos de acciones de XavaPro (8.1.1, junto con `updateEntity` y `createEntity`).
- `toolSearchStrategy` de langchain4j para aplicaciones con muchísimas tools.
- Descripciones con i18n.
