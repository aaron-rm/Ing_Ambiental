package com.alerta.sistema_alerta_inundaciones.observado;

import com.alerta.sistema_alerta_inundaciones.rio.GeometriaTramoClient;
import com.alerta.sistema_alerta_inundaciones.rio.Rio;
import com.alerta.sistema_alerta_inundaciones.rio.RioRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Guarda en la base de datos un río por cada estación de caudal del Canal de
 * Panamá, para que aparezcan en el mapa con el caudal simulado de GEOGloWS y el
 * medido de AQUARIUS.
 *
 * El tramo de GEOGloWS de cada estación viene fijo en
 * {@code catalogo/estaciones-caudal.json} ({@code reachIds}): se eligió el tramo
 * con mayor área de drenaje a menos de 1,5 km de la estación, porque el tramo
 * "más cercano" suele ser un afluente pequeño. Así el registro no depende de la
 * API de GEOGloWS al arrancar.
 *
 * Es idempotente: si el río ya existe (mismo tramo o creado antes para la
 * estación), lo actualiza en lugar de duplicarlo. Se apaga con
 * {@code caudal.aquarius.registrar-rios=false}.
 */
@Component
public class RegistradorRiosEstaciones implements ApplicationRunner {

    /** Marca en {@code creado_por} de los ríos creados por este registrador. */
    static final String CREADOR = "estaciones-canal";

    private static final Logger log = LoggerFactory.getLogger(RegistradorRiosEstaciones.class);
    private static final double RADIO_EXISTENTE_KM = 1.0;

    private final CatalogoEstacionesCaudal catalogo;
    private final RioRepository rioRepository;
    private final GeometriaTramoClient geometriaTramoClient;
    private final boolean habilitado;

