package com.alerta.sistema_alerta_inundaciones.observado;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Interpreta el CSV que genera la exportación de AQUARIUS WebPortal.
 *
 * El formato exacto de este portal no está confirmado, así que el lector es
 * tolerante: ignora líneas de comentario ({@code #}) y encabezados, busca la
 * columna de fecha y la de valor por su nombre y, si no las encuentra, usa la
 * primera columna con fecha y la primera numérica que le sigue. La zona horaria
 * se toma del encabezado (por ejemplo {@code Timestamp (UTC-05:00)}); si no
 * aparece, se asume la zona indicada.
 */
public final class ExportacionAquariusParser {

    private static final Pattern OFFSET = Pattern.compile("UTC\\s*([+-]\\d{1,2}(?::?\\d{2})?)");
    private static final List<DateTimeFormatter> FORMATOS_LOCALES = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss", Locale.ROOT),
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm", Locale.ROOT)
    );

    private ExportacionAquariusParser() {
    }

    /**
     * Convierte el texto CSV en una serie de caudal ordenada por fecha.
     *
     * @param csv          contenido devuelto por la exportación
     * @param zonaPorDefecto desfase que se usa si el encabezado no indica uno
     * @return puntos válidos (sin valores negativos ni vacíos), ordenados por fecha
     */
    public static List<CaudalObservadoDTO.PuntoCaudal> parsear(String csv, ZoneOffset zonaPorDefecto) {
        List<CaudalObservadoDTO.PuntoCaudal> puntos = new ArrayList<>();
        if (csv == null || csv.isBlank()) {
            return puntos;
        }
        int columnaFecha = -1;
        int columnaValor = -1;
        ZoneOffset zona = zonaPorDefecto;

        for (String lineaCruda : csv.split("\\r?\\n")) {
            String linea = lineaCruda.strip();
            if (linea.isEmpty()) {
                continue;
            }
            if (linea.startsWith("#")) {
                zona = buscarOffset(linea, zona);
                continue;
            }
            String[] cols = dividir(linea);
            int idxFecha = columnaFecha >= 0 ? columnaFecha : primeraColumnaConFecha(cols, zona);

            if (idxFecha < 0 || idxFecha >= cols.length || parsearFecha(cols[idxFecha], zona) == null) {
                // Es un encabezado: se intenta reconocer las columnas por su nombre.
                int[] encontradas = reconocerEncabezado(cols);
                if (encontradas[0] >= 0) {
                    columnaFecha = encontradas[0];
                    zona = buscarOffset(cols[encontradas[0]], zona);
                }
                if (encontradas[1] >= 0) {
                    columnaValor = encontradas[1];
                }
                continue;
            }

            Instant fecha = parsearFecha(cols[idxFecha], zona);
            Double valor = null;
            if (columnaValor >= 0 && columnaValor < cols.length) {
                valor = numero(cols[columnaValor]);
            } else {
                for (int i = idxFecha + 1; i < cols.length && valor == null; i++) {
                    if (parsearFecha(cols[i], zona) == null) {
                        valor = numero(cols[i]);
                    }
                }
            }
            if (fecha != null && valor != null && valor >= 0 && !valor.isNaN() && !valor.isInfinite()) {
                puntos.add(new CaudalObservadoDTO.PuntoCaudal(fecha, valor));
            }
        }
        puntos.sort(Comparator.comparing(CaudalObservadoDTO.PuntoCaudal::fecha));
        return puntos;
    }

    // Devuelve {columnaFecha, columnaValor} según los nombres del encabezado, o -1 si no se reconocen.
    private static int[] reconocerEncabezado(String[] cols) {
        int fecha = -1;
        int valor = -1;
        for (int i = 0; i < cols.length; i++) {
            String c = cols[i].toLowerCase(Locale.ROOT);
            if (fecha < 0 && (c.contains("iso 8601") || c.contains("timestamp") || c.contains("fecha")
                    || c.contains("date") || c.contains("time"))) {
                fecha = i;
            } else if (valor < 0 && (c.startsWith("value") || c.startsWith("valor") || c.contains("average")
                    || c.contains("promedio") || c.contains("discharge") || c.contains("caudal"))) {
                valor = i;
            }
        }
        return new int[]{fecha, valor};
    }

    private static int primeraColumnaConFecha(String[] cols, ZoneOffset zona) {
        for (int i = 0; i < cols.length; i++) {
            if (parsearFecha(cols[i], zona) != null) {
                return i;
            }
        }
        return -1;
    }

    // Extrae un desfase "UTC-05:00" del texto; si no hay, conserva el actual.
    static ZoneOffset buscarOffset(String texto, ZoneOffset actual) {
        Matcher m = OFFSET.matcher(texto);
        if (!m.find()) {
            return actual;
        }
        String o = m.group(1);
        try {
            if (!o.contains(":") && o.length() > 3) {
                o = o.substring(0, o.length() - 2) + ":" + o.substring(o.length() - 2);
            }
            return ZoneOffset.of(o.length() == 2 ? o.charAt(0) + "0" + o.charAt(1) : o);
        } catch (Exception e) {
            return actual;
        }
    }

    // Interpreta una fecha con o sin desfase; devuelve null si no es una fecha.
    static Instant parsearFecha(String texto, ZoneOffset zona) {
        String t = texto.strip();
        if (t.length() < 10 || !Character.isDigit(t.charAt(0))) {
            return null;
        }
        try {
            return Instant.parse(t);
        } catch (Exception ignored) {
            // sigue con otros formatos
        }
        try {
            return OffsetDateTime.parse(t).toInstant();
        } catch (Exception ignored) {
            // sigue con otros formatos
        }
        for (DateTimeFormatter f : FORMATOS_LOCALES) {
            try {
                return LocalDateTime.parse(t, f).toInstant(zona);
            } catch (Exception ignored) {
                // prueba el siguiente formato
            }
        }
        return null;
    }

    private static Double numero(String texto) {
        String t = texto.strip();
        if (t.isEmpty()) {
            return null;
        }
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // Separa por comas respetando comillas dobles simples.
    private static String[] dividir(String linea) {
        List<String> partes = new ArrayList<>();
        StringBuilder actual = new StringBuilder();
        boolean comillas = false;
        for (char c : linea.toCharArray()) {
            if (c == '"') {
                comillas = !comillas;
            } else if (c == ',' && !comillas) {
                partes.add(actual.toString());
                actual.setLength(0);
            } else {
                actual.append(c);
            }
        }
        partes.add(actual.toString());
        return partes.toArray(new String[0]);
    }
}
