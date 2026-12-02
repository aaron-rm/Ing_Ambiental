# Caudal medido (AQUARIUS) junto al simulado (GEOGloWS)

## Qué hace

El panel de cada río muestra dos cifras lado a lado:

| | Fuente | Tipo |
|---|---|---|
| **Simulado** | GEOGloWS (`caudalActualOInicial` de `/api/alertas/rio/{id}`) | Modelo hidrológico global, con pronóstico |
| **Medido** | Portal AQUARIUS de la División de Hidrometeorología del Canal de Panamá (`panama.aquaticinformatics.net`) | Medición real en una estación, sin pronóstico |

Debajo se muestra la diferencia en % y una gráfica con la serie medida de los
últimos días, con una línea punteada en el valor simulado actual.

Las alertas **siguen calculándose solo con GEOGloWS + Open-Meteo**. El caudal
medido es informativo y sirve para validar el modelo.

## Piezas

| Archivo | Función |
|---|---|
| `observado/AquariusCliente.java` | Descarga la exportación CSV de una estación, caché por estación, respaldo si el portal falla |
| `observado/ExportacionAquariusParser.java` | Lee el CSV de forma tolerante (comentarios `#`, encabezados, zona `UTC-05:00`) |
| `observado/CatalogoEstacionesCaudal.java` | Lee `catalogo/estaciones-caudal.json` y elige la estación del río |
| `observado/CaudalObservadoController.java` | `GET /api/rios/{rioId}/caudal-observado` |
| `frontend/src/components/ComparacionCaudal.jsx` | Tarjeta simulado vs. medido en el panel |
| `scripts/importar_estaciones_aquarius.py` | Convierte el listado exportado del portal en el catálogo |

## Cómo se elige la estación

1. Si una estación tiene en `reachIds` el tramo GEOGloWS del río, se usa esa.
2. Si no, la estación más cercana dentro de `caudal.aquarius.radio-km` (15 km).
3. Si no hay ninguna, el panel muestra "Sin dato" con el motivo.

## Configuración (`application.properties` / variables de entorno)

| Propiedad | Variable | Defecto |
|---|---|---|
| `caudal.aquarius.habilitado` | `CAUDAL_AQUARIUS_HABILITADO` | `true` |
| `caudal.aquarius.url-base` | `CAUDAL_AQUARIUS_URL` | `https://panama.aquaticinformatics.net` |
| `caudal.aquarius.url-exportacion` | `CAUDAL_AQUARIUS_URL_EXPORTACION` | `/Export/DataSet?DataSet={dataset}&DateRange=Custom&StartTime={inicio}&EndTime={fin}&ExportFormat=csv&Compressed=false&RoundData=False` |
| `caudal.aquarius.estaciones` | `CAUDAL_AQUARIUS_ESTACIONES` | `classpath:catalogo/estaciones-caudal.json` |
| `caudal.aquarius.radio-km` | `CAUDAL_AQUARIUS_RADIO_KM` | `15` |
| `caudal.aquarius.dias` | `CAUDAL_AQUARIUS_DIAS` | `7` |
| `caudal.aquarius.cache-minutos` | `CAUDAL_AQUARIUS_CACHE_MINUTOS` | `15` |
| `caudal.aquarius.timeout-segundos` | `CAUDAL_AQUARIUS_TIMEOUT_SEGUNDOS` | `8` |
| `caudal.aquarius.horas-antiguedad` | `CAUDAL_AQUARIUS_HORAS_ANTIGUEDAD` | `24` |
| `caudal.aquarius.zona` | `CAUDAL_AQUARIUS_ZONA` | `-05:00` |

Placeholders de la URL: `{dataset}`, `{inicio}` y `{fin}` (`yyyy-MM-dd`), `{dias}`.

## Registrar estaciones

1. En el portal: **List** → parámetro **Discharge** → *Page Actions → Export Grid → To CSV*.
2. `python3 scripts/importar_estaciones_aquarius.py listado.csv --dataset-plantilla "Discharge.<ETIQUETA>@{id}"`
3. Opcional: en el portal, **Export** → agregar el data set de caudal de una estación → copiar el
   *Export URL* y pegarlo en `urlExportacion` de esa estación (cambiando las fechas por `{inicio}`/`{fin}`).
   Esto evita depender de la plantilla general.

Formato de cada entrada: ver `catalogo/estaciones-caudal.ejemplo.json`.

## Pendiente de confirmar

- **La URL de exportación.** El portal no publica una API; la guía de usuario
  solo dice que la página *Export* genera un "Export URL". La plantilla por
  defecto sigue el esquema habitual de AQUARIUS WebPortal pero no se ha probado
  contra este portal (desde el entorno de desarrollo estaba bloqueado).
- **El listado de estaciones.** Solo se confirmó la estación `CHI – Chico`
  (17 data sets, con "Descarga" y "Nivel"). El catálogo se entrega vacío hasta
  importar el listado real.
- **Cobertura.** El portal cubre la cuenca del Canal (Gatún, Alhajuela/Madden,
  Río Chico, Miraflores). Los cuatro ríos del catálogo actual (cerca de la UTP)
  probablemente queden fuera del radio de 15 km, así que mostrarán "Sin dato".
- **Términos de uso.** Confirmar con el Canal de Panamá si se pueden consultar
  los datos de forma automática.
