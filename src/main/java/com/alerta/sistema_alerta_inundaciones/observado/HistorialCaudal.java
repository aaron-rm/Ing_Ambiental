package com.alerta.sistema_alerta_inundaciones.observado;

import java.time.Instant;
import java.util.List;

/**
 * Almacén del historial de caudal medido. Separado del cliente para poder
 * probarlo sin base de datos.
 */
public interface HistorialCaudal {

    /**
     * Guarda los puntos que aún no estén guardados.
     *
     * @param estacion estación de origen
     * @param serie    puntos medidos en m³/s
     * @return cantidad de puntos nuevos guardados
     */
    int guardar(EstacionCaudal estacion, List<CaudalObservadoDTO.PuntoCaudal> serie);

    /**
     * Lee los puntos guardados de una estación desde un instante.
     *
     * @param estacionId identificador de la estación
     * @param desde      instante inicial
     * @return puntos en orden cronológico
     */
    List<CaudalObservadoDTO.PuntoCaudal> leer(String estacionId, Instant desde);

    /** Historial que no guarda nada (pruebas o sin base de datos). */
    HistorialCaudal NINGUNO = new HistorialCaudal() {
        @Override
        public int guardar(EstacionCaudal estacion, List<CaudalObservadoDTO.PuntoCaudal> serie) {
            return 0;
        }

        @Override
        public List<CaudalObservadoDTO.PuntoCaudal> leer(String estacionId, Instant desde) {
            return List.of();
        }
    };
}
