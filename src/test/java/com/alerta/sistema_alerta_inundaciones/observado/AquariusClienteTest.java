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
            "CHI", "Río Chico", null, 9.10, -79.50, "Discharge.Telemetria@CHI", null, List.of());

    private AquariusCliente cliente(RestClient.Builder builder, List<EstacionCaudal> estaciones) {
        return new AquariusCliente(builder.build(), new CatalogoEstacionesCaudal(estaciones, 15),
                true, "https://aquarius.test", PLANTILLA, 7,
                Duration.ofMinutes(15), Duration.ofHours(24), PANAMA);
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

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO)).obtener(null, 9.12, -79.52);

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
    void sinEstacionCercanaNoConsultaElPortal() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO)).obtener(null, 8.0, -80.5);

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
                List.of(710039498L));

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO, lejana)).obtener(710039498L, 9.12, -79.52);

        assertEquals("LEJ", datos.estacionId());
        servidor.verify();
    }

    @Test
    void unErrorHttpUsaLaCacheOFallaSinExcepcion() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(builder).build();
        servidor.expect(requestTo(containsString("aquarius.test")))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO)).obtener(null, 9.12, -79.52);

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

        CaudalObservadoDTO datos = cliente(builder, List.of(CHICO)).obtener(null, 9.12, -79.52);

        assertTrue(datos.disponible());
        assertTrue(datos.advertencia().contains("puede no reflejar"));
    }

    @Test
    void usaLaUrlPropiaDeLaEstacionSiExiste() {
        EstacionCaudal conUrl = new EstacionCaudal("CHI", "Chico", null, 9.1, -79.5, null,
                "https://otro.test/Export?d=1&desde={inicio}", List.of());
        AquariusCliente c = cliente(RestClient.builder(), List.of(conUrl));

        String url = c.construirUri(conUrl, Instant.parse("2026-12-02T12:00:00Z")).toString();

        assertTrue(url.startsWith("https://otro.test/Export?d=1&desde=2026-11-25"));
    }

    @Test
    void sinEstacionesConfiguradasLoExplica() {
        CaudalObservadoDTO datos = cliente(RestClient.builder(), List.of()).obtener(null, 9.1, -79.5);

        assertFalse(datos.disponible());
        assertTrue(datos.advertencia().contains("estaciones-caudal.json"));
    }
}
