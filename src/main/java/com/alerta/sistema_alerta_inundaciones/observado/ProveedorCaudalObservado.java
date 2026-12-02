package com.alerta.sistema_alerta_inundaciones.observado;

/**
 * Fuente de caudal medido (real) en estaciones hidrométricas.
 */
public interface ProveedorCaudalObservado {

    /**
     * Obtiene el caudal medido en la estación asociada a un punto de río.
     *
     * @param reachId   tramo de GEOGloWS del río, o {@code null}
     * @param nombreRio nombre del río, para asociarlo con la subcuenca de una estación, o {@code null}
     * @param latitud  latitud del punto de referencia del río
     * @param longitud longitud del punto de referencia del río
     * @return caudal medido; nunca {@code null}. Si no hay datos, {@code disponible} es {@code false}
     */
    CaudalObservadoDTO obtener(Long reachId, String nombreRio, double latitud, double longitud);
}
