package com.alerta.sistema_alerta_inundaciones.local;

import java.time.Instant;
import java.util.Optional;

/**
 * Copia local de las respuestas de las APIs externas (GEOGloWS y Open-Meteo).
 *
 * <p>La guarda la base de datos de esta PC para que la ficha de cada río se
 * arme al instante, sin esperar a la API remota. Si la base falla, las
 * implementaciones no lanzan excepciones: el cliente sigue consultando en vivo.</p>
 */
public interface AlmacenDatosLocales {

    /**
     * Lee la última respuesta guardada.
     *
     * @param clave identificador de la consulta (fuente, ruta y parámetros)
     * @return la respuesta y la hora de descarga, o vacío si no hay copia
     */
    Optional<DatoLocal> leer(String clave);

    /**
     * Guarda (o reemplaza) la respuesta de una consulta.
     *
     * @param clave  identificador de la consulta
     * @param fuente nombre corto de la API de origen
     * @param cuerpo cuerpo JSON tal como lo devolvió la API
     * @param fecha  hora de la descarga
     */
    void guardar(String clave, String fuente, String cuerpo, Instant fecha);

    /**
     * Respuesta guardada.
     *
     * @param cuerpo cuerpo JSON
     * @param fecha  hora de la descarga
     */
    record DatoLocal(String cuerpo, Instant fecha) {
    }
}
