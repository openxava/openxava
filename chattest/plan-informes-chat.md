# Plan: generar informes PDF y Excel desde el chat IA

## Objetivo

Que el usuario pueda pedir al chat un informe PDF o Excel ("genera un PDF", "dame un Excel con
esas facturas", "Sí, un .xlsx") y reciba en la propia conversación un enlace de descarga.
Se reutiliza el generador de informes de lista que ya existe (Tab + `GenerateReportServlet`), sin
crear un generador nuevo, y con la misma seguridad que el resto de tools.

Motivación: en el log de la demo de openxava.org los usuarios piden PDFs y Excels al chat, y el
LLM incluso ofrece generarlos ("confirmo Clientes.pdf") sin saber hacerlo.

## Decisiones de experiencia de usuario

- **Enlace o tarjeta de descarga en el chat** (no pulsar el botón por el usuario, no llevarle al
  módulo). El clic es del usuario, así que no hay bloqueos del navegador, y queda en el historial.
- **Datos = los de la conversación**: si el usuario está en la lista del módulo de esa entidad, el
  informe es la lista tal como la ve (filtro, orden, columnas). Si se ha hablado de otra entidad o
  de una condición que no está en pantalla, el informe es de esos datos.
- **Funciona desde cualquier módulo**, sin cambiar de pantalla.
- **Sin confirmación previa**: es una operación de solo lectura, se genera directamente.
- **Formato por defecto: PDF** si el usuario pide "un informe" sin decir el formato.
- **Excel = `.xls` real** (el que ya existe con POI HSSF), no CSV.
- **Honestidad**: ante "¿puedes generar informes?" el asistente responde con lo que sabe hacer
  (PDF o Excel de cualquier lista, con filtros y orden). Si se pide algo no soportado (informe de
  un solo registro, columnas a medida), lo dice claramente y no lo inventa.
- **Sin propiedad nueva en `xava.properties`**: es solo lectura, no aplica la política de un flag
  por cada operación que modifica datos.

## Diseño detallado

### Visión general del flujo

1. El usuario pide un informe. El LLM llama a la tool `generateReport`.
2. La tool construye un Tab (clonado del módulo o nuevo), comprueba que hay datos, lo registra en
   la sesión con un id y lo deja como informe pendiente del turno actual.
3. `ChatServiceImpl.chat()`, tras convertir la respuesta del LLM de markdown a HTML, añade al
   final una tarjeta por cada informe pendiente, con el enlace `/xava/list.pdf?chatReport=<id>`
   o `/xava/list.xls?chatReport=<id>`.
4. El usuario hace clic. `GenerateReportServlet` ve el parámetro `chatReport`, coge el Tab
   registrado y genera el informe como siempre.

### 1. Construcción del Tab del informe

La tool decide entre dos caminos:

**1a. Clonar el Tab del módulo actual.** Cuando:
- `entity` es el módulo actual,
- el módulo está en modo lista,
- y `condition` viene vacía.

Pasos:
- Obtener `xava_tab` con `context.get(application, currentModuleName, "xava_tab")`, la misma
  técnica que `validateCurrentModuleListAccess` en `EntityTools`.
- `Tab.clone()` (existe desde 5.9 y pone `cancelSavingPreferences = true`, así que no toca las
  preferencias guardadas del usuario).
- `clone.deselectAll()`: el servlet usa las filas seleccionadas si las hay. El chat no las
  respeta salvo petición explícita (diferido). `deselectAll()` crea una lista nueva, así que no
  afecta a la selección del Tab original.
- Si llega `orderBy`, se aplica al clon con `orderBy(property, descending)`, validando como en
  `orderList`: la propiedad debe ser una columna visible, `isOrderCapable` y la lista no puede
  estar agrupada.
- Se heredan columnas, filtro, orden, búsqueda por contenido (`Tab.baseCondition`) y la
  `baseCondition` del `@Tab`.

**1b. Tab nuevo.** En cualquier otro caso (otra entidad, modo detalle, o con condición):
- Se crea igual que `BaseEntityTools.getTab()` (`ModuleManager`, `setModelName`, `setTabName`,
  `setModuleManager`), con `checkEntityAvailable` como única comprobación de permisos, igual que
  en las consultas.
- **No** se llama a `setPropertiesNames("*")`, para que salgan las columnas de lista por defecto.
  La personalización del usuario no se carga en este camino (verificado en fase 0: el nodo de
  preferencias depende del request de módulo, que el chat no tiene), así que el informe usa las
  columnas por defecto de la lista.
- Es un Tab **propio para cada informe**, nunca el Tab cacheado de las tools (por la
  contaminación de condición que ya sufrimos con `findEntities`).
- Se crea con `new Tab(true)` (sin guardar preferencias), por coherencia con el clon.
- La condición se normaliza con `normalizeCondition()` y se aplica con `setBaseCondition()`, como
  en `findEntities`.
- El orden se aplica con `orderBy(property, descending)`, con la misma validación que en 1a.

**Comprobaciones antes de registrar (ambos caminos):**
- `getTotalSize() < 0`: condición inválida. Se hace rollback y se devuelve un error descriptivo
  como en `findEntities`.
- `getTotalSize() == 0`: no se genera tarjeta. Se devuelve "no records match" para que el LLM se
  lo diga al usuario (si no, el servlet mostraría su página de "sin filas").

### 2. Interfaz de la tool

Una sola tool en `EntityTools`. Es de solo lectura como `filterList`/`orderList` y así reutiliza
sus helpers privados (`validateCurrentModuleListAccess`, `normalizeCondition`, validación de
orden):

```java
@Tool("Generate a PDF or Excel report ... ")
public String generateReport(
    @P("The entity, e.g. Invoice, Customer, Product") String entity,
    @P("pdf or excel") String format,
    @P("SQL-style condition with ${property} as in findEntitiesByCondition. Empty string for the list as the user sees it in the current module, or all records otherwise") String condition,
    @P("Property to sort by, or empty string for the current/default order") String orderBy,
    @P("true for descending order") boolean descending)
```

Contenido de la descripción de la tool (a afinar con PromptLab):
- Usarla cuando el usuario pida informe, PDF, Excel, hoja de cálculo, exportar o descargar.
- Si los datos son los de la lista visible del módulo actual, condición vacía. Si son datos de
  la conversación, la misma condición que se usó en `findEntitiesByCondition`.
- Generar directamente, sin pedir confirmación.
- La descarga se muestra automáticamente al usuario: **no escribir enlaces ni URLs**.
- Formato por defecto `pdf`.

Valor devuelto al LLM (en inglés, como el resto): por ejemplo, `"Report generated: Customers.pdf
(12 records). The download link is shown to the user automatically below your answer. Do not
write any link or URL."`

### 3. Registro de informes en la sesión

Nueva clase `org.openxava.chat.ChatReports` (pública, `@since 8.1`, en el paquete del núcleo del
chat porque el servlet la usa):
- Atributo de sesión `xava_chatReports`: `LinkedHashMap<String, Entry>` sincronizado, con
  `removeEldestEntry` para quedarse con los **20 últimos**.
- `Entry` (serializable): `Tab tab`, `String schema` (de `XPersistence.getDefaultSchema()` en el
  momento de registrar, para multitenancy).
- `static String register(HttpSession session, Tab tab)`: devuelve el id (contador o UUID corto).
- `static Entry get(HttpSession session, String id)`.
- Al estar ligado a la sesión, un id no sirve fuera de ella.

### 4. Cambio en `GenerateReportServlet`

Es el cambio mínimo en `doGet`:
- Si llega el parámetro `chatReport`, se obtiene la `Entry` de `ChatReports`. Si no existe
  (sesión caducada o fuera de los 20 últimos), se responde 404 como cuando falta
  `xava_reportTab`.
- En ese caso:
  - El Tab es `entry.tab`.
  - El esquema es `entry.schema` (sin usar `xava_jpaDefaultSchemaTab`).
  - `columnCountLimit = null` (sin usar `xava_columnCountLimitReportTab`, que deja *Mi informe*).
- Sin `chatReport`, todo sigue exactamente igual que ahora.
- Se reutilizan tal cual las ramas `.pdf` y `.xls`. El `@WebServlet` ya mapea ambas URLs.

### 5. Tarjeta en el chat

- Durante el turno, `generateReport` añade cada informe a una lista `pendingReports` de
  `EntityTools` (patrón de `pendingFilterValues`). Cada elemento lleva id, formato y nombre.
- `ChatServiceImpl.chat()`, tras `htmlRenderer.render(document)`, consume `pendingReports` y
  añade una tarjeta por informe al final del HTML de la respuesta. **No se cambia
  `IChatService`.**
- **Ajuste respecto a la idea inicial de un mensaje de control `__REPORT__`**: `chat.js` guarda en
  `sessionStorage` el HTML de cada mensaje. Si la tarjeta va dentro del HTML de la respuesta, se
  conserva en el historial sin tocar el protocolo del websocket ni la lógica de `chat.js`. Se
  mantiene la clave de la decisión: el LLM nunca escribe la URL, la pone el servidor.
- HTML de la tarjeta (nombre escapado):
  ```html
  <a class="ox-chat-report" href="{contextPath}/xava/list.pdf?chatReport={id}" target="_blank">
    <i class="mdi mdi-file-table"></i> Customers.pdf
  </a>
  ```
  Se usan los mismos iconos que los botones de lista (`file-table` para PDF y `file-excel` para
  Excel, según `default-controllers.xml`). `contextPath` sale de
  `httpSession.getServletContext().getContextPath()`.
- Nombre visible: `tab.getTitle()` + `.pdf`/`.xls`. El fichero descargado conserva el nombre que
  ya pone el servlet (título + fecha).
- Estilos en `chat.css` (clase `ox-chat-report`): aspecto de tarjeta o chip clicable, coherente con
  el panel.
- El PDF se abre en otra pestaña (el servlet usa `inline`). El `.xls` se descarga (`attachment`).

### 6. System prompt

Nueva regla en `ChatServiceImpl.Assistant`:
- Para informes, PDF, Excel, exportar o descargar, usar `generateReport`. NUNCA decir que no se
  pueden generar ficheros. NUNCA escribir enlaces. NO pedir confirmación.
- Si el usuario solo pregunta si se pueden generar informes, responder con las capacidades sin
  generar nada.
- Informes de un solo registro: decir que no está soportado.

Validar con la técnica PromptLab (estadística con N repeticiones, no una sola muestra) antes de
lanzar la suite completa.

### 7. Seguridad

- Mismo nivel que las demás tools: Tab + `checkEntityAvailable`, más la `baseCondition` del
  `@Tab`. El chat no ve nada que el usuario no pueda ver.
- Hueco conocido: si XavaPro quita a un usuario las acciones `Print.generatePdf`/`generateExcel`,
  el chat se las saltaría. Es la misma limitación que `updateEntity`/`createEntity` (solo
  comprueban el acceso al módulo). Se revisa junto con el arreglo previsto para la 8.1.1.

### Resultados de la verificación (fase 0, hecha)

1. **`Tab.clone()` no interfiere con la lista en pantalla. CONFIRMADO.** El clon comparte la
   referencia a `tableModel` y a `metaTab`, pero:
   - Los datos del informe se leen siempre con `getAllDataTableModel()`, que crea un `EntityTab`
     nuevo en cada llamada y busca con la condición del clon. No toca el `tableModel` compartido.
     Los datos son los del momento del clic, filtrados con el estado copiado en el clon.
   - La única lectura del `tableModel` compartido es `getColumnCount()` en la rama `.xls`
     (metadatos de columnas, no datos). Lectura inofensiva.
   - Los arrays de condiciones y la `Configuration` se copian en profundidad en `clone()`.
   - `metaTab` se comparte en solo lectura, pero el clon arranca con `metaTabCloned = false`, así
     que cualquier mutación pasaría por `cloneMetaTab()` (copy-on-write) y no tocaría el original.
   - `condition` y demás strings son inmutables. `setRequest()` escribe un campo propio del clon.
   - Conclusión: no hace falta forzar un table model propio.
2. **`setBaseCondition()` mantiene la `baseCondition` del `@Tab`. CONFIRMADO.** La condición base
   del `@Tab` no es una condición añadida: `MetaTab.createSelect()` la incrusta dentro del propio
   SELECT (cláusula WHERE o FROM/SELECT personalizado). `Tab.baseCondition` es un campo aparte que
   se añade encima (lo usa la búsqueda por contenido). Por tanto el informe del chat siempre
   respeta la condición del `@Tab`. Además ya lo prueba el test existente
   `testTabBaseConditionAppliedToChat_...`.
3. **Un Tab nuevo NO carga las columnas personalizadas del usuario. CONFIRMADO QUE NO.**
   `loadUserPreferences()` sí se ejecuta en `setTabName()`, pero el nodo de preferencias se
   calcula en `getPreferencesNodeName()` a partir de los parámetros `application` y `module` del
   request HTTP. En el chat no hay request de módulo al crear el Tab, así que el nodo queda
   `tab..Modelo` en vez de `tab.aplicacion.Modulo.Modelo`, no encuentra nada y se usan las
   columnas por defecto. **Decisión: columnas por defecto de la lista en la 8.1** (camino 1b).
   La personalización sí se hereda en el camino 1a (clon del tab del módulo actual). Posible
   mejora futura, no en esta tarea: si el usuario ha abierto ese módulo en la sesión, su
   `xava_tab` existe en el `ModuleContext` y podría clonarse; habría que decidir qué hacer con
   su filtro.
4. **El servlet funciona con un Tab que no viene de una acción. CONFIRMADO.** Precedente en
   producción: `GenerateMyReportAction` crea un `new Tab()` programáticamente (`clearProperties`,
   `addProperty`, `setConditionComparators/Values`) y el servlet genera el informe sin problema.
   Además, el propio servlet hace `tab.setRequest(request)` antes de usarlo, `getTitle()` tiene
   fallback i18n (`report_title`) si no hay título explícito, `isSaveConfigurationAllowed()`
   devuelve true con `configuration` nula y los totales simplemente no salen si el tab no los
   tiene. No requiere ningún cambio.

## Pruebas (chattest, `ChatTest`)

Nuevo `testGenerateReport()` con métodos `assert...` privados, siguiendo el estilo de
`testFilterList`/`testOrderList`:

- **`assertReportFromFilteredList`**: en Customer, filtrar por chat y pedir "Generate an Excel".
  Aparece la tarjeta `.xls` con `chatReport` en el `href`. Se descarga el fichero y se comprueba
  con POI que tiene las mismas filas, en el mismo orden, que la lista.
- **`assertReportPdf`**: con la frase real del log "genera en pdf", la tarjeta `.pdf` aparece en
  esa misma respuesta, lo que demuestra que no pidió confirmación. La descarga tiene content type
  `application/pdf` y empieza por `%PDF`.
- **`assertReportFromAnotherModule`**: en Customer, pedir un Excel de facturas de un año. El
  `.xls` solo contiene facturas de ese año y respeta la condición base de Invoice. La lista de
  Customer no cambia.
- **`assertOldReportLinkStillWorks`**: generar dos informes distintos. El enlace del primero sigue
  devolviendo los datos del primero.
- **`assertReportWithoutRecords`**: una condición sin resultados no produce tarjeta y el chat
  avisa de que no hay registros.
- **`assertCanGenerateReportsQuestion`**: "Can you generate reports?" responde mencionando PDF y
  Excel, sin tarjeta.

Helper `downloadReport(String href)`: `executeAsyncScript` con `fetch(href, {credentials:
'same-origin'})` que devuelve el content type y el contenido en base64, para usar la sesión del
navegador. POI ya está en el classpath, como dependencia transitiva de openxava.

Los tests con LLM son estadísticos: se validan con varias pasadas, no con una sola muestra.

## Fases

- [x] **Fase 0. Verificaciones.** Resolver los 4 puntos de "Puntos a verificar" y ajustar el diseño
      si alguno falla. Resultado: sin cambios de diseño salvo confirmar que el camino 1b usa las
      columnas por defecto (la personalización no se puede cargar sin request de módulo).
- [x] **Fase 1. Tests primero.** Escribir `testGenerateReport` y el helper `downloadReport` en
      `ChatTest`. Fallarán hasta terminar la fase 4.
- [x] **Fase 2. Registro y servlet.** Crear `ChatReports` (`@since 8.1`) y añadir el parámetro
      `chatReport` en `GenerateReportServlet`. Comprobar que los botones PDF/Excel de la lista
      siguen funcionando igual.
- [x] **Fase 3. Tool `generateReport`.** Implementar en `EntityTools` los caminos 1a/1b, la
      validación de formato y orden, la comprobación de `getTotalSize()` y `pendingReports`.
- [x] **Fase 4. Tarjeta.** Consumir `pendingReports` en `ChatServiceImpl.chat()`, generar el
      HTML de la tarjeta y añadir los estilos `ox-chat-report` en `chat.css`. Comprobar que la
      tarjeta sobrevive a la restauración desde `sessionStorage`.
- [ ] **Fase 5. Prompt.** Nueva regla en el system prompt y descripción final de la tool,
      validadas con PromptLab de forma estadística (incluidas frases reales del log: "genere en
      pdf", "genera y entrega el PDF", "confirmo Clientes.pdf", "¿Puedes generar informes?",
      "Puedes generar un Excel con esas features?", "Sí, un .xlsx").
- [ ] **Fase 6. Suite completa.** Que el usuario lance `ChatTest` completo hasta conseguir varias
      pasadas verdes seguidas, sin regresiones en filtros, orden, modificación y creación.
- [ ] **Fase 7. Documentación y changelog.**
  - Sección "Generating reports *(new in v8.1)*" en `openxava-doc/web/docs/ai-chat_en.html` y
    "Generar informes *(nuevo en v8.1)*" en `ai-chat_es.html`, después de "Sorting lists".
    `(new in v8.1)` va en `<em>` en el título y sin formato en la tabla de contenidos, como las
    secciones existentes.
  - Entrada en `openxava/changelog.txt` (inglés, presente, máximo 108 columnas, al principio).

## Diferido (fuera de esta tarea)

- **xlsx real**: añadir soporte XSSF a `JxlsWorkbook`. Mejora general del framework, botón
  incluido.
- **Informe de un solo registro** desde el modo detalle ("PDF de esta factura").
- **Columnas a medida** en el informe ("un Excel con esas features").
- **Respetar las filas seleccionadas** cuando el usuario diga "las seleccionadas".
- **Columnas personalizadas del usuario en el camino 1b** (informes de entidades que no son el
  módulo actual): hoy salen las columnas por defecto. Posible mejora: clonar el `xava_tab` del
  `ModuleContext` si el usuario ha abierto ese módulo en la sesión.
- **Permisos de acciones de XavaPro** (`Print.generatePdf`/`generateExcel`): junto con el arreglo
  de `updateEntity`/`createEntity` en la 8.1.1.
