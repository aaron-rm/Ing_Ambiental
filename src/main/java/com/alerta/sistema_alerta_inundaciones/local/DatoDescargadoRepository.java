package com.alerta.sistema_alerta_inundaciones.local;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Acceso a las respuestas de APIs externas guardadas en la base local.
 */
public interface DatoDescargadoRepository extends JpaRepository<DatoDescargado, String> {
}
