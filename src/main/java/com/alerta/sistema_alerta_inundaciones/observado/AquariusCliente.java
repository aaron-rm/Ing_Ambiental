package com.alerta.sistema_alerta_inundaciones.observado;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cliente del portal AQUARIUS WebPortal de la División de Hidrometeorología del
 * Canal de Panamá ({@code panama.aquaticinformatics.net}) para obtener caudal medido.
 *
 * El portal no publica una API documentada: los datos se piden con la misma URL
 * de exportación CSV que genera su página "Export" (formato verificado el
 * 2/12/2026; no requiere sesión). La plantilla de esa URL es
 * configurable ({@code caudal.aquarius.url-exportacion}) y cada estación puede
 * traer su propia URL copiada del portal. Si el portal no responde, se devuelve
 * la última serie en caché con una advertencia o un resultado no disponible;
 * nunca se lanza una excepción hacia el panel.
 */
@Component
public class AquariusCliente implements ProveedorCaudalObservado {

    private static final Logger log = LoggerFactory.getLogger(AquariusCliente.class);

    private final RestClient restClient;
    private final CatalogoEstacionesCaudal catalogo;
    private final boolean habilitado;
    private final String urlBase;
    private final String plantillaExportacion;
    private final int dias;
    private final Duration cacheTtl;
    private final Duration antiguedadMaxima;
    private final ZoneOffset zonaPorDefecto;
    private final HistorialCaudal historial;
    private final Map<String, EntradaCache> cache = new ConcurrentHashMap<>();

    /**
     * Crea el cliente de producción.
     *
     * @param catalogo             estaciones de caudal disponibles
     * @param historial            almacén de las mediciones en la base de datos
     * @param habilitado           si es {@code false} no se consulta el portal
     * @param urlBase              URL base del portal
     * @param plantillaExportacion plantilla de la URL de exportación CSV
     * @param dias                 días de historia que se piden
     * @param cacheMinutos         minutos de vigencia de la caché por estación
     * @param timeoutSegundos      tiempo máximo de conexión y lectura
     * @param horasAntiguedad      horas tras las cuales el último dato se considera viejo
     * @param zona                 desfase que se asume si el CSV no lo indica
     */
    @Autowired
    public AquariusCliente(
            CatalogoEstacionesCaudal catalogo,
            HistorialCaudal historial,
            @Value("${caudal.aquarius.habilitado:true}") boolean habilitado,
            @Value("${caudal.aquarius.url-base:https://panama.aquaticinformatics.net}") String urlBase,
            @Value("${caudal.aquarius.url-exportacion:/Export/DataSet?DataSet={dataset}&DateRange=Custom&StartTime={inicio}&EndTime={fin}&ExportFormat=csv&Compressed=false&RoundData=False}")
            String plantillaExportacion,
            @Value("${caudal.aquarius.dias:7}") int dias,
            @Value("${caudal.aquarius.cache-minutos:15}") long cacheMinutos,
            @Value("${caudal.aquarius.timeout-segundos:8}") int timeoutSegundos,
            @Value("${caudal.aquarius.horas-antiguedad:24}") long horasAntiguedad,
            @Value("${caudal.aquarius.zona:-05:00}") String zona) {
        this(crearRestClient(timeoutSegundos), catalogo, habilitado, urlBase, plantillaExportacion, dias,
                Duration.ofMinutes(Math.max(1, cacheMinutos)), Duration.ofHours(Math.max(1, horasAntiguedad)),
                ZoneOffset.of(zona), historial);
    }

    /** Constructor para pruebas. */
    AquariusCliente(RestClient restClient, CatalogoEstacionesCaudal catalogo, boolean habilitado, String urlBase,
                    String plantillaExportacion, int dias, Duration cacheTtl, Duration antiguedadMaxima,
                    ZoneOffset zonaPorDefecto, HistorialCaudal historial) {
        this.historial = historial == null ? HistorialCaudal.NINGUNO : historial;
        this.restClient = restClient;
        this.catalogo = catalogo;
        this.habilitado = habilitado;
        this.urlBase = urlBase == null ? "" : urlBase.replaceAll("/+$", "");
        this.plantillaExportacion = plantillaExportacion;
        this.dias = Math.max(1, dias);
        this.cacheTtl = cacheTtl;
        this.antiguedadMaxima = antiguedadMaxima;
        this.zonaPorDefecto = zonaPorDefecto;
    }

