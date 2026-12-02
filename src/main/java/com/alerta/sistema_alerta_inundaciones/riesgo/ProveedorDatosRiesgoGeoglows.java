package com.alerta.sistema_alerta_inundaciones.riesgo;

import com.alerta.sistema_alerta_inundaciones.GEOGLOWS.ClienteApiGeoglows;
import com.alerta.sistema_alerta_inundaciones.GEOGLOWS.LectorDatosIngresados;
import com.alerta.sistema_alerta_inundaciones.clima.DatosPrecipitacion;
import com.alerta.sistema_alerta_inundaciones.clima.ProveedorPrecipitacion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.alerta.sistema_alerta_inundaciones.observado.CaudalObservadoDTO;
import com.alerta.sistema_alerta_inundaciones.observado.CatalogoEstacionesCaudal;
import com.alerta.sistema_alerta_inundaciones.observado.ProveedorCaudalObservado;
import com.alerta.sistema_alerta_inundaciones.observado.EstacionCaudal;
import com.alerta.sistema_alerta_inundaciones.observado.UmbralesMedidos;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Reutiliza el cliente y el modelo existentes de GEOGloWS y añade la consulta
 * de precipitación. Si Open-Meteo falla, el caudal sigue siendo evaluable y la
 * falta de lluvia queda registrada como advertencia.
 */
@Service
public class ProveedorDatosRiesgoGeoglows implements ProveedorDatosRiesgo {

    private static final Logger log = LoggerFactory.getLogger(ProveedorDatosRiesgoGeoglows.class);

    private final ClienteApiGeoglows clienteGeoglows;
    private final ProveedorPrecipitacion proveedorPrecipitacion;
    private final CatalogoEstacionesCaudal estacionesCaudal;
    private final ProveedorCaudalObservado caudalObservado;

    /**
     * Crea el proveedor con sus fuentes de datos.
     *
     * @param clienteGeoglows        cliente de la API de GEOGloWS
     * @param proveedorPrecipitacion fuente del pronóstico de precipitación
     */
    public ProveedorDatosRiesgoGeoglows(ClienteApiGeoglows clienteGeoglows,
                                        ProveedorPrecipitacion proveedorPrecipitacion) {
        this(clienteGeoglows, proveedorPrecipitacion, null, null);
    }

    /**
     * Crea el proveedor con calibración de umbrales, sin caudal medido en la alerta.
     *
     * @param clienteGeoglows        cliente de la API de GEOGloWS
     * @param proveedorPrecipitacion fuente del pronóstico de precipitación
     * @param estacionesCaudal       estaciones con umbrales medidos, o {@code null}
     */
    public ProveedorDatosRiesgoGeoglows(ClienteApiGeoglows clienteGeoglows,
                                        ProveedorPrecipitacion proveedorPrecipitacion,
                                        CatalogoEstacionesCaudal estacionesCaudal) {
        this(clienteGeoglows, proveedorPrecipitacion, estacionesCaudal, null);
    }

    /**
     * Crea el proveedor con calibración de umbrales a partir de estaciones de caudal.
     *
     * @param clienteGeoglows        cliente de la API de GEOGloWS
     * @param proveedorPrecipitacion fuente del pronóstico de precipitación
     * @param estacionesCaudal       estaciones con umbrales medidos, o {@code null}
     * @param caudalObservado        fuente del caudal medido (portal del Canal), o {@code null}
     */
    @Autowired
    public ProveedorDatosRiesgoGeoglows(ClienteApiGeoglows clienteGeoglows,
                                        ProveedorPrecipitacion proveedorPrecipitacion,
                                        CatalogoEstacionesCaudal estacionesCaudal,
                                        ProveedorCaudalObservado caudalObservado) {
        this.clienteGeoglows = clienteGeoglows;
        this.proveedorPrecipitacion = proveedorPrecipitacion;
        this.estacionesCaudal = estacionesCaudal;
        this.caudalObservado = caudalObservado;
    }

