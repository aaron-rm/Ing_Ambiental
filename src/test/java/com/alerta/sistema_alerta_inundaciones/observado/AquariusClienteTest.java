package com.alerta.sistema_alerta_inundaciones.observado;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AquariusClienteTest {

    private static final ZoneOffset PANAMA = ZoneOffset.ofHours(-5);
    private static final String PLANTILLA =
            "/Export/DataSet?DataSet={dataset}&StartTime={inicio}&EndTime={fin}&ExportFormat=csv";
    private static final EstacionCaudal CHICO = new EstacionCaudal(
            "CHI", "Río Chico", null, 9.10, -79.50, "Discharge.Telemetria@CHI", null, List.of(), null);

    private AquariusCliente cliente(RestClient.Builder builder, List<EstacionCaudal> estaciones) {
        return cliente(builder, estaciones, HistorialCaudal.NINGUNO);
    }

    private AquariusCliente cliente(RestClient.Builder builder, List<EstacionCaudal> estaciones,
                                    HistorialCaudal historial) {
        return new AquariusCliente(builder.build(), new CatalogoEstacionesCaudal(estaciones, 15),
                true, "https://aquarius.test", PLANTILLA, 7,
                Duration.ofMinutes(15), Duration.ofHours(24), PANAMA, historial);
    }

    // Historial en memoria para las pruebas.
    private static final class HistorialEnMemoria implements HistorialCaudal {
        final java.util.List<CaudalObservadoDTO.PuntoCaudal> puntos = new java.util.ArrayList<>();

        @Override
        public int guardar(EstacionCaudal estacion, List<CaudalObservadoDTO.PuntoCaudal> serie) {
            puntos.addAll(serie);
            return serie.size();
        }

        @Override
        public List<CaudalObservadoDTO.PuntoCaudal> leer(String estacionId, Instant desde) {
            return List.copyOf(puntos);
        }
    }

    // CSV con el estilo de AQUARIUS: comentarios, encabezado y valores en hora de Panamá.
    private static String csvReciente(double... valores) {
        DateTimeFormatter f = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        LocalDateTime base = LocalDateTime.now(PANAMA).minusHours(valores.length);
        StringBuilder sb = new StringBuilder("# Río Chico\n# Discharge.Telemetria@CHI\n")
                .append("Timestamp (UTC-05:00),Value (m^3/s),Approval Level\n");
        for (int i = 0; i < valores.length; i++) {
            sb.append(base.plusHours(i).format(f)).append(',').append(valores[i]).append(",Working\n");
        }
        return sb.toString();
    }

    @Test
    void obtieneLaSerieDeLaEstacionMasCercana() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        servidor.expect(requestTo(containsString("DataSet=Discharge.Telemetria%40CHI")))
                .andRespond(withSuccess(csvReciente(10.0, 12.5, 30.25), MediaType.TEXT_PLAIN));

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO)).obtener(null, null, 9.12, -79.52);

        assertTrue(datos.disponible());
        assertEquals("CHI", datos.estacionId());
        assertEquals(30.25, datos.caudalActual());
        assertEquals(30.25, datos.caudalMaximo());
        assertEquals(10.0, datos.caudalMinimo());
        assertEquals(3, datos.serie().size());
        assertNotNull(datos.distanciaKm());
        assertNull(datos.advertencia());
        servidor.verify();
    }

    @Test
    void estacionConSoloAforosPideMasDiasYAvisaQueEsUnAforo() {
        EstacionCaudal gatuncillo = new EstacionCaudal(
                "GTC", "Gatuncillo", null, 9.10, -79.50, "Discharge.Field Visits@GTC", null, List.of(), null);
        java.time.LocalDate fin = java.time.LocalDate.now(PANAMA).plusDays(1);
        String inicio = fin.minusDays(121).toString();
        String hace3Semanas = LocalDateTime.now(PANAMA).minusDays(21)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String csv = "#Bulk Export - Points as recorded,\n,GTC\n,Gatuncillo\n,Discharge.Field Visits\n"
                + "Timestamp (UTC-05:00),Value (ft^3/s)\n" + hace3Semanas + ",77.1\n";

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        servidor.expect(requestTo(containsString("StartTime=" + inicio)))
                .andRespond(withSuccess(csv, MediaType.TEXT_PLAIN));

        CaudalObservadoDTO datos = cliente(builder, List.of(gatuncillo)).obtener(null, null, 9.10, -79.50);

        assertTrue(datos.disponible());
        assertEquals(2.18, datos.caudalActual());
        assertTrue(datos.advertencia().startsWith("Aforo manual del "), datos.advertencia());
        servidor.verify();
    }

    @Test
    void sinEstacionCercanaNoConsultaElPortal() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO)).obtener(null, null, 8.0, -80.5);

        assertFalse(datos.disponible());
        assertTrue(datos.advertencia().contains("No hay una estación"));
        servidor.verify();
    }

    @Test
    void laAsociacionPorTramoGanaALaDistancia() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        servidor.expect(requestTo(containsString("aquarius.test")))
                .andRespond(withSuccess(csvReciente(5.0), MediaType.TEXT_PLAIN));
        EstacionCaudal lejana = new EstacionCaudal("LEJ", "Lejana", null, 9.9, -79.0, "Discharge.X@LEJ", null,
                List.of(710039498L), null);

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO, lejana)).obtener(710039498L, null, 9.12, -79.52);

        assertEquals("LEJ", datos.estacionId());
        servidor.verify();
    }

    @Test
    void unErrorHttpUsaLaCacheOFallaSinExcepcion() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        servidor.expect(requestTo(containsString("aquarius.test")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO)).obtener(null, null, 9.12, -79.52);

        assertFalse(datos.disponible());
        assertEquals("CHI", datos.estacionId());
        assertTrue(datos.advertencia().contains("no respondió"));
    }

    @Test
    void avisaCuandoElUltimoDatoEsViejo() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        servidor.expect(requestTo(containsString("aquarius.test")))
                .andRespond(withSuccess("Timestamp,Value\n2020-01-01 00:00:00,4.0\n", MediaType.TEXT_PLAIN));

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO)).obtener(null, null, 9.12, -79.52);

        assertTrue(datos.disponible());
        assertTrue(datos.advertencia().contains("puede no reflejar"));
    }

    @Test
    void usaLaUrlPropiaDeLaEstacionSiExiste() {
        EstacionCaudal conUrl = new EstacionCaudal("CHI", "Chico", null, 9.1, -79.5, null,
                "https://otro.test/Export?d=1&desde={inicio}", List.of(), null);
        AquariusCliente c = cliente(RestClient.builder(), List.of(conUrl));

        String url = c.construirUri(conUrl, Instant.parse("2026-12-02T12:00:00Z")).toString();

        assertTrue(url.startsWith("https://otro.test/Export?d=1&desde=2026-11-25"));
    }

    @Test
    void sinEstacionesConfiguradasLoExplica() {
        CaudalObservadoDTO datos = cliente(RestClient.builder(), List.of()).obtener(null, null, 9.1, -79.5);

        assertFalse(datos.disponible());
        assertTrue(datos.advertencia().contains("estaciones-caudal.json"));
    }

    @Test
    void guardaLasMedicionesYLasUsaSiElPortalCae() {
        HistorialEnMemoria historial = new HistorialEnMemoria();
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        servidor.expect(requestTo(containsString("aquarius.test")))
                .andRespond(withSuccess(csvReciente(10.0, 20.0), MediaType.TEXT_PLAIN));
        cliente(builder, List.of(CHICO), historial).sincronizar(CHICO);
        assertEquals(2, historial.puntos.size());

        RestClient.Builder builder2 = RestClient.builder();
        MockRestServiceServer servidor2 = MockRestServiceServer.bindTo(builder2).build();
        servidor2.expect(requestTo(containsString("aquarius.test")))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        CaudalObservadoDTO datos = cliente(builder2, List.of(CHICO), historial).obtener(null, null, 9.12, -79.52);

        assertTrue(datos.disponible());
        assertEquals(20.0, datos.caudalActual());
        assertTrue(datos.advertencia().contains("base de datos"));
    }

    @Test
    void unRioLlamadoComoLaSubcuencaUsaEsaEstacionAunqueEsteLejos() {
        EstacionCaudal chico = new EstacionCaudal("CHI", "Chico", "Cuenca Alhajuela.Chagres", 9.2636, -79.5097,
                "Discharge.CHI_Q@CHI", null, List.of(), null);
        CatalogoEstacionesCaudal catalogo = new CatalogoEstacionesCaudal(List.of(chico), 15);

        // Gamboa, a unos 28 km de la estación Chico.
        assertTrue(catalogo.buscar(1L, "Río Chagres", 9.12, -79.69).isPresent());
        assertTrue(catalogo.buscar(1L, "Rio chagres", 9.12, -79.69).isPresent());
        assertFalse(catalogo.buscar(1L, "Río Abajo", 9.12, -79.69).isPresent());
    }
}
