package com.alerta.sistema_alerta_inundaciones.observado;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Historial de caudal medido guardado en PostgreSQL (tabla {@code mediciones_caudal}).
 */
@Component
public class HistorialCaudalJpa implements HistorialCaudal {

    private final MedicionCaudalRepository repository;

    /**
     * Crea el historial.
     *
     * @param repository repositorio de mediciones
     */
    public HistorialCaudalJpa(MedicionCaudalRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public int guardar(EstacionCaudal estacion, List<CaudalObservadoDTO.PuntoCaudal> serie) {
        if (serie == null || serie.isEmpty()) {
            return 0;
        }
        Instant desde = serie.get(0).fecha();
        Set<Instant> existentes = new HashSet<>(repository.fechasDesde(estacion.identificador(), desde));
        List<MedicionCaudal> nuevas = serie.stream()
                .filter(p -> !existentes.contains(p.fecha()))
                .map(p -> new MedicionCaudal(estacion.identificador(), p.fecha(), p.caudal(), estacion.dataSet()))
                .toList();
        repository.saveAll(nuevas);
        return nuevas.size();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CaudalObservadoDTO.PuntoCaudal> leer(String estacionId, Instant desde) {
        return repository.findByEstacionIdAndFechaGreaterThanEqualOrderByFechaAsc(estacionId, desde).stream()
                .map(m -> new CaudalObservadoDTO.PuntoCaudal(m.getFecha(), m.getCaudalM3s()))
                .toList();
    }
}
