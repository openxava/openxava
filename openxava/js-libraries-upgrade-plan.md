# Plan de actualización de librerías JavaScript para OpenXava 8.1

Objetivo: actualizar las librerías JavaScript de terceros sin romper la compatibilidad hacia atrás
(código de usuarios en editores/JSPs personalizados) ni provocar cambios visuales drásticos al usuario final.
jQuery y jQuery UI quedan fuera (ya evaluados: se mantienen hasta la v9).

Rutas base:
- `R` = `src/main/resources/META-INF/resources/xava`
- Tests JUnit en `openxavatest/src/test/java`, pruebas manuales en `openxavatest/manual-tests`

Reglas generales para cada librería:
- Usar siempre la distribución oficial (npm/GitHub release), misma variante (minificada o no) que la actual.
- Conservar el mismo nombre de archivo para que `EditorsResources` y `ModulePageRenderer` la sigan cargando.
- Revisar si el archivo actual tiene modificaciones propias de OpenXava (comparar con la distribución
  original de la versión actual) antes de sustituirlo.
- Añadir una línea en `changelog.txt` por librería actualizada.
- Probar en navegador claro/oscuro y en móvil cuando aplique.

---

## Bloque 1: Imprescindible (seguridad)

### 1.1 TinyMCE 6.8.3 → 6.8.6
- **Motivo**: CVE-2024-38357, CVE-2024-38356 (corregidos en 6.8.4) y CVE-2024-45801 (6.8.5).
- **Licencia**: 6.8.6 sigue siendo MIT. NO pasar a 7.x/8.x (GPLv2+).
- **Archivos**:
  - `R/editors/js/tinymce.js`
  - `R/editors/tinymce/themes/silver/theme.js`
  - `R/editors/tinymce/models/dom/model.js`
  - `R/editors/tinymce/icons/default/icons.js`
  - `R/editors/tinymce/plugins/link/plugin.js`
  - `R/editors/tinymce/skins/**`
  - `R/editors/tinymce/langs/*` (solo si se toman del paquete de idiomas; no vienen en el core)
- **Riesgo**: muy bajo (parche).
- **Pruebas**: `HtmlTextTest`, editores `@HtmlText` en modo simple y completo, tema oscuro, `@Discussion` (`DiscussionTest.txt`).

### 1.2 PDF.js 1.4.62
- **Motivo**: CVE-2024-4367 (ejecución de JS con PDF malicioso) y CVE-2018-5158. El visor
  `R/js/pdfjs/web/viewer.html?file=` acepta cualquier PDF del mismo origen (p. ej. un adjunto subido
  por un usuario), lo que permitiría un XSS almacenado.
- **Uso**: solo Android para informes (`JasperReportBaseAction.getForwardURI()`, `GenerateReportAction.getForwardURI()`).
- **Pasos**:
  1. Verificar si Chrome para Android actual muestra PDFs de forma nativa.
     - Si es así: valorar eliminar PDF.js y quitar la rama `isAndroid()` de las acciones (decidir con el equipo,
       ya que dispositivos/navegadores Android antiguos podrían seguir necesitándolo).
  2. Si se mantiene, mitigación inmediata (mínima): establecer `PDFJS.isEvalSupported = false` en el visor
     (`R/js/pdfjs/web/viewer.js` o en `viewer.html` antes de cargarlo). Cubre CVE-2024-4367.
  3. Solución completa: sustituir `R/js/pdfjs/` por el visor genérico de PDF.js ≥ 4.2.67 (preferiblemente la última
     versión estable, variante "legacy" para mayor compatibilidad de navegadores) y ajustar la URL del visor
     en ambas acciones si cambia la ruta. Mantener la validación de origen del parámetro `file`.
- **Resolución adoptada**: eliminado. Chrome para Android (≥135, Android 12+) ya abre PDFs de forma nativa.
  Se ha borrado `R/js/pdfjs/` y se han quitado las ramas `isAndroid()` de `GenerateReportAction` y
  `JasperReportBaseAction`. En navegadores antiguos de Android el PDF se descargará en lugar de abrirse en línea.
- **Riesgo**: bajo para usuarios (recurso interno, sin API pública).
- **Pruebas**: `ReportTest`, `FamilyProductsReportTest` y similares; prueba manual en Android (o emulando user-agent Android)
  generando informe de lista en PDF y un informe Jasper.

### 1.3 C3 0.4.10 → 0.4.11
- **Motivo**: CVE-2016-1000240 (XSS en tooltips).
- **Archivos**: `R/editors/js/c3.js`, `R/editors/style/c3.css`.
- **Restricción**: mantener D3 3.5.5 (`R/editors/js/d3.js`). NO subir a C3 0.7.x (requiere D3 v5+ y
  rompería editores de usuarios que usen la API de D3 v3).
