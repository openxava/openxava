# Plan: ordenación de listas desde el chat IA (OpenXava 8.1)

## Objetivo

Permitir que el usuario ordene la lista del módulo actual mediante el chat IA, igual que ya
puede filtrarla. Prompts reales que deben funcionar:

- *"Ordena por nombre"*
- *"Mostrar todos pero ordenados descendentemente"* (anula el filtro existente)
- *"Filtra las últimas facturas por fecha descendente"* (el LLM decide qué son "las últimas")

Alcance: solo la lista que muestra el módulo. No se toca `findEntitiesByCondition`.

## Situación actual

- `filterList` (`EntityTools`) no modifica el `Tab` en el servidor: guarda
  `pendingFilterValues`, `ChatEndpoint` envía `__FILTER_LIST__:{...}` y `openxava.filterList`
  (`openxava.js`) rellena los campos de condición y ejecuta `List.filter`.
- `__REFRESH_UI__` ejecuta `List.filter` en modo lista (`chat.js`).
- `Tab.filter()` y `Tab.createConfiguration()` no tocan el orden: un `List.filter` conserva el
  orden del `Tab` y lo guarda en la configuración/preferencias.
- `Tab.orderBy(String)` solo alterna el sentido (es el clic en la cabecera). No hay forma
  pública de fijar un orden con sentido explícito ni de quitar el orden.
- El LLM no conoce la fecha actual (la API de OpenAI no la inyecta y nosotros tampoco).

## Diseño detallado

### 1. `org.openxava.tab.Tab`: nuevos métodos públicos (`@since 8.1`)

- `orderBy(String property, boolean descending)`
  - Fija el orden principal de forma determinista.
  - Mismo comportamiento que `orderBy(String)` respecto a `orderBy2`: si la propiedad no es
    la actual, el orden principal anterior pasa a secundario (como al hacer clic en la
    cabecera). Después fuerza `descendingOrder = descending`.
  - Implementación prevista: si `property` es distinta de `orderBy` delegar en
    `orderBy(property)`, si no llamar a `setConditionParameters()`; luego asignar
    `descendingOrder` y `condition = null`.
- `removeOrder()` (nombre a confirmar al implementar, siguiendo la nomenclatura del `Tab`)
  - Quita el orden explícito: `orderBy`, `orderBy2` a `null` y ambos `descending` a `false`,
    `condition = null`. La lista vuelve al orden por defecto (`@Tab(defaultOrder)` o natural).
  - Necesario para *"Quita la ordenación"* y para que los tests dejen las preferencias como
    estaban, ya que el orden se persiste en la configuración del `Tab`.

### 2. `EntityTools.getCurrentModuleContext()`: más contexto

Nueva línea de contexto, por ejemplo:

```
[Context: today is 2026-12-10. The user is currently viewing the Invoice module in list mode, ordered by date descending]
```

- **Fecha actual** (`LocalDate.now()`, ISO `yyyy-MM-dd`) siempre, en cualquier modo.
  Coincide con el formato de fechas que exige `filterList`.
- **Orden actual** solo en modo lista, obtenido del `xava_tab` del módulo actual:
  `ordered by <propiedad> ascending|descending` o `default order` si `getOrderBy()` es `null`.
  Permite resolver *"ordenados descendentemente"* sin propiedad (invertir la columna actual).

### 3. `EntityTools`: nueva tool `orderList`

```
orderList(String entity, String property, boolean descending)
```

- Descripción `@Tool` (en inglés, estilo de las existentes): ordenar la lista visible en la
  UI; no devuelve datos; usar `getEntityProperties` para los nombres exactos; `property`
  vacío quita el orden y vuelve al orden por defecto; si el usuario no indica propiedad
  usar la del orden actual del contexto; para "últimas/más recientes" ordenar
  descendentemente por la propiedad de fecha; combinar con `filterList` cuando el usuario
  también quiera filtrar o ver "todos" (`filterList` con `{}`); `filterList` no cambia el
  orden.
- Validaciones (mismos textos de error con prefijo `ERROR:` que `filterList`, para que el
  LLM reaccione igual):
  - Hay módulo actual y coincide con `entity`. Si no: usar `findEntitiesByCondition`.
  - Modo lista. Si no: devolver los datos en el chat, nunca pedir cambiar de modo.
  - Existe `xava_tab`.
  - La lista no está agrupada (`groupBy`). Si lo está: error explicativo.
  - `property` es una columna visible (`tab.getMetaProperties()`) y `tab.isOrderCapable(p)`.
    Si no: error indicando que no es una columna visible/ordenable.
- Acción: `tab.orderBy(property, descending)` o `tab.removeOrder()` si `property` vacío, y
  `refreshUINeeded = true`.
- Refactor mínimo: extraer a un método privado común la obtención y validación del `Tab` del
  módulo actual que hoy está dentro de `filterList`, para que lo usen las dos tools.

### 4. Refresco de la UI

- `ChatServiceImpl.consumeRefreshUINeeded()` debe consultar también `EntityTools` (hoy solo
  mira `EntityModifyTools` y `EntityCreateTools`).
- Solo ordenar: `ChatEndpoint` envía `__REFRESH_UI__`, que ejecuta `List.filter` y conserva
  el filtro visible.
- Filtrar y ordenar en el mismo mensaje: `__FILTER_LIST__` tiene prioridad en `ChatEndpoint`
  y su `List.filter` ya muestra el nuevo orden. Hay que consumir igualmente el flag de
  refresco para que no quede pendiente para el siguiente mensaje (revisar el `else if`
  actual de `ChatEndpoint`).