    /**
     * Crea el registrador.
     *
     * @param catalogo             estaciones de caudal
     * @param rioRepository        repositorio de ríos
     * @param geometriaTramoClient cliente para descargar la geometría del tramo (opcional)
     * @param habilitado           si es {@code false} no se registra nada
     */
    public RegistradorRiosEstaciones(CatalogoEstacionesCaudal catalogo, RioRepository rioRepository,
                                     GeometriaTramoClient geometriaTramoClient,
                                     @Value("${caudal.aquarius.registrar-rios:true}") boolean habilitado) {
        this.catalogo = catalogo;
        this.rioRepository = rioRepository;
        this.geometriaTramoClient = geometriaTramoClient;
        this.habilitado = habilitado;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!habilitado || catalogo.estaciones().isEmpty()) {
            return;
        }
        // En segundo plano: descargar las geometrías puede tardar y no debe frenar el arranque.
        Thread hilo = new Thread(() -> {
            try {
                registrar();
            } catch (Exception e) {
                log.warn("No se pudieron registrar los ríos de las estaciones de caudal: {}", e.getMessage());
            }
        }, "registrador-rios-estaciones");
        hilo.setDaemon(true);
        hilo.start();
    }

    /**
     * Crea o actualiza en la base de datos el río de cada estación.
     *
     * @return cantidad de ríos creados o actualizados
     */
    int registrar() {
        int cambios = 0;
        for (EstacionCaudal e : catalogo.estaciones()) {
            Long reachId = e.reachIds() == null || e.reachIds().isEmpty() ? null : e.reachIds().get(0);
            if (!e.tieneCoordenadas() || reachId == null) {
                continue;
            }
            try {
                if (registrarEstacion(e, reachId)) {
                    cambios++;
                }
            } catch (Exception ex) {
                log.warn("No se pudo registrar el río de la estación {}: {}", e.identificador(), ex.getMessage());
            }
        }
        log.info("Ríos de estaciones de caudal del Canal: {} creados o actualizados, {} estaciones en el catálogo.",
                cambios, catalogo.estaciones().size());
        return cambios;
    }

    // Devuelve true si creó o modificó el río.
    private boolean registrarEstacion(EstacionCaudal e, Long reachId) {
        String nombre = nombreRio(e);
        Optional<Rio> mismoTramo = rioRepository.findFirstByGeoglowsId(reachId);
        if (mismoTramo.isPresent()) {
            boolean renombrado = repararNombre(mismoTramo.get(), e, nombre);
            return completarGeometria(mismoTramo.get()) || renombrado;
        }
        Optional<Rio> anterior = rioRepository.findAll().stream()
                .filter(r -> r.getLatitud() != null && r.getLongitud() != null)
                .filter(r -> CatalogoEstacionesCaudal.distanciaKm(r.getLatitud(), r.getLongitud(),
                        e.latitud(), e.longitud()) <= RADIO_EXISTENTE_KM)
                .filter(r -> CREADOR.equals(r.getCreadoPor()) || r.getCreadoPor() == null
                        && Objects.equals(r.getNombre(), nombre))
                .findFirst();

        Rio rio = anterior.orElseGet(() -> new Rio(nombre, reachId, e.latitud(), e.longitud()));
        boolean cambioTramo = !reachId.equals(rio.getGeoglowsId());
        rio.setGeoglowsId(reachId);
        rio.setLatitud(e.latitud());
        rio.setLongitud(e.longitud());
        rio.setCreadoPor(CREADOR);
        if (cambioTramo) {
            rio.setGeometria(null);
        }
        if (rio.getGeometria() == null) {
            buscarGeometria(reachId).ifPresent(rio::setGeometria);
        }
        rioRepository.save(rio);
        log.info("Río {} para la estación {} (tramo {}).", anterior.isPresent() ? "actualizado" : "creado",
                e.identificador(), reachId);
        return true;
    }

    /**
     * Corrige el nombre de un río de estación si quedó dañado (con "?" o "\uFFFD", por ejemplo tras
     * restaurar un respaldo por una tubería que no usa UTF-8) o si es el nombre automático anterior,
     * sin tildes. Un nombre cambiado a mano y sano se respeta.
     */
    boolean repararNombre(Rio rio, EstacionCaudal e, String nombre) {
        String actual = rio.getNombre();
        if (actual == null || actual.equals(nombre)) {
            return false;
        }
        String sub = e.subcuenca();
        String automaticoAnterior = sub == null ? e.nombre() : e.nombre() + " (" + sub + ")";
        if (!tieneCaracteresDanados(actual) && !actual.equals(automaticoAnterior)) {
            return false;
        }
        log.info("Nombre del río {} corregido: \"{}\" -> \"{}\".", rio.getId(), actual, nombre);
        rio.setNombre(nombre);
        rioRepository.save(rio);
        return true;
    }

    /**
     * @param texto texto a revisar
     * @return true si tiene "?" o el carácter de reemplazo, señal de una codificación rota
     */
    static boolean tieneCaracteresDanados(String texto) {
        return texto != null && (texto.indexOf('?') >= 0 || texto.indexOf('\uFFFD') >= 0);
    }

    private boolean completarGeometria(Rio rio) {
        if (rio.getGeometria() != null) {
            return false;
        }
        Optional<String> geometria = buscarGeometria(rio.getGeoglowsId());
        geometria.ifPresent(g -> {
            rio.setGeometria(g);
            rioRepository.save(rio);
        });
        return geometria.isPresent();
    }

    private Optional<String> buscarGeometria(Long reachId) {
        if (geometriaTramoClient == null) {
            return Optional.empty();
        }
        try {
            return geometriaTramoClient.buscar(reachId);
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    /**
     * Nombre visible del río: estación y subcuenca, p. ej. "Chico (Chagres)".
     *
     * @param e estación
     * @return nombre de hasta 100 caracteres
     */
    static String nombreRio(EstacionCaudal e) {
        String sub = conTildes(e.subcuenca());
        String nombre = sub == null ? e.nombre() : e.nombre() + " (" + sub + ")";
        return nombre.length() > 100 ? nombre.substring(0, 100) : nombre;
    }

    // El portal del Canal escribe las subcuencas sin tildes; para mostrarlas se usan las correctas.
    private static final java.util.Map<String, String> TILDES = java.util.Map.of(
            "Ciri Grande", "Cirí Grande",
            "Pequeni", "Pequení",
            "Boqueron", "Boquerón",
            "Gatun", "Gatún",
            "Gatun Sur", "Gatún Sur",
            "Gatun Local", "Gatún Local");

    static String conTildes(String subcuenca) {
        return subcuenca == null ? null : TILDES.getOrDefault(subcuenca, subcuenca);
    }

    /** @return estaciones del catálogo (para pruebas) */
    List<EstacionCaudal> estaciones() {
        return catalogo.estaciones();
    }
}
