package com.alerta.sistema_alerta_inundaciones.observado;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Lista de estaciones de caudal disponibles y búsqueda de la más cercana a un río.
 *
 * Se lee una sola vez al arrancar desde {@code caudal.aquarius.estaciones}
 * (por defecto {@code classpath:catalogo/estaciones-caudal.json}). Las entradas
 * incompletas se ignoran con un aviso en el log.
 */
@Component
public class CatalogoEstacionesCaudal {

    private static final Logger log = LoggerFactory.getLogger(CatalogoEstacionesCaudal.class);
    private static final double RADIO_TIERRA_KM = 6371.0;
    /** Distancia máxima para asociar por nombre de río (un mismo río puede ser largo). */
    private static final double RADIO_POR_NOMBRE_KM = 60.0;

    private final List<EstacionCaudal> estaciones;
    private final double radioKm;

    /**
     * Crea el catálogo leyendo el archivo configurado.
     *
     * @param resourceLoader cargador de recursos de Spring
     * @param ubicacion      ruta del JSON ({@code classpath:...} o {@code file:...})
     * @param radioKm        distancia máxima para asociar una estación a un río
     */
    @Autowired
    public CatalogoEstacionesCaudal(
            ResourceLoader resourceLoader,
            @Value("${caudal.aquarius.estaciones:classpath:catalogo/estaciones-caudal.json}") String ubicacion,
            @Value("${caudal.aquarius.radio-km:15}") double radioKm) {
        this(leer(resourceLoader.getResource(ubicacion), ubicacion), radioKm);
    }

    /**
     * Crea el catálogo con una lista dada (para pruebas).
     *
     * @param estaciones estaciones disponibles
     * @param radioKm    distancia máxima para asociar una estación a un río
     */
    public CatalogoEstacionesCaudal(List<EstacionCaudal> estaciones, double radioKm) {
        this.estaciones = estaciones.stream().filter(CatalogoEstacionesCaudal::esValida).toList();
        this.radioKm = radioKm;
    }

    /**
     * Devuelve las estaciones válidas del catálogo.
     *
     * @return lista inmutable de estaciones
     */
    public List<EstacionCaudal> estaciones() {
        return estaciones;
    }

    /**
     * Radio máximo de búsqueda en kilómetros.
     *
     * @return radio configurado
     */
    public double radioKm() {
        return radioKm;
    }

    /**
     * Busca la estación que corresponde a un río, en este orden:
     * <ol>
     *   <li>una estación asociada a mano a su tramo de GEOGloWS ({@code reachIds});</li>
     *   <li>la estación más cercana dentro del radio configurado;</li>
     *   <li>la más cercana cuya subcuenca aparece en el nombre del río (por ejemplo,
     *       un río llamado "Chagres" usa la estación de la subcuenca Chagres), hasta
     *       {@value #RADIO_POR_NOMBRE_KM} km.</li>
     * </ol>
     *
     * @param reachId   tramo de GEOGloWS del río, o {@code null}
     * @param nombreRio nombre del río, o {@code null}
     * @param latitud   latitud del punto del río
     * @param longitud  longitud del punto del río
     * @return estación y distancia, o vacío si no hay ninguna aplicable
     */
    public Optional<Coincidencia> buscar(Long reachId, String nombreRio, double latitud, double longitud) {
        if (reachId != null) {
            for (EstacionCaudal e : estaciones) {
                if (e.reachIds() != null && e.reachIds().contains(reachId)) {
                    return Optional.of(new Coincidencia(e, distancia(e, latitud, longitud)));
                }
            }
        }
        Optional<Coincidencia> cercana = estaciones.stream()
                .filter(EstacionCaudal::tieneCoordenadas)
                .map(e -> new Coincidencia(e, distancia(e, latitud, longitud)))
                .filter(c -> c.distanciaKm() <= radioKm)
                .min(Comparator.comparingDouble(Coincidencia::distanciaKm));
        if (cercana.isPresent() || nombreRio == null || nombreRio.isBlank()) {
            return cercana;
        }
        String nombre = " " + normalizar(nombreRio) + " ";
        return estaciones.stream()
                .filter(EstacionCaudal::tieneCoordenadas)
                .filter(e -> e.subcuenca() != null && !normalizar(e.subcuenca()).startsWith("cuenca")
                        && nombre.contains(" " + normalizar(e.subcuenca()) + " "))
                .map(e -> new Coincidencia(e, distancia(e, latitud, longitud)))
                .filter(c -> c.distanciaKm() <= RADIO_POR_NOMBRE_KM)
                .min(Comparator.comparingDouble(Coincidencia::distanciaKm));
    }

