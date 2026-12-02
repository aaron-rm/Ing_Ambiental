package com.alerta.sistema_alerta_inundaciones.observado;

import com.alerta.sistema_alerta_inundaciones.rio.Rio;
import com.alerta.sistema_alerta_inundaciones.rio.RioService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * Expone el caudal medido (real) de la estación más cercana a un río, para
 * mostrarlo junto al caudal simulado por GEOGloWS.
 */
@RestController
public class CaudalObservadoController {

    private final RioService rioService;
    private final ProveedorCaudalObservado proveedor;

    /**
     * Crea el controlador.
     *
     * @param rioService servicio de ríos
     * @param proveedor  fuente de caudal medido
     */
    public CaudalObservadoController(RioService rioService, ProveedorCaudalObservado proveedor) {
        this.rioService = rioService;
        this.proveedor = proveedor;
    }

    /**
     * Devuelve el caudal medido asociado a un río.
     * Endpoint: {@code GET /api/rios/{id}/caudal-observado}. Acceso: público.
     *
     * @param id identificador del río
     * @return caudal medido; con {@code disponible=false} y un motivo si no hay datos
     */
    @GetMapping("/api/rios/{id}/caudal-observado")
    public ResponseEntity<CaudalObservadoDTO> obtener(@PathVariable Long id) {
        Rio rio = rioService.obtenerPorId(id);
        if (rio.getLatitud() == null || rio.getLongitud() == null) {
            return ResponseEntity.ok(CaudalObservadoDTO.noDisponible(null, null,
                    "El río no tiene coordenadas de referencia."));
        }
        return ResponseEntity.ok(proveedor.obtener(rio.getGeoglowsId(), rio.getNombre(), rio.getLatitud(), rio.getLongitud()));
    }

    /**
     * Responde 404 cuando el río no existe.
     *
     * @param e excepción con el motivo
     * @return respuesta 404 con el mensaje
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<String> rioNoEncontrado(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
    }
}
