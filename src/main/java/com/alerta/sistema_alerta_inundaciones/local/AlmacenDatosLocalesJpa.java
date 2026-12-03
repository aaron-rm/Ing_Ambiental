package com.alerta.sistema_alerta_inundaciones.local;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Optional;

/**
 * Guarda la copia local en PostgreSQL. Un fallo de la base solo se registra en
 * el log: la consulta sigue en vivo contra la API.
 */
@Component
public class AlmacenDatosLocalesJpa implements AlmacenDatosLocales {

    private static final Logger log = LoggerFactory.getLogger(AlmacenDatosLocalesJpa.class);

    private final DatoDescargadoRepository repositorio;

    /**
     * Crea el almacén.
     *
     * @param repositorio repositorio de la tabla {@code datos_descargados}
     */
    public AlmacenDatosLocalesJpa(DatoDescargadoRepository repositorio) {
        this.repositorio = repositorio;
    }

    @Override
    public Optional<DatoLocal> leer(String clave) {
        try {
            return repositorio.findById(clave)
                    .map(d -> new DatoLocal(d.getCuerpo(), d.getFechaDescarga()));
        } catch (RuntimeException e) {
            log.warn("No se pudo leer la copia local de {}: {}", clave, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void guardar(String clave, String fuente, String cuerpo, Instant fecha) {
        try {
            DatoDescargado fila = repositorio.findById(clave).orElse(null);
            if (fila == null) {
                repositorio.save(new DatoDescargado(clave, fuente, cuerpo, fecha));
            } else {
                fila.actualizar(fuente, cuerpo, fecha);
                repositorio.save(fila);
            }
        } catch (RuntimeException e) {
            log.warn("No se pudo guardar la copia local de {}: {}", clave, e.getMessage());
        }
    }
}