    private static RestClient crearRestClient(int timeoutSegundos) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        Duration t = Duration.ofSeconds(Math.max(1, timeoutSegundos));
        fabrica.setConnectTimeout(t);
        fabrica.setReadTimeout(t);
        return RestClient.builder().requestFactory(fabrica).build();
    }

    @Override
    public CaudalObservadoDTO obtener(Long reachId, String nombreRio, double latitud, double longitud) {
        if (!habilitado) {
            return CaudalObservadoDTO.noDisponible(null, null,
                    "La consulta de caudal medido está desactivada (caudal.aquarius.habilitado=false).");
        }
        Optional<CatalogoEstacionesCaudal.Coincidencia> coincidencia =
                catalogo.buscar(reachId, nombreRio, latitud, longitud);
        if (coincidencia.isEmpty()) {
            String motivo = catalogo.estaciones().isEmpty()
                    ? "Todavía no hay estaciones de caudal configuradas (catalogo/estaciones-caudal.json)."
                    : String.format(java.util.Locale.US,
                    "No hay una estación de caudal medido a menos de %.0f km de este punto del río.",
                    catalogo.radioKm());
            return CaudalObservadoDTO.noDisponible(null, null, motivo);
        }
        return conDistancia(consultarEstacion(coincidencia.get().estacion(), false),
                redondear(coincidencia.get().distanciaKm()));
    }

    /**
     * Descarga los datos de una estación y guarda en la base de datos los puntos nuevos.
     * Lo usa la sincronización periódica.
     *
     * @param estacion estación a sincronizar
     * @return resultado de la consulta
     */
    public CaudalObservadoDTO sincronizar(EstacionCaudal estacion) {
        return consultarEstacion(estacion, true);
    }

    // Usa la caché vigente o consulta el portal; si falla, recurre a la caché vencida o a la base de datos.
    private CaudalObservadoDTO consultarEstacion(EstacionCaudal estacion, boolean forzar) {
        EntradaCache entrada = cache.get(estacion.identificador());
        Instant ahora = Instant.now();
        if (!forzar && entrada != null && entrada.fechaConsulta.plus(cacheTtl).isAfter(ahora)) {
            return entrada.datos;
        }
        String motivo;
        try {
            CaudalObservadoDTO datos = consultar(estacion, null, ahora);
            if (datos.disponible()) {
                cache.put(estacion.identificador(), new EntradaCache(ahora, datos));
                guardarEnHistorial(estacion, datos.serie());
                return datos;
            }
            motivo = datos.advertencia();
        } catch (Exception e) {
            log.warn("No se pudo consultar AQUARIUS para la estación {}: {}", estacion.identificador(), e.getMessage());
            motivo = "El portal de hidrometeorología del Canal no respondió.";
        }
        if (entrada != null) {
            return desdeCache(entrada, null, motivo);
        }
        CaudalObservadoDTO guardado = desdeHistorial(estacion, ahora, motivo);
        return guardado != null ? guardado : CaudalObservadoDTO.noDisponible(estacion, null,
                motivo + " Se reintentará más tarde.");
    }

    private void guardarEnHistorial(EstacionCaudal estacion, List<CaudalObservadoDTO.PuntoCaudal> serie) {
        try {
            int nuevas = historial.guardar(estacion, serie);
            if (nuevas > 0) {
                log.debug("Guardadas {} mediciones nuevas de la estación {}.", nuevas, estacion.identificador());
            }
        } catch (Exception e) {
            log.warn("No se pudieron guardar las mediciones de la estación {}: {}",
                    estacion.identificador(), e.getMessage());
        }
    }

    // Arma la respuesta con los datos guardados en la base de datos, o null si no hay.
    private CaudalObservadoDTO desdeHistorial(EstacionCaudal estacion, Instant ahora, String motivo) {
        List<CaudalObservadoDTO.PuntoCaudal> serie;
        try {
            serie = historial.leer(estacion.identificador(), ahora.minus(Duration.ofDays(dias)));
        } catch (Exception e) {
            return null;
        }
        if (serie.isEmpty()) {
            return null;
        }
        CaudalObservadoDTO base = resumir(estacion, serie, ahora);
        return new CaudalObservadoDTO(true, base.fuente(), base.estacionId(), base.estacionNombre(),
                base.estacionLatitud(), base.estacionLongitud(), null, base.caudalActual(), base.fechaUltimoDato(),
                base.caudalMaximo(), base.caudalMinimo(), base.serie(), base.fechaConsulta(),
                motivo + " Se muestran las mediciones guardadas en la base de datos.",
                base.umbrales(), base.nivelMedido());
    }

    // Descarga y procesa la exportación CSV de una estación.
    private CaudalObservadoDTO consultar(EstacionCaudal estacion, Double distancia, Instant ahora) {
        URI uri = construirUri(estacion, ahora);
        // Se pide en inglés para recibir siempre comas como separador y punto decimal.
        String csv = restClient.get().uri(uri)
                .header("Accept-Language", "en-US")
                .retrieve().body(String.class);
        List<CaudalObservadoDTO.PuntoCaudal> serie = ExportacionAquariusParser.parsear(csv, zonaPorDefecto);
        if (serie.isEmpty()) {
            return CaudalObservadoDTO.noDisponible(estacion, distancia,
                    "El portal respondió, pero no hay datos de caudal de los últimos " + dias + " días.");
        }
        return resumir(estacion, serie, ahora);
    }

    // Calcula último valor, máximo y mínimo de una serie y arma la respuesta.
    private CaudalObservadoDTO resumir(EstacionCaudal estacion, List<CaudalObservadoDTO.PuntoCaudal> serie,
                                       Instant ahora) {
        CaudalObservadoDTO.PuntoCaudal ultimo = serie.get(serie.size() - 1);
        double max = serie.stream().mapToDouble(CaudalObservadoDTO.PuntoCaudal::caudal).max().orElse(0);
        double min = serie.stream().mapToDouble(CaudalObservadoDTO.PuntoCaudal::caudal).min().orElse(0);
        String advertencia = ultimo.fecha().plus(antiguedadMaxima).isBefore(ahora)
                ? "El último dato medido es del " + ultimo.fecha() + "; puede no reflejar el caudal actual."
                : null;
        return new CaudalObservadoDTO(
                true, CaudalObservadoDTO.FUENTE, estacion.identificador(), estacion.nombre(),
                estacion.latitud(), estacion.longitud(), null,
                redondear(ultimo.caudal()), ultimo.fecha(), redondear(max), redondear(min),
                List.copyOf(serie), ahora, advertencia, estacion.umbrales(),
                estacion.umbrales() != null && estacion.umbrales().validos()
                        ? estacion.umbrales().nivel(ultimo.caudal()) : null);
    }

    /**
     * Arma la URL de exportación reemplazando {@code {dataset}}, {@code {inicio}},
     * {@code {fin}} y {@code {dias}}. Si la URL es relativa se antepone la URL base.
     *
     * @param estacion estación a consultar
     * @param ahora    instante de referencia
     * @return URI absoluta
     */
    URI construirUri(EstacionCaudal estacion, Instant ahora) {
        String plantilla = estacion.urlExportacion() != null && !estacion.urlExportacion().isBlank()
                ? estacion.urlExportacion().strip()
                : plantillaExportacion;
        LocalDate fin = ahora.atOffset(zonaPorDefecto).toLocalDate().plusDays(1);
        LocalDate inicio = fin.minusDays(dias + 1L);
        String dataSet = estacion.dataSet() == null ? "" : estacion.dataSet();
        String url = plantilla
                .replace("{dataset}", URLEncoder.encode(dataSet, StandardCharsets.UTF_8))
                .replace("{inicio}", inicio.toString())
                .replace("{fin}", fin.toString())
                .replace("{dias}", Integer.toString(dias));
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = urlBase + (url.startsWith("/") ? "" : "/") + url;
        }
        return URI.create(url);
    }

    private static CaudalObservadoDTO desdeCache(EntradaCache entrada, Double distancia, String detalle) {
        CaudalObservadoDTO p = entrada.datos;
        String aviso = (detalle != null ? detalle + " " : "")
                + "Se muestran los datos consultados el " + entrada.fechaConsulta + ".";
        return new CaudalObservadoDTO(true, p.fuente(), p.estacionId(), p.estacionNombre(), p.estacionLatitud(),
                p.estacionLongitud(), distancia, p.caudalActual(), p.fechaUltimoDato(), p.caudalMaximo(),
                p.caudalMinimo(), p.serie(), p.fechaConsulta(), aviso, p.umbrales(), p.nivelMedido());
    }

    private static CaudalObservadoDTO conDistancia(CaudalObservadoDTO p, Double distancia) {
        return new CaudalObservadoDTO(p.disponible(), p.fuente(), p.estacionId(), p.estacionNombre(),
                p.estacionLatitud(), p.estacionLongitud(), distancia, p.caudalActual(), p.fechaUltimoDato(),
                p.caudalMaximo(), p.caudalMinimo(), p.serie(), p.fechaConsulta(), p.advertencia(),
                p.umbrales(), p.nivelMedido());
    }

    private static Double redondear(Double valor) {
        return valor == null ? null : Math.round(valor * 100.0) / 100.0;
    }

    // Entrada de la caché: instante de consulta y datos obtenidos.
    private record EntradaCache(Instant fechaConsulta, CaudalObservadoDTO datos) {
    }
}
