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

## Estaciones registradas (listado del portal, 2/12/2026)

Se obtuvieron del propio portal (`POST /Data/Data_List`, parámetro *Discharge*).
Las coordenadas y los identificadores son los del portal. Los conjuntos `<ID>_Q`
son series cada 15 min que estaban al día; los demás solo tienen aforos
(*Field Visits*), con pocos puntos.

| Código | Estación | Subcuenca (carpeta del portal) | Lat | Lon | Data set |
|---|---|---|---|---|---|
| CHI | Chico | Alhajuela · Chagres | 9.2636 | -79.5097 | `Discharge.CHI_Q@CHI` |
| CDL | Candelaria | Alhajuela · Pequeni | 9.384091 | -79.522137 | `Discharge.CDL_Q@CDL` |
| PEL | Peluca | Alhajuela · Boqueron | 9.38 | -79.5611 | `Discharge.PEL_Q@PEL` |
| GRM | Guarumal | Alhajuela · Indio Este | 9.2044 | -79.520388 | `Discharge.GRM_Q@GRM` |
| CNT | Ciento | Gatún · Gatun | 9.305056 | -79.746785 | `Discharge.CNT_Q@CNT` |
| CAN | Los Cañones | Gatún · Ciri Grande | 8.948889 | -80.0625 | `Discharge.CAN_Q@CAN` |
| CHR | El Chorro | Gatún · Trinidad | 8.975556 | -79.990278 | `Discharge.CHR_Q@CHR` |
| CQA | Caño Quebrado Abajo | Gatún · Gatun Sur | 9.006049 | -79.825914 | `Discharge.CQA_Q@CQA` |
| ALA | Alhajuela | Gatún · Gatun Local | 9.2065 | -79.620519 | `Discharge.Field Visits@ALA` |
| TIN | Tinajones | Cuenca Gatún | 9.019791 | -79.893893 | `Discharge.Field Visits@TIN` |
| GTC | Gatuncillo | — | 9.21916 | -79.65968 | `Discharge.Field Visits@GTC` |
| BURA | Boca de Uracillo | Cuenca Oeste | 8.977141 | -80.174806 | `Discharge.Field Visits@BURA` |
| THE | Tres Hermanas | Cuenca Oeste | 9.001337 | -80.181156 | `Discharge.Field Visits@THE` |
| LMA | Las Marías | Cuenca Oeste | 8.884647 | -80.22114 | `Discharge.Field Visits@LMA` |
| BAT | Batatilla | Cuenca Oeste | 8.917983 | -80.500646 | `Discharge.Field Visits@BAT` |

Al arrancar, `observado/RegistradorRiosEstaciones` crea un río de la app en el
punto de cada estación (tramo GEOGloWS más cercano, igual que "Agregar río"), con
nombre "Estación (Subcuenca)", por ejemplo "Chico (Chagres)". No duplica si ya
hay un río a menos de 1 km. Se apaga con `CAUDAL_AQUARIUS_REGISTRAR_RIOS=false`.

## Formato confirmado de la exportación

`GET https://panama.aquaticinformatics.net/Export/DataSet?DataSet=Discharge.CHI_Q%40CHI&DateRange=Custom&StartTime=2026-11-30&EndTime=2026-12-03&ExportFormat=csv&Compressed=false&RoundData=False`
responde 200 sin iniciar sesión:

```
#Bulk Export - Points as recorded,
,CHI
,Chico
,Discharge.CHI_Q
Timestamp (UTC-05:00),Value (ft^3/s)
2026-12-02 00:00:00,2226.857648473289
```

- Los valores vienen en **ft³/s**; el lector los convierte a m³/s (× 0,0283168).
- Con el idioma en español usa `;` y coma decimal; el cliente pide `Accept-Language: en-US`.

## Pendiente

- **Cobertura.** Las estaciones están en la cuenca del Canal y en la Cuenca
  Oeste. Los cuatro ríos del catálogo original (cerca de la UTP) quedan a más de
  15 km y seguirán mostrando "Sin dato".
- **Distancia estación–tramo.** El río registrado usa el tramo GEOGloWS más
  cercano a la estación; si el tramo elegido es un afluente pequeño, la
  comparación no es válida. Conviene revisar en el mapa cada río creado.
- **Términos de uso.** Confirmar con el Canal de Panamá si se pueden consultar
  los datos de forma automática.
