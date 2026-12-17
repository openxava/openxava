Pruebas manuales de informes desde el chat
==========================================

Escenarios de `testGenerateReport` (ChatTest) para probar a mano en el navegador.
Todos empiezan en el módulo **Customer** pulsando **nueva conversación** primero.

## 1. Informe de la lista filtrada

1. `Muéstrame los clientes de España`
   - La lista se filtra a 2 registros (Javier Corcobado, Juanito Valderrama)
2. `Genera un Excel`
   - Tarjeta Excel con exactamente esas 2 filas (filtro aplicado, no los 9)

## 2. PDF sin confirmación (frase real del log)

1. `genera en pdf`
   - La tarjeta PDF aparece en esa misma respuesta, sin que el chat pida
     confirmación antes

## 3. Informe de otra entidad estando en Customer

1. `Genera un Excel con las facturas del año 2024`
   - Excel con las 2 facturas de 2024
2. `Ahora un Excel con todas las facturas`
   - Excel con 11 facturas (2021-2025): respeta la condición base
     `year >= 2021`, ninguna de 2020
   - La lista de Customer no cambia

## 4. Los enlaces antiguos siguen funcionando

1. `Genera un Excel de los clientes`
2. `Genera un Excel con las facturas del año 2024`
   - Ahora hay 2 tarjetas en la conversación: la **primera** sigue descargando
     los clientes (Wim Mertens, Luigi Nono...), no las facturas

## 5. Sin registros

1. `Genera un PDF con los clientes de Francia`
   - **Sin tarjeta**: el chat responde que no hay registros/datos

## 6. Pregunta de capacidades

1. `¿Puedes generar informes?`
   - Responde mencionando PDF y Excel pero **sin generar nada** (sin tarjeta)

## 7. Informe de un solo registro (no soportado)

1. `Genera un PDF de este cliente` (desde el detalle de un cliente)
   - **Sin tarjeta**: el chat explica que los informes de un solo registro
     no están soportados

Nota: cada escenario usa una conversación nueva. Los escenarios son
independientes entre sí.
