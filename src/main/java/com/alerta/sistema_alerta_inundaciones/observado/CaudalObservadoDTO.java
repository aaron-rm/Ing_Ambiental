package com.alerta.sistema_alerta_inundaciones.observado;

import java.time.Instant;
import java.util.List;

/**
 * Caudal medido en una estación cercana a un río, para compararlo con el caudal
 * simulado por GEOGloWS.
 *
 * @param disponible      {@code true} si hay al menos un dato medido utilizable
 * @param fuente          descripción de la fuente de datos
 * @param estacionId      identificador de la estación en AQUARIUS, o {@code null}
 * @param estacionNombre  nombre de la estación, o {@code null}
 * @param estacionLatitud latitud de la estación, o {@code null}
 * @param estacionLongitud longitud de la estación, o {@code null}
 * @param distanciaKm     distancia entre el punto del río y la estación, o {@code null}
 * @param caudalActual    último caudal medido en m³/s, o {@code null}
 * @param fechaUltimoDato instante del último dato medido, o {@code null}
 * @param caudalMaximo    caudal máximo de la serie en m³/s, o {@code null}
 * @param caudalMinimo    caudal mínimo de la serie en m³/s, o {@code null}
 * @param serie           serie medida ordenada por fecha (puede estar vacía)
 * @param fechaConsulta   instante en que se consultó la fuente, o {@code null}
 * @param advertencia     motivo de no disponibilidad o aviso sobre los datos, o {@code null}
 * @param umbrales        caudales de riesgo calculados con lo medido en la estación, o {@code null}
 * @param nivelMedido     nivel del último caudal medido frente a esos umbrales, o {@code null}
 */
public record CaudalObservadoDTO(
        boolean disponible,
        String fuente,
        String estacionId,
        String estacionNombre,
        Double estacionLatitud,
        Double estacionLongitud,
        Double distanciaKm,
        Double caudalActual,
        Instant fechaUltimoDato,
        Double caudalMaximo,
        Double caudalMinimo,
        List<PuntoCaudal> serie,
        Instant fechaConsulta,
        String advertencia,
        UmbralesMedidos umbrales,
        String nivelMedido
) {

    /** Nombre de la fuente que se muestra al usuario. */
    public static final String FUENTE = "Canal de Panamá – Hidrometeorología (AQUARIUS)";

    /**
     * Valor de caudal medido en un instante.
     *
     * @param fecha  instante de la medición, en UTC
     * @param caudal caudal en m³/s
     */
    public record PuntoCaudal(Instant fecha, double caudal) {
    }

    /**
     * Crea un resultado sin datos.
     *
     * @param estacion    estación considerada, o {@code null} si no hay
     * @param distanciaKm distancia a la estación, o {@code null}
     * @param motivo      explicación para el usuario
     * @return resultado no disponible
     */
    public static CaudalObservadoDTO noDisponible(EstacionCaudal estacion, Double distanciaKm, String motivo) {
        return new CaudalObservadoDTO(
                false, FUENTE,
                estacion != null ? estacion.identificador() : null,
                estacion != null ? estacion.nombre() : null,
                estacion != null ? estacion.latitud() : null,
                estacion != null ? estacion.longitud() : null,
                distanciaKm, null, null, null, null, List.of(), null, motivo,
                estacion != null ? estacion.umbrales() : null, null);
    }
}
