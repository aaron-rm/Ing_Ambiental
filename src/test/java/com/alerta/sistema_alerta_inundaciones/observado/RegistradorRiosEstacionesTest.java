package com.alerta.sistema_alerta_inundaciones.observado;

import com.alerta.sistema_alerta_inundaciones.rio.CrearRioRequest;
import com.alerta.sistema_alerta_inundaciones.rio.Rio;
import com.alerta.sistema_alerta_inundaciones.rio.RioRepository;
import com.alerta.sistema_alerta_inundaciones.rio.RioService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RegistradorRiosEstacionesTest {

    private static final EstacionCaudal CHICO = new EstacionCaudal("CHI", "Chico", "Cuenca Alhajuela.Chagres",
            9.2636, -79.5097, "Discharge.CHI_Q@CHI", null, List.of());

    @Test
    void nombraElRioConLaEstacionYLaSubcuenca() {
        assertEquals("Chico (Chagres)", RegistradorRiosEstaciones.nombreRio(CHICO));
        EstacionCaudal sinCarpeta = new EstacionCaudal("GTC", "Gatuncillo", null, 9.2, -79.6, "D@GTC", null, null);
        assertEquals("Gatuncillo", RegistradorRiosEstaciones.nombreRio(sinCarpeta));
    }

    @Test
    void creaElRioSiNoHayUnoCerca() {
        RioRepository repo = mock(RioRepository.class);
        RioService servicio = mock(RioService.class);
        when(repo.findAll()).thenReturn(List.of());

        new RegistradorRiosEstaciones(new CatalogoEstacionesCaudal(List.of(CHICO), 15), repo, servicio, true)
                .registrar();

        verify(servicio).crearRio(argThat((CrearRioRequest r) -> r.nombre().equals("Chico (Chagres)")
                && r.latitud() == 9.2636), any());
    }

    @Test
    void noDuplicaSiYaHayUnRioEnEsePunto() {
        RioRepository repo = mock(RioRepository.class);
        RioService servicio = mock(RioService.class);
        when(repo.findAll()).thenReturn(List.of(new Rio("Chagres", 1L, 9.2637, -79.5098)));

        new RegistradorRiosEstaciones(new CatalogoEstacionesCaudal(List.of(CHICO), 15), repo, servicio, true)
                .registrar();

        verify(servicio, never()).crearRio(any(), any());
    }
}
