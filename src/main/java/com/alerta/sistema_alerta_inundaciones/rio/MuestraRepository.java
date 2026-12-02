package com.alerta.sistema_alerta_inundaciones.rio;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Repositorio Spring Data JPA para consultar y eliminar muestras asociadas a los ríos.
 */
public interface MuestraRepository extends JpaRepository<Muestra, Long> {

    /**
     * Obtiene hasta 500 muestras de un río ordenadas por fecha e ID de forma descendente.
     *
     * @param rioId identificador del río
     * @return lista de las muestras más recientes del río
     */
    List<Muestra> findTop500ByRioIdOrderByFechaDescIdDesc(Long rioId);

    /**
     * Obtiene hasta 1000 muestras de todos los ríos, de la más reciente a la más antigua.
     *
     * @return lista de muestras
     */
    @EntityGraph(attributePaths = "rio")
    List<Muestra> findTop1000ByOrderByFechaDescIdDesc();

    /**
     * Obtiene hasta 1000 muestras registradas por un responsable, de la más reciente a la más antigua.
     *
     * @param responsable identificador del usuario que registró las muestras
     * @return lista de muestras del responsable
     */
    @EntityGraph(attributePaths = "rio")
    List<Muestra> findTop1000ByResponsableOrderByFechaDescIdDesc(String responsable);

    /**
     * Busca una muestra por su ID verificando que pertenezca al río indicado.
     *
     * @param id    identificador de la muestra
     * @param rioId identificador del río
     * @return la muestra si existe en ese río
     */
    Optional<Muestra> findByIdAndRioId(Long id, Long rioId);

    /**
     * Elimina todas las muestras pertenecientes a un río.
     *
     * @param rioId identificador del río
     */
    void deleteByRioId(Long rioId);
}
