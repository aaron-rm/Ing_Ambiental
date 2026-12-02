package com.alerta.sistema_alerta_inundaciones.observado;

import com.alerta.sistema_alerta_inundaciones.rio.CrearRioRequest;
import com.alerta.sistema_alerta_inundaciones.rio.Rio;
import com.alerta.sistema_alerta_inundaciones.rio.RioRepository;
import com.alerta.sistema_alerta_inundaciones.rio.RioService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Registra como ríos de la app los puntos de las estaciones de caudal del Canal
 * de Panamá, para que aparezcan en el mapa con el caudal simulado de GEOGloWS y
 * el medido de AQUARIUS.
 *
 * Corre en segundo plano al arrancar. Para cada estación con coordenadas, si no
 * hay ya un río a menos de {@value #RADIO_EXISTENTE_KM} km, se crea igual que
 * cuando un usuario agrega un río: se busca el tramo de GEOGloWS más cercano y
 * su geometría. Se puede apagar con {@code caudal.aquarius.registrar-rios=false}.
 */
@Component
public class RegistradorRiosEstaciones implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RegistradorRiosEstaciones.class);
    private static final double RADIO_EXISTENTE_KM = 1.0;
    private static final long PAUSA_MS = 2000L;

    private final CatalogoEstacionesCaudal catalogo;
    private final RioRepository rioRepository;
    private final RioService rioService;
    private final boolean habilitado;

    /**
     * Crea el registrador.
     *
     * @param catalogo      estaciones de caudal
     * @param rioRepository repositorio de ríos
     * @param rioService    servicio que crea ríos buscando el tramo de GEOGloWS
     * @param habilitado    si es {@code false} no se registra nada
     */
    public RegistradorRiosEstaciones(CatalogoEstacionesCaudal catalogo, RioRepository rioRepository,
                                     RioService rioService,
                                     @Value("${caudal.aquarius.registrar-rios:true}") boolean habilitado) {
        this.catalogo = catalogo;
        this.rioRepository = rioRepository;
        this.rioService = rioService;
        this.habilitado = habilitado;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!habilitado || catalogo.estaciones().isEmpty()) {
            return;
        }
        Thread hilo = new Thread(this::registrar, "registrador-rios-estaciones");
        hilo.setDaemon(true);
        hilo.start();
    }

    /** Crea los ríos que faltan; se expone para pruebas. */
    void registrar() {
        int creados = 0;
        boolean primera = true;
        for (EstacionCaudal e : catalogo.estaciones()) {
            if (!e.tieneCoordenadas() || existeRioCerca(e)) {
                continue;
            }
            try {
                if (!primera) {
                    Thread.sleep(PAUSA_MS);
                }
                primera = false;
                rioService.crearRio(new CrearRioRequest(nombreRio(e), e.latitud(), e.longitud()), null);
                creados++;
                log.info("Río registrado para la estación {} ({}).", e.identificador(), e.nombre());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ex) {
                log.warn("No se pudo registrar el río de la estación {}: {}", e.identificador(), ex.getMessage());
            }
        }
        if (creados > 0) {
            log.info("Ríos registrados a partir de estaciones de caudal: {}.", creados);
        }
    }

    /**
     * Nombre visible del río: estación y subcuenca, p. ej. "Chico (Chagres)".
     *
     * @param e estación
     * @return nombre de hasta 100 caracteres
     */
    static String nombreRio(EstacionCaudal e) {
        String sub = e.subcuenca();
        String nombre = sub == null ? e.nombre() : e.nombre() + " (" + sub + ")";
        return nombre.length() > 100 ? nombre.substring(0, 100) : nombre;
    }

    private boolean existeRioCerca(EstacionCaudal e) {
        List<Rio> rios = rioRepository.findAll();
        return rios.stream().anyMatch(r -> r.getLatitud() != null && r.getLongitud() != null
                && CatalogoEstacionesCaudal.distanciaKm(r.getLatitud(), r.getLongitud(), e.latitud(), e.longitud())
                <= RADIO_EXISTENTE_KM);
    }
}
