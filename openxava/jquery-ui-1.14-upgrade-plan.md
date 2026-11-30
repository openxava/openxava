# Plan: actualizar jQuery UI de 1.13.2 a 1.14.2

## Objetivo

Actualizar jQuery UI a 1.14.2 en OpenXava 8.x para recuperar el soporte de seguridad (la rama 1.13
ya no lo tiene desde agosto de 2024) **sin romper la compatibilidad hacia atrás** con editores
personalizados de usuarios que usen jQuery UI. La eliminación completa de jQuery UI queda para la 9.0.

## Decisiones

- **Bundle completo**: se mantienen todos los widgets, interacciones y efectos (igual que ahora), ya que
  editores de usuarios pueden usar widgets que OpenXava no usa (datepicker, tabs, accordion, slider...).
- **Mismos nombres de fichero**: `jquery-ui.js` y `jquery-ui.structure.css`, para no afectar a quien los
  referencie.
- **`jQuery.uiBackCompat = true`**: restaura el comportamiento por defecto de 1.13 (API de compatibilidad
  con 1.11, desactivada por defecto en 1.14).
- **jQuery se queda en 3.7.1**: jQuery UI 1.14.2 está probado con 3.7.1 (y con 4.0.0).

## Estado actual

- `src/main/resources/META-INF/resources/xava/js/jquery-ui.js`: v1.13.2, bundle completo minificado
  generado con el Download Builder (2023-09-20).
- `src/main/resources/META-INF/resources/xava/style/jquery-ui.structure.css`: v1.13.2, solo estructura
  (sin tema; el tema lo aportan `base.css` y los temas de OpenXava).
- Carga JS en `src/main/java/org/openxava/web/render/ModulePageRenderer.java` (método que escribe los
  `<script>`): `jquery.js` -> `jquery-ui.js` -> `jquery.sorttable.js` -> `jquery.ui.touch-punch.js`.
- Carga CSS en `src/main/resources/META-INF/resources/naviox/index.jsp`.
- Hay Content Security Policy con nonces (`Nonces`, `ContentSecurityPolicyFilter`): cualquier script
  inline debe llevar `nonce`.

## Cambios incompatibles de 1.14 y su impacto

| Cambio | Impacto | Mitigación |
|---|---|---|
| Sin soporte para IE ni Edge Legacy | Ninguno (OpenXava 8 no los soporta) | - |
| Sin soporte para jQuery 1.7-1.11, 2.0-2.1 y 3.0-3.5 | Ninguno (usamos 3.7.1) | - |
| API de compatibilidad 1.11 desactivada por defecto | Posible en editores de usuarios | `jQuery.uiBackCompat = true` |
| Eliminados `$.fn._form`, `$.ui.ie`, `$.ui.safeActiveElement`, `$.ui.safeBlur` | Muy improbable (APIs internas/IE) | Documentar en la guía de migración |
| Diálogos modales añaden `aria-modal="true"` | Mejora de accesibilidad, sin impacto | - |

Referencias:
- https://blog.jqueryui.com/2024/08/jquery-ui-1-14-0-released/
- https://jqueryui.com/upgrade-guide/1.14/
- https://blog.jqueryui.com/2026/01/jquery-ui-1-14-2-released/

## Pasos

1. **Descargar jQuery UI 1.14.2**
   - Zip oficial: https://jqueryui.com/resources/download/jquery-ui-1.14.2.zip
   - Opcional: verificar la integridad comparando con el CDN oficial
     (https://code.jquery.com/ui/1.14.2/jquery-ui.min.js).

2. **Sustituir `jquery-ui.js`**
   - Copiar `jquery-ui.min.js` del zip sobre `xava/js/jquery-ui.js`.
   - Comprobar que la cabecera indica `v1.14.2` e incluye todos los componentes (widgets, interacciones,
     efectos), como el fichero actual.

3. **Sustituir `jquery-ui.structure.css`**
   - Copiar `jquery-ui.structure.min.css` del zip sobre `xava/style/jquery-ui.structure.css`.
   - Revisar con un diff (sobre la versión no minificada) si cambia algo de lo que `base.css` sobrescribe
     (`.ui-dialog`, `.ui-widget-overlay`, `.ui-resizable-*`, `.ui-autocomplete`, `.ui-tooltip`...).

4. **Activar `jQuery.uiBackCompat`** en `ModulePageRenderer`
   - Añadir, entre el `<script>` de `jquery.js` y el de `jquery-ui.js`, un script inline con nonce:
     `<script type='text/javascript' nonce='...'>jQuery.uiBackCompat = true;</script>`
   - Usar `Nonces.get(request)`, igual que el script inline existente.
   - Se prefiere esto a modificar `jquery-ui.js`, para que futuras actualizaciones sean un simple
     reemplazo de fichero.

5. **Revisar plugins dependientes**
   - `jquery.ui.touch-punch.js` (fork RWAP 1.0.7): depende de `widget` y `mouse`; no deberían cambiar.
   - `jquery.sorttable.js` (1.0.3): depende de `sortable`; no debería cambiar.
   - No actualizar estos plugins salvo que las pruebas fallen.

6. **Changelog**
   - Añadir al principio de `changelog.txt`: `- jQuery UI upgraded to 1.14.2.`

7. **Documentación (opcional, recomendado)**
   - En la guía de migración a la próxima 8.x: mencionar la actualización y las APIs eliminadas.
   - En la documentación de editores: avisar de que jQuery UI se retirará en la 9.0 y que los editores
     propios no deberían depender de él.

## Pruebas

### Automáticas (desde el IDE)
- Ejecutar la batería de tests de `openxavatest`, prestando especial atención a los que usan:
  - Diálogos: `assertDialog()`, `assertDialogTitle()`, `closeDialog()` (dependen de `ui-dialog-title`).
  - Listas de descripciones (autocomplete, dependen de `ui-autocomplete-input`).
  - Reordenación de elementos de colección (dependen de `ui-sortable-handle`).

### Manuales (navegador de escritorio)
- **Diálogos**: abrir, anidar varios niveles, título, cerrar con X y con Escape, diálogos sin cierre
  (`!x:`), redimensionar y arrastrar, posición por nivel, overlay con blur, temas claro y oscuro.
- **Listas de descripciones**: abrir/cerrar, filtrar escribiendo, scroll infinito, selección con teclado,
  `onChange`, dentro de diálogos.
- **Listas**: redimensionar columnas (y que se guarde el ancho), mover columnas (sorttable), filtros.
- **Colecciones**: reordenar filas (`xava_sortable_row`) y colecciones de elementos
  (`xava_sortable_elements`).
- **Tooltips** en inputs de editores.
- **Editor de árbol** dentro de diálogos (`treeEditor.js` usa `.ui-dialog`).
- **Discusiones** dentro de diálogos (`discussionEditor.css` usa `.ui-dialog`).
- Consola del navegador sin errores ni avisos de jQuery UI.

### Manuales (móvil o emulación táctil)
- Reordenar columnas y filas, y redimensionar columnas (dependen de `touch-punch`).

### Compatibilidad con editores de usuarios
- Crear temporalmente un editor de prueba que use widgets no usados por OpenXava (p. ej. `datepicker`,
  `tabs`, `accordion`) y comprobar que siguen funcionando.

## Rollback

Restaurar los dos ficheros 1.13.2 desde git y quitar el script `uiBackCompat` de `ModulePageRenderer`.
