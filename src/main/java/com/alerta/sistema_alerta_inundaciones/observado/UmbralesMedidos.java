package com.alerta.sistema_alerta_inundaciones.observado;

/**
 * Caudales de periodo de retorno calculados con los máximos anuales medidos en
 * una estación (distribución de Gumbel por el método de momentos).
 *
 * @param q2     caudal de periodo de retorno de 2 años, en m³/s
 * @param q5     caudal de periodo de retorno de 5 años, en m³/s
 * @param q25    caudal de periodo de retorno de 25 años, en m³/s
 * @param anios  cantidad de máximos anuales usados
 * @param periodo años cubiertos, p. ej. {@code 2006-2022}
 * @param serie  conjunto de datos del portal usado, p. ej. {@code Discharge.Qmax_anual@CHI}
 */
public record UmbralesMedidos(double q2, double q5, double q25, int anios, String periodo, String serie) {

    /**
     * Indica si los tres umbrales son positivos y crecientes.
     *
     * @return {@code true} si se pueden usar
     */
    public boolean validos() {
        return q2 > 0 && q5 > q2 && q25 > q5;
    }

    /**
     * Nivel de riesgo de un caudal comparado con estos umbrales.
     *
     * @param caudal caudal en m³/s
     * @return NORMAL, VIGILANCIA, ALERTA o EMERGENCIA
     */
    public String nivel(double caudal) {
        if (caudal >= q25) {
            return "EMERGENCIA";
        }
        if (caudal >= q5) {
            return "ALERTA";
        }
        if (caudal >= q2) {
            return "VIGILANCIA";
        }
        return "NORMAL";
    }
}
