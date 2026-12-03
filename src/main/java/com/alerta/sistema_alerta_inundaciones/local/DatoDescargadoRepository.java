package com.alerta.sistema_alerta_inundaciones.local;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Acceso a las respuestas de APIs externas guardadas en la base local.
 */
public interface DatoDescargadoRepository extends JpaRepository<DatoDescargado, String> {

    /**
     * Inserta o reemplaza una respuesta en una sola sentencia, para que dos hilos
     * que guardan la misma clave a la vez no choquen con la clave primaria.
     *
     * @param clave  identificador de la consulta
     * @param fuente API de origen
     * @param cuerpo cuerpo JSON
     * @param fecha  hora de la descarga
     */
    @Modifying
    @Transactional
    @Query(value = "INSERT INTO datos_descargados (clave, fuente, cuerpo, fecha_descarga) "
            + "VALUES (:clave, :fuente, :cuerpo, :fecha) "
            + "ON CONFLICT (clave) DO UPDATE SET fuente = EXCLUDED.fuente, cuerpo = EXCLUDED.cuerpo, "
            + "fecha_descarga = EXCLUDED.fecha_descarga "
            + "WHERE datos_descargados.fecha_descarga <= EXCLUDED.fecha_descarga", nativeQuery = true)
    void guardar(@Param("clave") String clave, @Param("fuente") String fuente,
                 @Param("cuerpo") String cuerpo, @Param("fecha") Instant fecha);
}