- **Riesgo**: muy bajo.
- **Pruebas**: `ChartsTest`, `CollectionChartTest`, `ChartsTest.txt` (manual), incluyendo etiquetas con
  caracteres HTML (`<b>`, `<script>`) para comprobar que ya no se interpretan.

---

## Bloque 2: Recomendable

### 2.1 Inputmask 5.0.8-beta.73 → 5.0.9
- **Motivo**: salir de una versión beta; muchas correcciones (cursor, rendimiento en decimales, alternancias).
- **Archivos**: `R/editors/js/inputmask.js`, `R/editors/js/jquery.inputmask.js`.
  `R/editors/js/inputmask.binding.js` es un binding propio/antiguo: mantenerlo y comprobar que sigue funcionando.
- **Restricción**: NO pasar a 5.0.10 (cambia definiciones de caracteres y de fecha/hora).
- **Riesgo**: bajo-medio (afecta a todas las propiedades con `@Mask`).
- **Pruebas**: `MaskTest`, edición manual de campos con máscaras (letras, números, mixtas), pegar valores, tecla retroceso.

### 2.2 FullCalendar 6.1.5 → 6.1.22 (última v6)
- **Motivo**: correcciones de zona horaria, indicador "now", "hoy" tras medianoche, rendimiento al repintar eventos.
- **Archivos**: `R/editors/js/full-calendar.js`, `R/editors/js/fullcalendar/locales-all-utf8.js`
  (mantener el sufijo `-utf8.js`, `ModulePageRenderer` lo usa para el charset).
- **Restricción**: NO pasar a v7 (cambio de temas y CSS, cambio visual).
- **Riesgo**: bajo.
- **Pruebas**: `CalendarTest`, prueba manual del modo calendario en varios idiomas, arrastrar eventos, tema oscuro.

---

## Bloque 3: Opcional

### 3.1 FilePond 4.30.4 → 4.32.12 (y plugins)
- **Archivos**: `R/editors/js/filepond.js`, `R/editors/style/filepond.css`,
  `filepond-plugin-file-validate-size.js`, `filepond-plugin-file-validate-type.js`,
  `filepond-plugin-image-preview.js` (+ `filepond-plugin-image-preview.css`) a su última versión 4.x/compatible.
- **Atención**: desde 4.32.4 el enlace "Powered by PQINA" es más visible. Añadir `credits: false` en las opciones
  de `R/editors/js/uploadEditor.js` para no alterar la apariencia.
- **Riesgo**: bajo.
- **Pruebas**: `UploadTest`, `CustomerImageTest`, `FilesFolderTest`, `UploadTest.txt` (manual), incluido móvil (Android).

### 3.2 jsTree 3.3.8 → 3.3.17
- **Archivos**: `R/editors/js/jstree.js`, revisar `R/editors/style/jstree-style.css` (puede estar personalizado; no sustituir a ciegas).
- **Riesgo**: muy bajo (parches de la rama 3.3).
- **Pruebas**: `TreeTest`, arrastrar nodos, tema oscuro.

### 3.3 flatpickr 4.6.9 → 4.6.13
- **Archivos**: `R/editors/js/flatpickr.js`, `R/editors/style/flatpickr.css` (revisar personalizaciones),
  `R/editors/flatpickr/*.js` (locales).
- **Riesgo**: muy bajo.
- **Pruebas**: `DateCalendarTest`, `DatesTest`, `ShipmentSeparatedTimeTest`, selección de fecha, fecha-hora y hora en varios idiomas.

### 3.4 Leaflet 1.9.3 → 1.9.4
- **Archivos**: `R/editors/js/leaflet.js`, `R/editors/style/leaflet.css`.
- **Restricción**: NO pasar a 2.0 (módulos ES, API incompatible).
- **Riesgo**: muy bajo.
- **Pruebas**: `CoordinatesTest`, `CoordinatesTest.txt` (manual).

---

## Fuera de alcance (8.1)
- D3, autoNumeric (modificada por OpenXava), jquery.mousewheel, touch-punch, typewatch, jquery.sorttable:
  se mantienen; se revisarán con la eliminación de jQuery en la v9.
- Material Design Icons: ya en la última versión (7.4.47).
- Sustituto de TinyMCE 6 (sin soporte desde oct. 2024) y de C3/D3: para la v9.

## Seguimiento

| # | Librería | Estado |
|---|---|---|
| 1.1 | TinyMCE 6.8.6 | Hecho |
| 1.2 | PDF.js | Hecho (eliminado: los navegadores Android ya visualizan PDF de forma nativa) |
| 1.3 | C3 0.4.11 | Pendiente |
| 2.1 | Inputmask 5.0.9 | Pendiente |
| 2.2 | FullCalendar 6.1.22 | Pendiente |
| 3.1 | FilePond 4.32.12 | Pendiente |
| 3.2 | jsTree 3.3.17 | Pendiente |
| 3.3 | flatpickr 4.6.13 | Pendiente |
| 3.4 | Leaflet 1.9.4 | Pendiente |