    /**
     * Obtiene el pronóstico y los umbrales de GEOGloWS y la precipitación de la
     * zona. Si la precipitación falla, el caudal se devuelve igualmente con una advertencia.
     *
     * @param reachId   identificador del tramo en GEOGloWS
     * @param nombreRio nombre del río; si es vacío se usa "Tramo" más el reachId
     * @param latitud   latitud del río, o {@code null} si no está configurada
     * @param longitud  longitud del río, o {@code null} si no está configurada
     * @return instantánea de datos del tramo
     * @throws IOException          si GEOGloWS no devuelve una serie de caudal ni umbrales utilizables
     * @throws InterruptedException si la consulta a GEOGloWS es interrumpida
     */
    @Override
    public DatosRiesgoTramo obtener(long reachId, String nombreRio, Double latitud, Double longitud)
            throws IOException, InterruptedException {
        LectorDatosIngresados lector = new LectorDatosIngresados(clienteGeoglows);
        lector.sincronizarTramo(reachId, "cuenca", "N/D");

        LectorDatosIngresados.PronosticoCaudal pronostico = lector.pronosticos.get(reachId);
        LectorDatosIngresados.UmbralAlerta umbrales = lector.umbrales.get(reachId);

        if (pronostico == null || pronostico.mediaSerie == null || pronostico.mediaSerie.isEmpty()) {
            throw new IOException("GEOGloWS no devolvió una serie de caudal utilizable para el tramo " + reachId + ".");
        }
        if (umbrales == null) {
            throw new IOException("No se pudieron obtener los umbrales de caudal para el tramo " + reachId + ".");
        }

        Instant ahora = Instant.now();
        List<DatosRiesgoTramo.PuntoCaudal> todos = new ArrayList<>();
        for (LectorDatosIngresados.SerieTemporalPunto punto : pronostico.mediaSerie) {
            if (punto != null && punto.fecha != null && Double.isFinite(punto.valor)) {
                todos.add(new DatosRiesgoTramo.PuntoCaudal(punto.fecha, punto.valor));
            }
        }
        if (todos.isEmpty()) {
            throw new IOException("GEOGloWS devolvió puntos de caudal sin fecha o valor válido.");
        }

        // Para el riesgo se prioriza el horizonte futuro; si la serie ya no tiene
        // futuro (dato viejo), se conserva la serie completa para que el evaluador
        // pueda marcarla como desactualizada.
        List<DatosRiesgoTramo.PuntoCaudal> futuros = todos.stream()
                .filter(p -> !p.fecha().isBefore(ahora.minus(Duration.ofHours(1))))
                .sorted(Comparator.comparing(DatosRiesgoTramo.PuntoCaudal::fecha))
                .toList();
        List<DatosRiesgoTramo.PuntoCaudal> base = futuros.isEmpty() ? todos : futuros;

        double caudalMaximo = base.stream().mapToDouble(DatosRiesgoTramo.PuntoCaudal::caudal).max().orElse(0.0);
        DatosRiesgoTramo.PuntoCaudal puntoActual = base.stream()
                .min(Comparator.comparingLong(p -> Math.abs(Duration.between(ahora, p.fecha()).toSeconds())))
                .orElse(base.get(0));

        List<String> advertencias = new ArrayList<>();
        if (umbrales.fuenteCalibracion != null
                && umbrales.fuenteCalibracion.toLowerCase(java.util.Locale.ROOT).contains("referencia")) {
            advertencias.add("GEOGloWS no entregó periodos de retorno utilizables; se usan umbrales de referencia.");
        }

        Umbrales u = calibrar(reachId, umbrales, advertencias);

        DatosPrecipitacion precipitacion;
        boolean coordenadasValidas = latitud != null && longitud != null
                && Double.isFinite(latitud) && Double.isFinite(longitud)
                && !(latitud == 0.0 && longitud == 0.0);
        if (coordenadasValidas) {
            try {
                precipitacion = proveedorPrecipitacion.obtener(latitud, longitud);
            } catch (RuntimeException e) {
                log.warn("Fallo inesperado al consultar precipitación para el tramo {}: {}", reachId, e.getMessage());
                precipitacion = DatosPrecipitacion.noDisponible(latitud, longitud,
                        "No se pudo consultar la precipitación: " + e.getMessage());
            }
        } else {
            precipitacion = DatosPrecipitacion.noDisponible(0.0, 0.0,
                    "El río no tiene coordenadas configuradas; no se consultó precipitación.");
            advertencias.add("Configure latitud y longitud del río para incorporar la precipitación.");
        }

        if (precipitacion.advertencia() != null) {
            advertencias.add(precipitacion.advertencia());
        }

        return new DatosRiesgoTramo(
                reachId,
                nombreRio != null && !nombreRio.isBlank() ? nombreRio : "Tramo " + reachId,
                latitud,
                longitud,
                puntoActual.caudal(),
                caudalMaximo,
                u.vigilancia(),
                u.alerta(),
                u.emergencia(),
                pronostico.fechaEmision,
                "GEOGloWS API v2 (forecaststats/" + reachId + ")",
                u.fuente(),
                List.copyOf(base),
                precipitacion,
                List.copyOf(advertencias),
                medido(reachId, nombreRio, latitud, longitud)
        );
    }

