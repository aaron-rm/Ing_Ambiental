package com.alerta.sistema_alerta_inundaciones.riesgo;

import com.alerta.sistema_alerta_inundaciones.GEOGLOWS.LectorDatosIngresados;
import com.alerta.sistema_alerta_inundaciones.observado.CatalogoEstacionesCaudal;
import com.alerta.sistema_alerta_inundaciones.observado.EstacionCaudal;
import com.alerta.sistema_alerta_inundaciones.observado.UmbralesMedidos;
import com.alerta.sistema_alerta_inundaciones.observado.CaudalObservadoDTO;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CalibracionUmbralesTest {

    private static final long TRAMO = 770051973L;
    private static final UmbralesMedidos MEDIDOS = new UmbralesMedidos(1391.7, 2013.3, 2944.9, 15, "2006-2021", "x");

    private ProveedorDatosRiesgoGeoglows proveedor(UmbralesMedidos umbrales) {
        EstacionCaudal chico = new EstacionCaudal("CHI", "Chico", "Cuenca Alhajuela.Chagres", 9.26, -79.51,
                "Discharge.CHI_Q@CHI", null, List.of(TRAMO), umbrales);
        return new ProveedorDatosRiesgoGeoglows(null, null, new CatalogoEstacionesCaudal(List.of(chico), 15));
    }

    private static LectorDatosIngresados.UmbralAlerta geo(double q2, double q5, double q25, String fuente) {
        LectorDatosIngresados.UmbralAlerta u = new LectorDatosIngresados.UmbralAlerta();
        u.caudalVigilancia = q2;
        u.caudalAlerta = q5;
        u.caudalEmergencia = q25;
        u.fuenteCalibracion = fuente;
        return u;
    }

    @Test
    void llevaLosUmbralesMedidosALaEscalaDelModelo() {
        List<String> avisos = new ArrayList<>();
        var u = proveedor(MEDIDOS).calibrar(TRAMO, geo(695.85, 900, 1200, "GEOGloWS (periodos de retorno)"), avisos);

        // Factor 0,5: el modelo da la mitad que la estación en Q2.
        assertEquals(695.9, u.vigilancia(), 0.1);
        assertEquals(1006.7, u.alerta(), 0.1);
        assertEquals(1472.5, u.emergencia(), 0.1);
        assertTrue(u.fuente().startsWith("Calibrados"));
        assertTrue(avisos.get(0).contains("factor 0.50"));
    }

    @Test
    void sinPeriodosDeRetornoUsaLosMedidos() {
        List<String> avisos = new ArrayList<>();
        var u = proveedor(MEDIDOS).calibrar(TRAMO, geo(15, 30, 60, "Valores de referencia"), avisos);

        assertEquals(1391.7, u.vigilancia());
        assertEquals(2944.9, u.emergencia());
        assertTrue(u.fuente().startsWith("Medidos"));
    }

    @Test
    void sinEstacionDejaLosDeGeoglows() {
        List<String> avisos = new ArrayList<>();
        var u = proveedor(MEDIDOS).calibrar(1L, geo(10, 20, 40, "GEOGloWS"), avisos);

        assertEquals(10, u.vigilancia());
        assertTrue(avisos.isEmpty());
    }

    @Test
    void elNivelMedidoUsaLosUmbralesDeLaEstacion() {
        assertEquals("NORMAL", MEDIDOS.nivel(704));
        assertEquals("VIGILANCIA", MEDIDOS.nivel(1500));
        assertEquals("ALERTA", MEDIDOS.nivel(2100));
        assertEquals("EMERGENCIA", MEDIDOS.nivel(3530));
    }

    @Test
    void entregaElCaudalMedidoDeLaEstacionDelTramo() {
        EstacionCaudal chico = new EstacionCaudal("CHI", "Chico", "Cuenca Alhajuela.Chagres", 9.26, -79.51,
                "Discharge.CHI_Q@CHI", null, List.of(TRAMO), MEDIDOS);
        Instant hora = Instant.now();
        CaudalObservadoDTO dto = new CaudalObservadoDTO(true, CaudalObservadoDTO.FUENTE, "CHI", "Chico", 9.26, -79.51,
                0.0, 1286.0, hora, 1286.0, 50.0, List.of(), hora, null, MEDIDOS, "NORMAL");
        ProveedorDatosRiesgoGeoglows p = new ProveedorDatosRiesgoGeoglows(null, null,
                new CatalogoEstacionesCaudal(List.of(chico), 15), (r, n, la, lo) -> dto);

        DatosRiesgoTramo.CaudalMedido m = p.medido(TRAMO, "Chagres", 9.26, -79.51);
        assertEquals(1286.0, m.caudal());
        assertEquals(1391.7, m.q2());
        assertNull(p.medido(123L, "Otro", 9.0, -79.0));
    }
}
