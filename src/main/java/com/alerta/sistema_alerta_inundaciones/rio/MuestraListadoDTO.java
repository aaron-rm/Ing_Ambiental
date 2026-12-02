package com.alerta.sistema_alerta_inundaciones.rio;

/**
 * DTO de una muestra con los datos del río al que pertenece, para listados de varios ríos.
 *
 * @param id          identificador de la muestra
 * @param rioId       identificador del río
 * @param rioNombre   nombre del río
 * @param fecha       fecha y hora de la muestra en formato ISO-8601
 * @param parametro   nombre del parámetro medido
 * @param valor       valor numérico de la medición
 * @param unidad      unidad de medida
 * @param nota        observación opcional
 * @param responsable nombre público del responsable (sin dominio de correo)
 */
public record MuestraListadoDTO(
        Long id,
        Long rioId,
        String rioNombre,
        String fecha,
        String parametro,
        double valor,
        String unidad,
        String nota,
        String responsable
) {

    /**
     * Convierte una entidad {@link Muestra} en su DTO de listado.
     *
     * @param muestra entidad de muestra (con su río accesible)
     * @return representación {@link MuestraListadoDTO}
     */
    public static MuestraListadoDTO desde(Muestra muestra) {
        MuestraDTO base = MuestraDTO.desde(muestra);
        return new MuestraListadoDTO(
                base.id(),
                muestra.getRio().getId(),
                muestra.getRio().getNombre(),
                base.fecha(),
                base.parametro(),
                base.valor(),
                base.unidad(),
                base.nota(),
                base.responsable()
        );
    }
}
