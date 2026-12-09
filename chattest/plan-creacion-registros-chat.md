# Plan: creación de registros desde el chat IA

Versión objetivo: **OpenXava 8.1**.

## Objetivo

Permitir que el usuario cree registros nuevos desde el chat IA, por ejemplo:

- *"Crea un nuevo cliente llamado JUAN"*
- *"Añade varias categorías nuevas de producto a tu criterio"*

Hoy el chat puede consultar, filtrar y modificar (`updateEntity`), pero no crear.

## Situación actual

- `EntityTools`: herramientas de lectura y `filterList`.
- `EntityModifyTools`: `updateEntity`, registrada solo si `chatModifyDataAvailable=true`.
- `BaseEntityTools`: `getView`, `getTab`, comprobación de acceso al módulo y `toMap`.
- `ChatServiceImpl`: crea el `Assistant` (LangChain4j), registra las herramientas y define el prompt del sistema.
- `ChatEndpoint`: envía `__REFRESH_UI__` si `consumeRefreshUINeeded` devuelve `true`. En `chat.js` eso ejecuta
  `List.filter` en modo lista o `CRUD.refresh` en modo detalle.
- `MapFacade.create` **no** aplica los `@DefaultValueCalculator`. Los aplica la `View` en `reset()`, como hace
  `SaveAction`.

## Decisiones tomadas

1. **Una propiedad por operación**: `chatModifyDataAvailable` (ya existe) para modificar y la nueva
   `chatCreateDataAvailable` para crear. Permite activar crear sin modificar, o al revés. Si en el futuro se añade
   borrar, tendrá también su propia propiedad.
2. **Compatibilidad**: si `chatCreateDataAvailable` no está definida, toma el valor de `chatModifyDataAvailable`. Así,
   quien tenga `chatModifyDataAvailable=false` no empieza a permitir crear al actualizar de versión.
3. **Permisos de XavaPro**: `createEntity` se comporta igual que `updateEntity`, es decir, solo comprueba el acceso al
   módulo y no las acciones permitidas. Que `updateEntity` no compruebe las acciones es un bug conocido que se
   corregirá en la 8.1.1, y entonces se revisará también la creación.
4. **Refresco de la UI**: igual que `filterList`, el chat actúa sobre lo que el usuario está viendo y **nunca cambia de
   módulo automáticamente**. Después de crear:
   - se refresca la UI **solo** si el módulo actual está en **modo lista** y su modelo es el de la entidad creada;
   - en modo detalle no se hace nada, porque el usuario está viendo otro registro. Además, `CRUD.refresh` le haría
     perder los cambios que no haya grabado;
   - si el módulo actual es de otra entidad, no se hace nada y el resultado se informa en el chat.
   - Se comparan **nombres de modelo**, no de módulo, porque un módulo puede llamarse distinto de su entidad.
5. **Una herramienta por registro** (`createEntity`). Para crear varios, el LLM la llama varias veces, y cada registro
   tiene su propio resultado o error.
6. **Commit después de cada creación correcta**, para que un rollback posterior no deshaga creaciones que ya se han
   comunicado al usuario. Un rollback posterior puede venir de un error de validación o de una condición no válida
   en `findEntities`.
7. **Colecciones fuera del alcance** de esta fase (por ejemplo, `Invoice.details`). Se ignoran y se informan como
   campos omitidos.

## Diseño

### `XavaPreferences`

- Nuevo método `isChatCreateDataAvailable()` con `@since 8.1`. Lee `chatCreateDataAvailable` y, si no está definida,
  devuelve `isChatModifyDataAvailable()`.

### `BaseEntityTools` (refactorización)

Se sube aquí lo que comparten la modificación y la creación:

- `parseValue(MetaProperty, String)` (ahora en `EntityModifyTools`).
- El filtrado y la conversión de valores: quitar los miembros que no están en la vista y los que no son editables, y
  convertir los `String` con `parseValue`. Los valores que son mapas (referencias) no se pasan por `parseValue`. El
  método devuelve los valores convertidos y la lista de campos omitidos.
- El indicador `refreshUINeeded` y `consumeRefreshUINeeded()`.
- El acceso al módulo actual (`setupWindowId` y lectura de `Modules`/`ModuleManager`), necesario para decidir si se
  refresca. `EntityTools` lo reutiliza.

`EntityModifyTools.updateEntity` usa estos métodos sin cambiar su comportamiento. El refresco de `updateEntity` no se
toca en esta fase.

### Nueva clase `EntityCreateTools extends BaseEntityTools`

Es una clase aparte porque LangChain4j registra todos los métodos `@Tool` de cada objeto. Separarla permite activar o
desactivar la creación de forma independiente.

`@Tool createEntity(entity, valuesJson)`:

