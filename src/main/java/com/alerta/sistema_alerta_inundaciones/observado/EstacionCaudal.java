package com.alerta.sistema_alerta_inundaciones.observado;

import java.util.List;

/**
 * Estación hidrométrica que mide caudal real en un río.
 *
 * Se declara en {@code catalogo/estaciones-caudal.json}. Los datos se copian del
 * portal AQUARIUS del Canal de Panamá (ventana emergente de la ubicación y campo
 * "Export URL" de la página de exportación).
 *
 * @param identificador  identificador de la ubicación en AQUARIUS ("Location Identifier")
 * @param nombre         nombre visible de la estación
 * @param carpeta        cuenca y subcuenca según el portal, p. ej. {@code Cuenca Alhajuela.Chagres}
 * @param latitud        latitud en grados decimales
 * @param longitud       longitud en grados decimales
 * @param dataSet        identificador del conjunto de datos de caudal, p. ej. {@code Discharge.Telemetria@123}
 * @param urlExportacion URL de exportación copiada del portal; si se indica, reemplaza la plantilla general
 * @param reachIds       tramos de GEOGloWS asociados a mano; si el río tiene uno de estos, se usa esta
 *                       estación sin importar la distancia
 * @param umbrales       caudales de riesgo calculados con lo medido, o {@code null} si no hay historial suficiente
 */
public record EstacionCaudal(
        String identificador,
        String nombre,
        String carpeta,
        Double latitud,
        Double longitud,
        String dataSet,
        String urlExportacion,
        List<Long> reachIds,
        UmbralesMedidos umbrales
) {

    /**
     * Indica si la estación tiene coordenadas válidas.
     *
     * @return {@code true} si latitud y longitud están definidas
     */
    public boolean tieneCoordenadas() {
        return latitud != null && longitud != null;
    }

    /**
     * Subcuenca o cuenca de la estación (último tramo de la carpeta del portal).
     *
     * @return nombre de la subcuenca, o {@code null} si no se conoce
     */
    public String subcuenca() {
        if (carpeta == null || carpeta.isBlank()) {
            return null;
        }
        String[] partes = carpeta.split("\\.");
        return partes[partes.length - 1].strip();
    }
}
