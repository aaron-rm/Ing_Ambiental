package com.alerta.sistema_alerta_inundaciones.observado;

import com.alerta.sistema_alerta_inundaciones.rio.GeometriaTramoClient;
import com.alerta.sistema_alerta_inundaciones.rio.Rio;
import com.alerta.sistema_alerta_inundaciones.rio.RioRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegistradorRiosEstacionesTest {

    private static final long TRAMO_CHAGRES = 770051973L;
    private static final EstacionCaudal CHICO = new EstacionCaudal("CHI", "Chico", "Cuenca Alhajuela.Chagres",
            9.2636, -79.5097, "Discharge.CHI_Q@CHI", null, List.of(TRAMO_CHAGRES), null);

    private RegistradorRiosEstaciones registrador(RioRepository repo) {
        GeometriaTramoClient geometria = mock(GeometriaTramoClient.class);
        when(geometria.buscar(anyLong())).thenReturn(Optional.of("{\"type\":\"LineString\",\"coordinates\":[]}"));
        return new RegistradorRiosEstaciones(new CatalogoEstacionesCaudal(List.of(CHICO), 15), repo, geometria, true);
    }

    @Test
    void nombraElRioConLaEstacionYLaSubcuenca() {
        assertEquals("Chico (Chagres)", RegistradorRiosEstaciones.nombreRio(CHICO));
        EstacionCaudal sinCarpeta = new EstacionCaudal("GTC", "Gatuncillo", null, 9.2, -79.6, "D@GTC", null, null, null);
        assertEquals("Gatuncillo", RegistradorRiosEstaciones.nombreRio(sinCarpeta));
    }

    @Test
    void usaTildesEnLaSubcuenca() {
        EstacionCaudal canones = new EstacionCaudal("CAN", "Los Cañones", "Cuenca Gatun.Ciri Grande",
                9.0, -80.0, "D@CAN", null, List.of(1L), null);
        assertEquals("Los Cañones (Cirí Grande)", RegistradorRiosEstaciones.nombreRio(canones));
    }

    @Test
    void corrigeUnNombreDanadoPorLaCodificacion() {
        RioRepository repo = mock(RioRepository.class);
        Rio danado = new Rio("Chico (Chag??es)", TRAMO_CHAGRES, 9.26, -79.51);
        danado.setGeometria("{}");
        when(repo.findFirstByGeoglowsId(TRAMO_CHAGRES)).thenReturn(Optional.of(danado));

        assertEquals(1, registrador(repo).registrar());
        assertEquals("Chico (Chagres)", danado.getNombre());
        verify(repo).save(danado);
    }

    @Test
    void guardaElRioConElTramoDelCatalogo() {
        RioRepository repo = mock(RioRepository.class);
        when(repo.findFirstByGeoglowsId(TRAMO_CHAGRES)).thenReturn(Optional.empty());
        when(repo.findAll()).thenReturn(List.of());

        assertEquals(1, registrador(repo).registrar());

        ArgumentCaptor<Rio> rio = ArgumentCaptor.forClass(Rio.class);
        verify(repo).save(rio.capture());
        assertEquals("Chico (Chagres)", rio.getValue().getNombre());
        assertEquals(TRAMO_CHAGRES, rio.getValue().getGeoglowsId());
        assertEquals(RegistradorRiosEstaciones.CREADOR, rio.getValue().getCreadoPor());
    }

    @Test
    void corrigeElTramoDeUnRioCreadoAntesParaLaEstacion() {
        RioRepository repo = mock(RioRepository.class);
        Rio anterior = new Rio("Chico (Chagres)", 770039491L, 9.2636, -79.5097);
        anterior.setGeometria("{}");
        when(repo.findFirstByGeoglowsId(TRAMO_CHAGRES)).thenReturn(Optional.empty());
        when(repo.findAll()).thenReturn(List.of(anterior));

        registrador(repo).registrar();

        verify(repo).save(anterior);
        assertEquals(TRAMO_CHAGRES, anterior.getGeoglowsId());
    }

    @Test
    void noDuplicaSiElTramoYaEstaGuardado() {
        RioRepository repo = mock(RioRepository.class);
        Rio existente = new Rio("Chagres", TRAMO_CHAGRES, 9.26, -79.51);
        existente.setGeometria("{}");
        when(repo.findFirstByGeoglowsId(TRAMO_CHAGRES)).thenReturn(Optional.of(existente));

        assertEquals(0, registrador(repo).registrar());
        verify(repo, never()).save(any());
    }
}
