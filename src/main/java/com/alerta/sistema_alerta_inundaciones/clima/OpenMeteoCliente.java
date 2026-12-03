package com.alerta.sistema_alerta_inundaciones.clima;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import com.alerta.sistema_alerta_inundaciones.GEOGLOWS.ClienteApiGeoglows;
import com.alerta.sistema_alerta_inundaciones.local.AlmacenDatosLocales;

/**
 * Cliente de Open-Meteo para pronóstico horario de precipitación.
 *
 * Open-Meteo es una API pública documentada que no requiere clave para este uso.
 * La respuesta cruda se guarda por coordenada (en memoria y, con Spring, en la
 * base de datos local) y los acumulados se recalculan en cada lectura respecto
 * de la hora actual. La descarga periódica la renueva; una lectura solo consulta
 * en vivo si la copia guardada es más vieja que la vigencia configurada.
 */
@Component
public class OpenMeteoCliente implements ProveedorPrecipitacion {

    private static final Logger log = LoggerFactory.getLogger(OpenMeteoCliente.class);
    private static final int DIAS_PRONOSTICO = 7;

    private final RestClient restClient;
    private Duration cacheTtl;
    private final Map<String, EntradaCache> cache = new ConcurrentHashMap<>();
    private AlmacenDatosLocales almacen;

    /**
     * Crea el cliente de producción apuntando a la API de Open-Meteo.
     *
     * @param url          URL base del endpoint de pronóstico de Open-Meteo
     * @param cacheMinutos minutos de vigencia de la caché por coordenada; mínimo 1
     */
    @Autowired
    public OpenMeteoCliente(
            @Value("${clima.open-meteo.url:https://api.open-meteo.com/v1/forecast}") String url,
            @Value("${clima.open-meteo.cache-minutos:15}") long cacheMinutos,
            @Value("${datos-locales.edad-maxima-lluvia-minutos:180}") long edadMaximaLocalMinutos) {
        this(RestClient.builder().baseUrl(url).build(), Duration.ofMinutes(Math.max(1, cacheMinutos)));
        Duration edadLocal = Duration.ofMinutes(Math.max(0, edadMaximaLocalMinutos));
        if (edadLocal.compareTo(cacheTtl) > 0) {
            this.cacheTtl = edadLocal;
        }
    }

    /**
     * Conecta la copia local en la base de datos.
     *
     * @param almacen almacén de respuestas descargadas
     */
    @Autowired(required = false)
    public void setAlmacen(AlmacenDatosLocales almacen) {
        this.almacen = almacen;
    }

    /** Constructor para pruebas con un servidor HTTP local. */
    OpenMeteoCliente(RestClient restClient, Duration cacheTtl) {
        this.restClient = restClient;
        this.cacheTtl = cacheTtl;
    }

    /**
     * Obtiene el pronóstico de precipitación de Open-Meteo, usando la caché vigente
     * y, si la consulta falla, los últimos datos en caché con una advertencia.
     *
     * @param latitud  latitud en grados
     * @param longitud longitud en grados
     * @return datos de precipitación, o un resultado no disponible si no hay consulta ni caché
     */
    @Override
    public DatosPrecipitacion obtener(double latitud, double longitud) {
        return obtener(latitud, longitud, cacheTtl);
    }

    /**
     * Descarga a la copia local la lluvia de una coordenada si lo guardado tiene
     * más de {@code edadMaxima}.
     *
     * @param latitud    latitud en grados
     * @param longitud   longitud en grados
     * @param edadMaxima antigüedad a partir de la cual se vuelve a descargar
     * @return datos de precipitación (vigentes, en caché o no disponibles)
     */
    public DatosPrecipitacion descargar(double latitud, double longitud, Duration edadMaxima) {
        return obtener(latitud, longitud, edadMaxima);
    }

    // Usa la copia guardada si tiene menos de edadMaxima; si no, consulta en vivo.
    private DatosPrecipitacion obtener(double latitud, double longitud, Duration edadMaxima) {
        String clave = String.format(java.util.Locale.US, "%.3f,%.3f", latitud, longitud);
        EntradaCache entrada = cache.get(clave);
        if (entrada == null && almacen != null) {
            Optional<AlmacenDatosLocales.DatoLocal> dato = almacen.leer("openmeteo:" + clave);
            if (dato.isPresent()) {
                entrada = new EntradaCache(dato.get().fecha(), dato.get().cuerpo());
                cache.put(clave, entrada);
            }
        }
        Instant ahora = Instant.now();

        if (entrada != null && entrada.fechaConsulta.plus(edadMaxima).isAfter(ahora)) {
            DatosPrecipitacion guardada = procesar(entrada.cuerpo, latitud, longitud, entrada.fechaConsulta);
            if (guardada.disponible()) {
                return guardada;
            }
        }

        try {
            String cuerpo = consultar(latitud, longitud);
            Instant fecha = Instant.now();
            DatosPrecipitacion datos = cuerpo == null
                    ? DatosPrecipitacion.noDisponible(latitud, longitud, "Open-Meteo devolvió una respuesta vacía.")
                    : procesar(cuerpo, latitud, longitud, fecha);
            if (datos.disponible()) {
                cache.put(clave, new EntradaCache(fecha, cuerpo));
                if (almacen != null) {
                    almacen.guardar("openmeteo:" + clave, "OPEN_METEO", cuerpo, fecha);
                }
                return datos;
            }
            // Si la consulta falla pero existe caché previa, se devuelve marcada como
            // desactualizada para que la evaluación pueda degradar la confianza.
            DatosPrecipitacion previa = previa(entrada, latitud, longitud, datos.advertencia());
            return previa != null ? previa : datos;
        } catch (Exception e) {
            log.warn("No se pudo consultar Open-Meteo para {},{}: {}", latitud, longitud, e.getMessage());
            DatosPrecipitacion previa = previa(entrada, latitud, longitud, null);
            if (previa != null) {
                return previa;
            }
            return DatosPrecipitacion.noDisponible(latitud, longitud,
                    "No se pudo consultar Open-Meteo: " + e.getMessage());
        }
    }

