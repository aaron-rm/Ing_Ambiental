package com.alerta.sistema_alerta_inundaciones.observado;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Acceso a las mediciones de caudal guardadas.
 */
public interface MedicionCaudalRepository extends JpaRepository<MedicionCaudal, Long> {

    /**
     * Mediciones de una estación desde una fecha, en orden cronológico.
     *
     * @param estacionId identificador de la estación
     * @param desde      instante inicial (inclusive)
     * @return mediciones ordenadas por fecha
     */
    List<MedicionCaudal> findByEstacionIdAndFechaGreaterThanEqualOrderByFechaAsc(String estacionId, Instant desde);

    /**
     * Fechas ya guardadas de una estación desde un instante, para no duplicar.
     *
     * @param estacionId identificador de la estación
     * @param desde      instante inicial (inclusive)
     * @return fechas existentes
     */
    @Query("select m.fecha from MedicionCaudal m where m.estacionId = :estacionId and m.fecha >= :desde")
    List<Instant> fechasDesde(@Param("estacionId") String estacionId, @Param("desde") Instant desde);

    /**
     * Número de mediciones guardadas de una estación.
     *
     * @param estacionId identificador de la estación
     * @return cantidad de filas
     */
    long countByEstacionId(String estacionId);
}
