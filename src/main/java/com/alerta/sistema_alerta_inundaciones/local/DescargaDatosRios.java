package com.alerta.sistema_alerta_inundaciones.local;

import com.alerta.sistema_alerta_inundaciones.GEOGLOWS.ClienteApiGeoglows;
import com.alerta.sistema_alerta_inundaciones.clima.OpenMeteoCliente;
import com.alerta.sistema_alerta_inundaciones.rio.Rio;
import com.alerta.sistema_alerta_inundaciones.rio.RioRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Descarga periódicamente a la base de datos de esta PC el pronóstico de caudal
 * (GEOGloWS) y de lluvia (Open-Meteo) de todos los ríos, para que la ficha de
 * cada río se arme al instante desde la copia local.
 *
 * <p>Para respetar los límites de GEOGloWS se consulta un tramo a la vez (el
 * cliente ya limita a una petición simultánea con una pausa mínima entre ellas),
 * se espera una pausa extra entre ríos y solo se vuelve a pedir un pronóstico si
 * la copia guardada tiene más de {@code datos-locales.renovar-geoglows-horas}
 * (GEOGloWS publica un pronóstico nuevo al día). Los periodos de retorno se
 * renuevan cada 7 días.</p>
 */
@Component
public class DescargaDatosRios {

    private static final Logger log = LoggerFactory.getLogger(DescargaDatosRios.class);

    private final RioRepository rioRepository;
    private final ClienteApiGeoglows geoglows;
    private final OpenMeteoCliente openMeteo;
    private final boolean habilitada;
    private final Duration renovarGeoglows;
    private final Duration renovarLluvia;
    private final long pausaMs;
    private final AtomicBoolean enCurso = new AtomicBoolean(false);

    private volatile EstadoDescarga ultimo = EstadoDescarga.vacio();

    /**
     * Crea la descarga programada.
     *
     * @param rioRepository        ríos registrados
     * @param geoglows             cliente de GEOGloWS
     * @param openMeteo            cliente de Open-Meteo
     * @param habilitada           si es {@code false} no se descarga nada
     * @param renovarGeoglowsHoras antigüedad a partir de la cual se renueva un pronóstico de caudal
     * @param renovarLluviaMinutos antigüedad a partir de la cual se renueva la lluvia
     * @param pausaMs              pausa entre ríos cuando hubo consulta a GEOGloWS
     */
    public DescargaDatosRios(RioRepository rioRepository,
                             ClienteApiGeoglows geoglows,
                             OpenMeteoCliente openMeteo,
                             @Value("${datos-locales.habilitado:true}") boolean habilitada,
                             @Value("${datos-locales.renovar-geoglows-horas:3}") long renovarGeoglowsHoras,
                             @Value("${datos-locales.renovar-lluvia-minutos:50}") long renovarLluviaMinutos,
                             @Value("${datos-locales.pausa-ms:2000}") long pausaMs) {
        this.rioRepository = rioRepository;
        this.geoglows = geoglows;
        this.openMeteo = openMeteo;
        this.habilitada = habilitada;
        this.renovarGeoglows = Duration.ofHours(Math.max(1, renovarGeoglowsHoras));
        this.renovarLluvia = Duration.ofMinutes(Math.max(5, renovarLluviaMinutos));
        this.pausaMs = Math.max(0, pausaMs);
    }

    /** Descarga todos los ríos: poco después de arrancar y luego cada hora (configurable). */
    @Scheduled(
            initialDelayString = "${datos-locales.retraso-inicial-ms:5000}",
            fixedDelayString = "${datos-locales.intervalo-ms:3600000}")
    public void programada() {
        if (habilitada) {
            descargarTodo();
        }
    }

