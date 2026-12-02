package com.alerta.sistema_alerta_inundaciones.observado;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Descarga periódicamente el caudal medido de todas las estaciones del catálogo
 * y guarda las mediciones nuevas en la base de datos ({@code mediciones_caudal}),
 * aunque nadie abra el panel del río.
 */
@Component
public class SincronizadorCaudalObservado {

    private static final Logger log = LoggerFactory.getLogger(SincronizadorCaudalObservado.class);
    private static final long PAUSA_MS = 1000L;

    private final CatalogoEstacionesCaudal catalogo;
    private final AquariusCliente cliente;
    private final boolean habilitado;

    /**
     * Crea el sincronizador.
     *
     * @param catalogo   estaciones de caudal
     * @param cliente    cliente del portal AQUARIUS
     * @param habilitado si es {@code false} no se sincroniza
     */
    public SincronizadorCaudalObservado(CatalogoEstacionesCaudal catalogo, AquariusCliente cliente,
                                        @Value("${caudal.aquarius.sincronizar:true}") boolean habilitado) {
        this.catalogo = catalogo;
        this.cliente = cliente;
        this.habilitado = habilitado;
    }

    /** Sincroniza todas las estaciones; por defecto cada 15 minutos, empezando 30 s después de arrancar. */
    @Scheduled(
            fixedDelayString = "${caudal.aquarius.sincronizar-intervalo-ms:900000}",
            initialDelayString = "${caudal.aquarius.sincronizar-retraso-inicial-ms:30000}"
    )
    public void sincronizar() {
        if (!habilitado) {
            return;
        }
        int ok = 0;
        for (EstacionCaudal e : catalogo.estaciones()) {
            try {
                if (cliente.sincronizar(e).disponible()) {
                    ok++;
                }
                Thread.sleep(PAUSA_MS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ex) {
                log.warn("Fallo al sincronizar la estación {}: {}", e.identificador(), ex.getMessage());
            }
        }
        log.info("Caudal medido sincronizado: {} de {} estaciones con datos.", ok, catalogo.estaciones().size());
    }
}
