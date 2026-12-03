# Pronósticos guardados en la PC (descarga local)

Antes, al abrir la ficha de un río el backend consultaba en vivo a GEOGloWS (caudal) y a
Open-Meteo (lluvia), río por río. GEOGloWS tarda de 3 a 10 s por consulta y limita los pedidos,
así que la ficha demoraba. Ahora el backend descarga esos datos a la base de datos de la PC donde
corre y la ficha responde desde esa copia.

## Cómo funciona

- **Descarga automática.** 5 s después de arrancar y luego cada hora, el backend recorre todos los
  ríos y guarda en la tabla `datos_descargados` la respuesta de GEOGloWS (pronóstico y periodos de
  retorno) y de Open-Meteo (lluvia horaria de 7 días). Código: `local/DescargaDatosRios.java`.
- **Ficha al instante.** Al abrir un río (`GET /api/alertas/rio/{id}`), el pronóstico sale de la
  copia. Solo se consulta en vivo si el río no tiene copia (por ejemplo, uno recién agregado) o si
  la copia tiene más de 12 h (caudal) o 3 h (lluvia). La lluvia de 24 y 72 h se recalcula en cada
  consulta respecto de la hora actual.
- **Hora de los datos.** La ficha muestra «Datos: caudal descargado …, pronóstico GEOGLOWS
  emitido …, lluvia descargada …» en la hora local (campo nuevo `fechaDescargaCaudal`).
- **Sin internet.** Si GEOGloWS u Open-Meteo no responden, se usa la última copia guardada con un
  aviso, incluso después de reiniciar el backend. Las copias que ya existían en disco
  (`~/.ing-ambiental/geoglows-cache`) se pasan a la base al leerlas.

## Límites de GEOGloWS

| Regla | Valor |
|---|---|
| Peticiones simultáneas | 1 |
| Pausa mínima entre peticiones | 1,5 s, más 2 s entre ríos |
| Renovar el pronóstico de caudal | Solo si la copia tiene más de 3 h (GEOGloWS publica uno al día) |
| Renovar los periodos de retorno | Cada 7 días; si GEOGloWS falla, se reintenta a las 24 h |
| Renovar la lluvia (Open-Meteo) | Si la copia tiene más de 50 min |

Hoy (3/12/2026) GEOGloWS responde 500 a `returnperiods`; en ese caso se usan los umbrales de
referencia o los calibrados con las estaciones del Canal, como antes.

## Configuración (`application.properties` / variables de entorno)

| Propiedad | Variable | Defecto |
|---|---|---|
| `datos-locales.habilitado` | `DATOS_LOCALES_HABILITADO` | `true` |
| `datos-locales.retraso-inicial-ms` | `DATOS_LOCALES_RETRASO_MS` | `5000` |
| `datos-locales.intervalo-ms` | `DATOS_LOCALES_INTERVALO_MS` | `3600000` (1 h) |
| `datos-locales.renovar-geoglows-horas` | `DATOS_LOCALES_RENOVAR_GEOGLOWS_HORAS` | `3` |
| `datos-locales.renovar-lluvia-minutos` | `DATOS_LOCALES_RENOVAR_LLUVIA_MINUTOS` | `50` |
| `datos-locales.pausa-ms` | `DATOS_LOCALES_PAUSA_MS` | `2000` |
| `datos-locales.edad-maxima-geoglows-horas` | `DATOS_LOCALES_EDAD_GEOGLOWS_HORAS` | `12` |
| `datos-locales.edad-maxima-lluvia-minutos` | `DATOS_LOCALES_EDAD_LLUVIA_MINUTOS` | `180` |

## Cómo comprobarlo

- `GET /api/rios/datos-locales`: ríos, cuántos quedaron con caudal y lluvia, consultas hechas a
  GEOGloWS y hora de fin de la última descarga.
- En `target/logs/backend.log`: «Descarga local terminada en … s: caudal N/19 ríos …».
- En la base: `docker exec alerta-postgres psql -U postgres -d alerta_inundaciones -c "select fuente, count(*), max(fecha_descarga) from datos_descargados group by fuente"`.

Primera descarga en la laptop (3/12/2026): 19/19 ríos con caudal y lluvia en 205 s.
