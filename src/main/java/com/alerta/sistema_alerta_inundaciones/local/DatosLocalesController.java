package com.alerta.sistema_alerta_inundaciones.local;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Estado de la descarga local de pronósticos (público, solo lectura).
 */
@RestController
public class DatosLocalesController {

    private final DescargaDatosRios descarga;

    /**
     * Crea el controlador.
     *
     * @param descarga descarga programada de datos de los ríos
     */
    public DatosLocalesController(DescargaDatosRios descarga) {
        this.descarga = descarga;
    }

    /** @return resumen de la última descarga a la base local */
    @GetMapping("/api/rios/datos-locales")
    public DescargaDatosRios.EstadoDescarga estado() {
        return descarga.estado();
    }
}