    /**
     * Recorre todos los ríos con tramo de GEOGloWS y renueva su copia local.
     *
     * @return resumen de la descarga, o el último si ya había una en curso
     */
    public EstadoDescarga descargarTodo() {
        if (!enCurso.compareAndSet(false, true)) {
            return ultimo;
        }
        Instant inicio = Instant.now();
        int ok = 0;
        int fallidos = 0;
        int lluviaOk = 0;
        long consultasAntes = geoglows.consultasEnVivo();
        try {
            List<Rio> rios = rioRepository.findAll();
            Set<Long> tramos = new LinkedHashSet<>();
            int total = (int) rios.stream().filter(r -> r.getGeoglowsId() != null).count();
            ultimo = new EstadoDescarga(true, inicio, null, total, 0, 0, 0, 0, null);
            log.info("Descarga local: renovando {} ríos (GEOGloWS y Open-Meteo).", total);
            for (Rio rio : rios) {
                Long reachId = rio.getGeoglowsId();
                if (reachId == null || !tramos.add(reachId)) {
                    continue;
                }
                long antes = geoglows.consultasEnVivo();
                try {
                    geoglows.descargarTramo(reachId, renovarGeoglows);
                    Instant fecha = geoglows.fechaDescargaPronostico(reachId).orElse(null);
                    if (fecha != null && fecha.plus(renovarGeoglows).isAfter(Instant.now())) {
                        ok++;
                    } else {
                        fallidos++;
                        log.warn("Descarga local: GEOGloWS no renovó el tramo {} ({}); se conserva la copia anterior.",
                                reachId, rio.getNombre());
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return ultimo;
                } catch (Exception e) {
                    fallidos++;
                    log.warn("Descarga local: falló GEOGloWS para {} ({}): {}", rio.getNombre(), reachId,
                            e.getMessage());
                }
                if (coordenadasValidas(rio)) {
                    try {
                        if (openMeteo.descargar(rio.getLatitud(), rio.getLongitud(), renovarLluvia).disponible()) {
                            lluviaOk++;
                        }
                    } catch (RuntimeException e) {
                        log.warn("Descarga local: falló Open-Meteo para {}: {}", rio.getNombre(), e.getMessage());
                    }
                }
                ultimo = new EstadoDescarga(true, inicio, null, total, ok, fallidos, lluviaOk,
                        geoglows.consultasEnVivo() - consultasAntes, null);
                if (geoglows.consultasEnVivo() > antes && pausaMs > 0) {
                    Thread.sleep(pausaMs);
                }
            }
            Instant fin = Instant.now();
            ultimo = new EstadoDescarga(false, inicio, fin, total, ok, fallidos, lluviaOk,
                    geoglows.consultasEnVivo() - consultasAntes, fin);
            log.info("Descarga local terminada en {} s: caudal {}/{} ríos ({} con fallo), lluvia {}/{}, "
                            + "{} consultas a GEOGloWS.",
                    Duration.between(inicio, fin).toSeconds(), ok, total, fallidos, lluviaOk, total,
                    geoglows.consultasEnVivo() - consultasAntes);
            return ultimo;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ultimo;
        } catch (RuntimeException e) {
            log.warn("Descarga local interrumpida: {}", e.getMessage());
            ultimo = new EstadoDescarga(false, inicio, Instant.now(), ultimo.rios(), ok, fallidos, lluviaOk,
                    geoglows.consultasEnVivo() - consultasAntes, ultimo.ultimaCompleta());
            return ultimo;
        } finally {
            enCurso.set(false);
        }
    }

    /** @return estado de la última descarga (o de la que está en curso) */
    public EstadoDescarga estado() {
        return ultimo;
    }

    private static boolean coordenadasValidas(Rio rio) {
        Double lat = rio.getLatitud();
        Double lon = rio.getLongitud();
        return lat != null && lon != null && Double.isFinite(lat) && Double.isFinite(lon)
                && !(lat == 0.0 && lon == 0.0);
    }

    /**
     * Resumen de una descarga.
     *
     * @param enCurso           si todavía está descargando
     * @param inicio            hora de inicio
     * @param fin               hora de fin, o {@code null} si sigue en curso
     * @param rios              ríos con tramo de GEOGloWS
     * @param caudalOk          ríos con pronóstico de caudal vigente en la copia local
     * @param caudalFallidos    ríos cuyo pronóstico no se pudo renovar
     * @param lluviaOk          ríos con lluvia disponible
     * @param consultasGeoglows peticiones HTTP hechas a GEOGloWS en esta descarga
     * @param ultimaCompleta    hora de la última descarga terminada
     */
    public record EstadoDescarga(boolean enCurso, Instant inicio, Instant fin, int rios, int caudalOk,
                                 int caudalFallidos, int lluviaOk, long consultasGeoglows,
                                 Instant ultimaCompleta) {
        static EstadoDescarga vacio() {
            return new EstadoDescarga(false, null, null, 0, 0, 0, 0, 0, null);
        }
    }
}