    /**
     * Último caudal medido en la estación del Canal asociada al tramo, solo si
     * esa estación tiene caudales de riesgo propios (Q2/Q5/Q25 medidos). Si el
     * portal falla, la evaluación sigue solo con el pronóstico.
     */
    DatosRiesgoTramo.CaudalMedido medido(long reachId, String nombreRio, Double latitud, Double longitud) {
        if (estacionesCaudal == null || caudalObservado == null) {
            return null;
        }
        Optional<EstacionCaudal> estacion = estacionesCaudal.porTramo(reachId);
        if (estacion.isEmpty() || estacion.get().umbrales() == null || !estacion.get().umbrales().validos()) {
            return null;
        }
        EstacionCaudal e = estacion.get();
        try {
            CaudalObservadoDTO dto = caudalObservado.obtener(reachId, nombreRio,
                    latitud != null ? latitud : e.latitud(), longitud != null ? longitud : e.longitud());
            if (dto == null || !dto.disponible() || dto.caudalActual() == null || dto.fechaUltimoDato() == null
                    || !e.identificador().equals(dto.estacionId())) {
                return null;
            }
            UmbralesMedidos m = e.umbrales();
            return new DatosRiesgoTramo.CaudalMedido(dto.caudalActual(), dto.fechaUltimoDato(),
                    "estación " + e.nombre() + " (" + e.identificador() + ")", m.q2(), m.q5(), m.q25());
        } catch (RuntimeException ex) {
            log.warn("No se pudo leer el caudal medido del tramo {}: {}", reachId, ex.getMessage());
            return null;
        }
    }

    /** Umbrales finales y su origen. */
    record Umbrales(double vigilancia, double alerta, double emergencia, String fuente) {
    }

    /**
     * Ajusta los umbrales con los caudales de riesgo medidos en una estación del
     * Canal, si el tramo tiene una asociada.
     *
     * <p>La alerta compara el pronóstico de GEOGloWS, que tiene su propio sesgo,
     * así que los umbrales medidos no se usan tal cual: se llevan a la escala del
     * modelo con el factor {@code Q2 GEOGloWS / Q2 medido} (ajuste en el periodo
     * de 2 años). Así se respeta la forma de la curva medida (la distancia entre
     * Q2, Q5 y Q25) y el sesgo del modelo. Si GEOGloWS no entregó periodos de
     * retorno, se usan los medidos directamente, con una advertencia.</p>
     */
    Umbrales calibrar(long reachId, LectorDatosIngresados.UmbralAlerta geo, List<String> advertencias) {
        Umbrales original = new Umbrales(geo.caudalVigilancia, geo.caudalAlerta, geo.caudalEmergencia,
                geo.fuenteCalibracion);
        if (estacionesCaudal == null) {
            return original;
        }
        Optional<EstacionCaudal> estacion = estacionesCaudal.porTramo(reachId);
        if (estacion.isEmpty() || estacion.get().umbrales() == null || !estacion.get().umbrales().validos()) {
            return original;
        }
        EstacionCaudal e = estacion.get();
        UmbralesMedidos m = e.umbrales();
        boolean geoReales = geo.fuenteCalibracion == null
                || !geo.fuenteCalibracion.toLowerCase(java.util.Locale.ROOT).contains("referencia");
        String detalle = "estación " + e.nombre() + " (" + e.identificador() + "), " + m.anios()
                + " máximos anuales " + m.periodo();
        if (geoReales && geo.caudalVigilancia > 0) {
            double factor = geo.caudalVigilancia / m.q2();
            advertencias.add(String.format(java.util.Locale.ROOT,
                    "Umbrales calibrados con lo medido en la %s. En el periodo de 2 años GEOGloWS da %.0f m³/s y "
                            + "la estación %.0f m³/s (factor %.2f).", detalle, geo.caudalVigilancia, m.q2(), factor));
            return new Umbrales(redondear(m.q2() * factor), redondear(m.q5() * factor), redondear(m.q25() * factor),
                    "Calibrados con " + detalle + " (Gumbel)");
        }
        advertencias.add("Se usan los umbrales medidos en la " + detalle
                + ", sin corregir el sesgo de GEOGloWS porque no entregó periodos de retorno.");
        return new Umbrales(m.q2(), m.q5(), m.q25(), "Medidos en " + detalle + " (Gumbel)");
    }

    private static double redondear(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
