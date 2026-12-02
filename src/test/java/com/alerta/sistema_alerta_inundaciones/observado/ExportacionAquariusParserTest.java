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

    @Test
    void leeElFormatoRealDelPortalEnInglesYConvierteAMetrosCubicos() {
        String csv = "#Bulk Export - Points as recorded,\n,CHI\n,Chico\n,Discharge.CHI_Q\n"
                + "Timestamp (UTC-05:00),Value (ft^3/s)\n"
                + "2026-12-02 00:00:00,2226.857648473289\n"
                + "2026-12-02 00:15:00,1000\n";

        List<CaudalObservadoDTO.PuntoCaudal> serie = ExportacionAquariusParser.parsear(csv, ZoneOffset.UTC);

        assertEquals(2, serie.size());
        assertEquals(Instant.parse("2026-12-02T05:00:00Z"), serie.get(0).fecha());
        assertEquals(63.06, serie.get(0).caudal(), 0.01);
        assertEquals(28.32, serie.get(1).caudal(), 0.01);
    }

    @Test
    void leeElFormatoRealDelPortalEnEspanol() {
        String csv = "#Masivo Exportar - Puntos tal como se registraron;\n;CHI\n;Chico\n;Discharge.CHI_Q\n"
                + "Sello de tiempo (UTC-05:00);Valor (ft^3/s)\n"
                + "2026-11-30 00:00:00;604,1536318295833\n";

        List<CaudalObservadoDTO.PuntoCaudal> serie = ExportacionAquariusParser.parsear(csv, ZoneOffset.UTC);

        assertEquals(1, serie.size());
        assertEquals(Instant.parse("2026-11-30T05:00:00Z"), serie.get(0).fecha());
        assertEquals(17.11, serie.get(0).caudal(), 0.01);
    }
}
