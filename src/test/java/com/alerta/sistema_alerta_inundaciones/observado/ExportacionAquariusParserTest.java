package com.alerta.sistema_alerta_inundaciones.observado;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExportacionAquariusParserTest {

    @Test
    void usaElDesfaseDelEncabezado() {
        String csv = "Timestamp (UTC-05:00),Value (m^3/s)\n2026-12-01 07:00:00,12.5\n";

        List<CaudalObservadoDTO.PuntoCaudal> serie = ExportacionAquariusParser.parsear(csv, ZoneOffset.UTC);

        assertEquals(1, serie.size());
        assertEquals(Instant.parse("2026-12-01T12:00:00Z"), serie.get(0).fecha());
        assertEquals(12.5, serie.get(0).caudal());
    }

    @Test
    void prefiereLaColumnaIsoYLaDeValor() {
        String csv = "# comentario\n"
                + "ISO 8601 UTC,Timestamp (UTC-05:00),Value,Approval Level\n"
                + "2026-12-01T12:00:00Z,2026-12-01 07:00:00,3.5,Working\n"
                + "2026-12-01T11:00:00Z,2026-12-01 06:00:00,,Working\n"
                + "2026-12-01T10:00:00Z,2026-12-01 05:00:00,2.0,Working\n";

        List<CaudalObservadoDTO.PuntoCaudal> serie = ExportacionAquariusParser.parsear(csv, ZoneOffset.UTC);

        assertEquals(2, serie.size());
        assertEquals(Instant.parse("2026-12-01T10:00:00Z"), serie.get(0).fecha());
        assertEquals(3.5, serie.get(1).caudal());
    }

    @Test
    void sinEncabezadoTomaLaPrimeraColumnaNumerica() {
        String csv = "2026-12-01 07:00,\"8.25\"\n2026-12-01 08:00,-1\nbasura\n";

        List<CaudalObservadoDTO.PuntoCaudal> serie =
                ExportacionAquariusParser.parsear(csv, ZoneOffset.ofHours(-5));

        assertEquals(1, serie.size());
        assertEquals(8.25, serie.get(0).caudal());
    }

    @Test
    void textoVacioDevuelveSerieVacia() {
        assertTrue(ExportacionAquariusParser.parsear("", ZoneOffset.UTC).isEmpty());
        assertTrue(ExportacionAquariusParser.parsear(null, ZoneOffset.UTC).isEmpty());
    }
}