    // Datos de la copia anterior con una advertencia, o null si no hay copia utilizable.
    private DatosPrecipitacion previa(EntradaCache entrada, double latitud, double longitud, String detalle) {
        if (entrada == null) {
            return null;
        }
        DatosPrecipitacion p = procesar(entrada.cuerpo, latitud, longitud, entrada.fechaConsulta);
        if (!p.disponible()) {
            return null;
        }
        return new DatosPrecipitacion(
                true, p.latitud(), p.longitud(), p.fuente(),
                p.fechaConsulta(), p.lluvia24hMm(), p.lluvia72hMm(),
                p.maxLluviaHorariaMm(), p.serie(),
                "Open-Meteo no respondió; se muestran datos en caché de "
                        + p.fechaConsulta() + "." + (detalle != null ? " " + detalle : "")
        );
    }

    // Consulta Open-Meteo y devuelve el cuerpo JSON crudo.
    private String consultar(double latitud, double longitud) {
        return restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .queryParam("latitude", latitud)
                        .queryParam("longitude", longitud)
                        .queryParam("hourly", "precipitation")
                        .queryParam("forecast_days", DIAS_PRONOSTICO)
                        .queryParam("timezone", "UTC")
                        .build())
                .retrieve()
                .body(String.class);
    }

    // Calcula la lluvia acumulada a 24 h y 72 h y la máxima horaria a partir del JSON crudo.
    private DatosPrecipitacion procesar(String cuerpo, double latitud, double longitud, Instant fechaConsulta) {
        Object parseado;
        try {
            parseado = ClienteApiGeoglows.Json.parse(cuerpo);
        } catch (RuntimeException e) {
            return DatosPrecipitacion.noDisponible(latitud, longitud, "Open-Meteo devolvió un JSON ilegible.");
        }
        if (!(parseado instanceof Map<?, ?> respuesta)) {
            return DatosPrecipitacion.noDisponible(latitud, longitud, "Open-Meteo devolvió una respuesta vacía.");
        }

        Object hourlyObj = respuesta.get("hourly");
        if (!(hourlyObj instanceof Map<?, ?> hourly)) {
            return DatosPrecipitacion.noDisponible(latitud, longitud, "Open-Meteo no devolvió la sección hourly.");
        }

        Object tiemposObj = hourly.get("time");
        Object valoresObj = hourly.get("precipitation");
        if (!(tiemposObj instanceof List<?> tiempos) || !(valoresObj instanceof List<?> valores)
                || tiempos.isEmpty() || tiempos.size() != valores.size()) {
            return DatosPrecipitacion.noDisponible(latitud, longitud,
                    "Open-Meteo devolvió series incompletas o vacías.");
        }

        Instant ahora = Instant.now();
        Instant limite24 = ahora.plus(Duration.ofHours(24));
        Instant limite72 = ahora.plus(Duration.ofHours(72));
        double lluvia24 = 0.0;
        double lluvia72 = 0.0;
        double maxHoraria = 0.0;
        int horas24 = 0;
        int horas72 = 0;
        List<DatosPrecipitacion.PuntoLluvia> serie = new ArrayList<>();

        for (int i = 0; i < tiempos.size(); i++) {
            Instant fecha = parsearFecha(String.valueOf(tiempos.get(i)));
            Object valorCrudo = valores.get(i);
            if (fecha == null || !(valorCrudo instanceof Number numero)) {
                continue;
            }
            double mm = numero.doubleValue();
            if (mm < 0) {
                continue;
            }
            serie.add(new DatosPrecipitacion.PuntoLluvia(fecha, mm));
            if (fecha.isBefore(ahora.minus(Duration.ofHours(1)))) {
                continue;
            }
            if (!fecha.isAfter(limite24)) {
                lluvia24 += mm;
                horas24++;
            }
            if (!fecha.isAfter(limite72)) {
                lluvia72 += mm;
                horas72++;
                maxHoraria = Math.max(maxHoraria, mm);
            }
        }

        if (horas24 == 0 && horas72 == 0) {
            return DatosPrecipitacion.noDisponible(latitud, longitud,
                    "Open-Meteo no devolvió horas futuras utilizables.");
        }

        return new DatosPrecipitacion(
                true, latitud, longitud, "Open-Meteo (api.open-meteo.com)",
                fechaConsulta, redondear(lluvia24), redondear(lluvia72), redondear(maxHoraria),
                List.copyOf(serie), null
        );
    }

    // Convierte una marca de tiempo de Open-Meteo a Instant; devuelve null si no se puede interpretar.
    private static Instant parsearFecha(String texto) {
        try {
            // Se solicita timezone=UTC, por lo que las marcas vienen sin offset.
            return LocalDateTime.parse(texto).toInstant(ZoneOffset.UTC);
        } catch (Exception e) {
            try {
                return Instant.parse(texto);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    // Redondea a dos decimales.
    private static double redondear(double valor) {
        return Math.round(valor * 100.0) / 100.0;
    }

    // Entrada de la caché: cuerpo JSON de Open-Meteo y el instante de la descarga.
    private record EntradaCache(Instant fechaConsulta, String cuerpo) {
    }
}