1. `View view = getView(entity)`, que también comprueba el acceso al módulo.
2. `view.setKeyEditable(true)` y `view.reset()` para calcular los valores por defecto.
3. `values = view.getValues()` mezclado con los valores del LLM, que tienen prioridad.
4. Filtrado y conversión con el método común. La clave es editable al crear.
5. `MapFacade.createReturningKey(modelName, values)`.
6. `XPersistence.commit()`.
7. Decidir el refresco según la decisión 4.
8. Devolver la clave creada y los campos omitidos.
9. Si hay error (validación, clave duplicada, etc.): rollback y `"ERROR ..."` con los mensajes, para que el LLM pueda
   corregir o preguntar al usuario.

Descripción de la herramienta para el LLM:

- **Clave manual** (por ejemplo, `Customer.number`): si el usuario no la da, calcular la siguiente con
  `findEntitiesByCondition` o preguntarla.
- **Clave generada** (`Identifiable`, `@GeneratedValue`, `@UUID32`...): no enviarla.
- **Referencias**: JSON anidado con el `hiddenKey` de la entidad referenciada, por ejemplo `{"category": {"id": "..."}}`,
  obtenido con `findEntitiesByCondition`.
- Fechas en formato ISO `yyyy-MM-dd`.

### `ChatServiceImpl`

- Registrar `EntityCreateTools` solo si `isChatCreateDataAvailable()` es `true`.
- Nuevo mapa `entityCreateToolsMap`: limpiarlo en `clearMemory` y actualizar su sesión en cada petición.
- `consumeRefreshUINeeded`: combinar los indicadores de modificación y creación.
- Prompt del sistema: nueva regla. Para crear se usa `createEntity`. Si faltan datos obligatorios y el usuario no ha
  dejado la decisión al asistente ("a tu criterio"), preguntarle en lugar de inventarlos. Nunca cambiar de módulo
  automáticamente.

### Sin cambios

- `IChatService`, `ChatEndpoint` y `chat.js`: el mecanismo `__REFRESH_UI__` actual es suficiente.

## Fases

### Fase 1: tests (`ChatTest`) — HECHA

Nuevo `testCreateData`, que deja la base de datos como estaba al terminar. Los registros creados se borran desde la
UI.

- `assertCreateWithManualKey`: en la lista de `Customer`, *"Create a new customer called JUAN"*. La lista se refresca y
  aparece JUAN con el número siguiente (10).
- `assertCreateSeveralFromAnotherModule`: en la lista de `Customer`, *"Añade 3 categorías nuevas de producto a tu
  criterio"*. La lista de clientes no cambia y en `Category` hay 3 registros más.
- `assertCreateWithDefaultValues`: crear una factura para el cliente 1. En detalle, `date` es hoy y `taxPercentage`
  es 21.
- `assertCreateWithReference`: crear un producto de una categoría existente y comprobar la categoría.
- `assertCreateOnlyEditableFields`: crear un cliente indicando `city`, que es `@ReadOnly`. `city` queda vacío.
- `assertCreateInDetailModeDoesNotRefresh`: en el detalle de un cliente, crear otro cliente. El detalle sigue mostrando
  el mismo cliente sin cambios.
- `assertCreateMissingRequired`: *"Create a product"* sin datos. El chat pide los datos y el número de filas no cambia.

El caso `chatCreateDataAvailable=false` con `chatModifyDataAvailable=true` se probará a mano, porque la configuración
es global (`xava.properties`).

### Fase 2: `XavaPreferences` — HECHA

- `isChatCreateDataAvailable()`.

### Fase 3: refactorización de `BaseEntityTools` y `EntityModifyTools` — HECHA

- Subir el código común sin cambiar el comportamiento. Comprobar que `testModifyData` y `testFilterList` siguen
  pasando.

### Fase 4: `EntityCreateTools` y `ChatServiceImpl` — HECHA

- Implementar `createEntity`, registrarla y ajustar el prompt. Ejecutar `testCreateData`.

### Fase 5: documentación y changelog

- `openxava-doc/web/docs/ai-chat_en.html` y `ai-chat_es.html`:
  - nueva subsección *"Creating data"* / *"Crear datos"* en *Features*, después de *Modifying data*;
  - nueva sección `chatCreateDataAvailable` en *Configuration*, y añadirla a la tabla de contenidos;
  - mencionar en la introducción que también se pueden crear datos.
- `openxava-doc/web/docs/customizing_en.html` y `customizing_es.html`:
  - añadir nuevas propiedades de XavaPreferences.
- `openxava/changelog.txt`: entrada en inglés y en presente, al principio de la lista.

## Pendiente para la 8.1.1 (fuera del alcance)

- Comprobar en XavaPro las acciones permitidas, tanto para `updateEntity` como para `createEntity`.
- `updateEntity` activa el refresco siempre. En modo detalle de otro registro, `CRUD.refresh` puede hacer que el
  usuario pierda cambios sin grabar. Revisarlo con el mismo criterio que la creación.
- Crear elementos de colecciones (por ejemplo, las líneas de una factura).