    /**
     * Estación asociada a mano a un tramo de GEOGloWS.
     *
     * @param reachId tramo de GEOGloWS
     * @return estación, o vacío si ninguna lo tiene en {@code reachIds}
     */
    public Optional<EstacionCaudal> porTramo(long reachId) {
        return estaciones.stream()
                .filter(e -> e.reachIds() != null && e.reachIds().contains(reachId))
                .findFirst();
    }

    /**
     * Versión sin nombre de río (solo tramo y distancia).
     *
     * @param reachId  tramo de GEOGloWS del río, o {@code null}
     * @param latitud  latitud del punto del río
     * @param longitud longitud del punto del río
     * @return estación y distancia, o vacío
     */
    public Optional<Coincidencia> buscar(Long reachId, double latitud, double longitud) {
        return buscar(reachId, null, latitud, longitud);
    }

    private static Double distancia(EstacionCaudal e, double latitud, double longitud) {
        return e.tieneCoordenadas() ? distanciaKm(latitud, longitud, e.latitud(), e.longitud()) : null;
    }

    // Minúsculas, sin tildes y solo letras y números separados por un espacio.
    static String normalizar(String texto) {
        String sinTildes = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return sinTildes.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
    }

    /**
     * Distancia entre dos puntos sobre la superficie terrestre (fórmula de haversine).
     *
     * @param lat1 latitud del primer punto
     * @param lon1 longitud del primer punto
     * @param lat2 latitud del segundo punto
     * @param lon2 longitud del segundo punto
     * @return distancia en kilómetros
     */
    static double distanciaKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * RADIO_TIERRA_KM * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    // Una estación necesita identificador y una forma de pedir sus datos.
    private static boolean esValida(EstacionCaudal e) {
        boolean ok = e != null && e.identificador() != null && !e.identificador().isBlank()
                && ((e.dataSet() != null && !e.dataSet().isBlank())
                || (e.urlExportacion() != null && !e.urlExportacion().isBlank()));
        if (!ok) {
            log.warn("Estación de caudal ignorada por estar incompleta: {}", e);
        }
        return ok;
    }

    // Lee el JSON del catálogo; si no existe o es inválido, devuelve una lista vacía.
    private static List<EstacionCaudal> leer(Resource recurso, String ubicacion) {
        if (!recurso.exists()) {
            log.info("No hay catálogo de estaciones de caudal en {}; el caudal medido no estará disponible.", ubicacion);
            return List.of();
        }
        ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        try (InputStream entrada = recurso.getInputStream()) {
            List<EstacionCaudal> lista = mapper.readValue(entrada, new TypeReference<List<EstacionCaudal>>() { });
            return lista == null ? List.of() : new ArrayList<>(lista);
        } catch (Exception e) {
            log.error("No se pudo leer el catálogo de estaciones de caudal {}: {}", ubicacion, e.getMessage());
            return List.of();
        }
    }

    /**
     * Estación encontrada para un río.
     *
     * @param estacion    estación elegida
     * @param distanciaKm distancia al punto del río, o {@code null} si la estación no tiene coordenadas
     */
    public record Coincidencia(EstacionCaudal estacion, Double distanciaKm) {
    }
}