- No hacen falta cambios en `chat.js` ni en `openxava.js`.

### 5. Prompt de sistema (`ChatServiceImpl.Assistant`)

Nueva regla (inglés, mismo estilo):

- Para ordenar la lista del módulo actual en modo lista usar `orderList`. Si el usuario
  también filtra o pide "todos", llamar además a `filterList` (con `{}` para "todos").
- "Últimas", "recientes", "más nuevas" implican orden descendente por fecha; para periodos
  relativos ("último mes") usar la fecha de hoy del contexto.

Ajustar la descripción de `filterList` para indicar que no cambia el orden y que para
ordenar se usa `orderList`.

## Fases

### Fase 1: núcleo en `Tab` ✅ FINALIZADA
- Añadir `orderBy(String, boolean)` y `clearOrder()` (se eligió este nombre en vez de
  `removeOrder` porque ya existía un `removeOrder(String)` privado y sigue la convención
  de `clearCondition()`) con Javadoc `@since 8.1`.

### Fase 2: contexto ✅ FINALIZADA
- Fecha actual y orden actual en `getCurrentModuleContext()`.

### Fase 3: tool `orderList` ✅ FINALIZADA
- Tool, validaciones, refactor común con `filterList`, `refreshUINeeded`.
- `ChatServiceImpl.consumeRefreshUINeeded()` y revisión de `ChatEndpoint`.
- Regla en el prompt de sistema y ajuste de la descripción de `filterList`.

### Fase 4: tests (`ChatTest`) ✅ FINALIZADA (pendiente de ejecutar)
Nuevo `testOrderList()` que llama a métodos `assert...`, siguiendo el estilo de
`testFilterList()` (`sendChatMessage`, `waitForChatResponse`, `Thread.sleep(500)`,
`clickNewConversation`). Los prompts están mayoritariamente en inglés con vocabulario
variado (*sort*, *order*, *reverse*, *remove*, *clear*, *reset*) y un par en español
(*"Ordénalas por total descendente"*, *"Quita la ordenación"*) para cobertura multilingüe,
siguiendo la convención de `testFilterList()`. Cada método deja la lista sin orden
(*"Remove the sorting"*, *"Clear the sort order"*, *"Reset the ordering"* o
*"Quita la ordenación"*) y sin filtro, porque el orden se persiste en preferencias.

Datos de referencia: Invoice muestra 10 filas (11 facturas desde 2021); columnas
`year, number, date, customer.name, total`. Customer tiene 9 filas; columnas
`number, name, ...`.

- `assertOrderListInModule` (Customer): *"Sort the customers by name"* → fila 0 `Bill Gates`,
  fila 8 `Wim Mertens`. *"Now in reverse order"* → fila 0 `Wim Mertens`, fila 8
  `Bill Gates`. *"Quita la ordenación"* (español) → fila 1 `Javier Corcobado` (orden por
  número).
- `assertOrderKeepsFilter` (Invoice): *"Filter the invoices of year 2025"* → 3 filas;
  *"Ordénalas por total descendente"* (español) → siguen 3 filas, fila 0 total
  `123,420.00`, fila 2 `6,353.71`.
- `assertShowAllOrderedDescending` (Invoice): con filtro de 2025 y orden por fecha
  ascendente (*"Filter the invoices of year 2025 and sort them by date ascending"*),
  *"Show all but ordered descending"* → 10 filas, fila 0 fecha `9/10/2025`.
- `assertLatestInvoicesByDateDescending` (Invoice): *"Filter the latest invoices by date
  descending"* → fila 0 `9/10/2025`, fila 1 `8/17/2025` (válido tanto si el LLM solo ordena
  como si además filtra por un periodo reciente).
- `assertOrderListInDetailModeDoesNotChangeList` (Invoice): en modo detalle, *"Order the
  invoices by date descending"* → respuesta en el chat sin error; al volver a lista,
  fila 0 sigue siendo año `2021`.
- `assertOrderByNotVisibleColumnFails` (Invoice): *"Order by tax percentage"*
  (`taxPercentage`, no está en la lista) → la lista no cambia y la respuesta lo explica.
- Verificar al ejecutar si el orden persistido en preferencias afecta a otros tests de
  `ChatTest` y, si es así, reforzar la restauración.

### Fase 5: documentación y changelog
- `openxava-doc/web/docs/ai-chat_en.html`: nueva sección
  `<h3 id="sorting-lists">Sorting lists <em>(new in v8.1)</em></h3>` tras "Filtering lists",
  con los prompts de ejemplo, combinación con filtros y comportamiento en modo detalle/otro
  módulo. Entrada en el índice: `Sorting lists (new in v8.1)`. Mencionar "sort" en la
  introducción junto a "query, filter, create and even modify".
- `openxava-doc/web/docs/ai-chat_es.html`: lo mismo,
  `<h3 id="ordenar-listas">Ordenar listas <em>(nuevo en v8.1)</em></h3>` y en el índice
  `Ordenar listas (nuevo en v8.1)`.
- `openxava/changelog.txt`: entrada al principio, en inglés y presente, máximo 108 columnas,
  p. ej. `- AI chat sorts the list of the current module from natural language.`

## Puntos diferidos

- **Segundo nivel de orden** (*"ordena por cliente y luego por fecha"*). El `Tab` ya soporta
  `orderBy2`/`descendingOrder2`; habría que ampliar `orderList` (p. ej. una lista de
  propiedades con su sentido) y el contexto para informar del orden secundario.
