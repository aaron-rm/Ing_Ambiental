package com.alerta.sistema_alerta_inundaciones.usuario;

import com.alerta.sistema_alerta_inundaciones.auth.UsuarioDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.alerta.sistema_alerta_inundaciones.push.DispositivoPushRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminUsuarioServiceTest {

    @Mock
    private UsuarioRepository usuarioRepository;

    @Mock
    private UsuarioRioRepository usuarioRioRepository;

    @Mock
    private DispositivoPushRepository dispositivoPushRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    private AdminUsuarioService service;

    @BeforeEach
    void preparar() {
        service = new AdminUsuarioService(usuarioRepository, usuarioRioRepository,
                dispositivoPushRepository, passwordEncoder);
    }

    @Test
    void cambiarRolRechazaUsuarioObjetivoAdmin() {
        Usuario admin = new Usuario("admin", "hash", Rol.ADMIN);
        when(usuarioRepository.findById(1L)).thenReturn(Optional.of(admin));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.cambiarRol(1L, new CambiarRolRequest("USER")));

        assertEquals(400, error.getStatusCode().value());
        assertEquals("No se puede cambiar el rol de un administrador.", error.getReason());
        verify(usuarioRepository, never()).save(any());
    }

    @Test
    void cambiarRolRechazaRolDestinoInvalido() {
        ResponseStatusException errorFoo = assertThrows(ResponseStatusException.class,
                () -> service.cambiarRol(2L, new CambiarRolRequest("FOO")));
        ResponseStatusException errorVacio = assertThrows(ResponseStatusException.class,
                () -> service.cambiarRol(2L, new CambiarRolRequest(" ")));

        assertEquals(400, errorFoo.getStatusCode().value());
        assertEquals(400, errorVacio.getStatusCode().value());
        verify(usuarioRepository, never()).save(any());
    }

    @Test
    void cambiarRolAInvestigadorActualizaElRol() {
        Usuario usuario = new Usuario("investigador", "hash", Rol.USER);
        when(usuarioRepository.findById(3L)).thenReturn(Optional.of(usuario));
        when(usuarioRepository.save(any(Usuario.class))).thenAnswer(inv -> inv.getArgument(0));

        UsuarioDTO actualizado = service.cambiarRol(3L, new CambiarRolRequest("INVESTIGADOR"));

        assertEquals("INVESTIGADOR", actualizado.rol());
        assertEquals(Rol.INVESTIGADOR, usuario.getRol());
        verify(usuarioRepository).save(usuario);
    }

    private static Usuario conId(Usuario u, long id) {
        ReflectionTestUtils.setField(u, "id", id);
        return u;
    }

    @Test
    void eliminarBorraUsuarioYDatosLigados() {
        Usuario usuario = conId(new Usuario("pepe", "hash", Rol.USER), 5L);
        when(usuarioRepository.findById(5L)).thenReturn(Optional.of(usuario));

        service.eliminar(5L);

        verify(usuarioRioRepository).deleteByUsuarioId(5L);
        verify(dispositivoPushRepository).deleteByUsuarioId(5L);
        verify(usuarioRepository).delete(usuario);
    }

    @Test
    void eliminarRechazaAdministrador() {
        Usuario admin = conId(new Usuario("admin", "hash", Rol.ADMIN), 1L);
        when(usuarioRepository.findById(1L)).thenReturn(Optional.of(admin));

        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> service.eliminar(1L));

        assertEquals(400, error.getStatusCode().value());
        verify(usuarioRepository, never()).delete(any());
    }

    @Test
    void editarCambiaIdentificadorPasswordYRol() {
        Usuario admin = conId(new Usuario("admin", "hash", Rol.ADMIN), 1L);
        Usuario usuario = conId(new Usuario("pepe", "hash", Rol.USER), 5L);
        when(usuarioRepository.findById(5L)).thenReturn(Optional.of(usuario));
        when(usuarioRepository.existsByIdentificador("juan")).thenReturn(false);
        when(passwordEncoder.encode("claveNueva1")).thenReturn("nuevoHash");
        when(usuarioRepository.save(usuario)).thenReturn(usuario);

        UsuarioDTO dto = service.editar(5L, new EditarUsuarioRequest(" Juan ", "claveNueva1", "investigador"), admin);

        assertEquals("juan", dto.identificador());
        assertEquals("INVESTIGADOR", dto.rol());
        assertEquals("nuevoHash", usuario.getPasswordHash());
    }

    @Test
    void editarRechazaIdentificadorDuplicado() {
        Usuario admin = conId(new Usuario("admin", "hash", Rol.ADMIN), 1L);
        Usuario usuario = conId(new Usuario("pepe", "hash", Rol.USER), 5L);
        when(usuarioRepository.findById(5L)).thenReturn(Optional.of(usuario));
        when(usuarioRepository.existsByIdentificador("juan")).thenReturn(true);

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.editar(5L, new EditarUsuarioRequest("juan", null, null), admin));

        assertEquals(409, error.getStatusCode().value());
        verify(usuarioRepository, never()).save(any());
    }

    @Test
    void editarRechazaOtroAdministrador() {
        Usuario admin = conId(new Usuario("admin", "hash", Rol.ADMIN), 1L);
        Usuario otro = conId(new Usuario("otroadmin", "hash", Rol.ADMIN), 2L);
        when(usuarioRepository.findById(2L)).thenReturn(Optional.of(otro));

        ResponseStatusException error = assertThrows(ResponseStatusException.class,
                () -> service.editar(2L, new EditarUsuarioRequest(null, "claveNueva1", null), admin));

        assertEquals(400, error.getStatusCode().value());
        verify(usuarioRepository, never()).save(any());
    }

    @Test
    void editarPermiteCambiarPasswordPropiaSinTocarRol() {
        Usuario admin = conId(new Usuario("admin", "hash", Rol.ADMIN), 1L);
        when(usuarioRepository.findById(1L)).thenReturn(Optional.of(admin));
        when(passwordEncoder.encode("claveNueva1")).thenReturn("nuevoHash");
        when(usuarioRepository.save(admin)).thenReturn(admin);

        UsuarioDTO dto = service.editar(1L, new EditarUsuarioRequest("admin", "claveNueva1", "ADMIN"), admin);

        assertEquals("ADMIN", dto.rol());
        assertEquals("nuevoHash", admin.getPasswordHash());
    }

    @Test
    void cambiarRolPromueveAAdmin() {
        Usuario usuario = conId(new Usuario("pepe", "hash", Rol.USER), 5L);
        when(usuarioRepository.findById(5L)).thenReturn(Optional.of(usuario));
        when(usuarioRepository.save(usuario)).thenReturn(usuario);

        UsuarioDTO dto = service.cambiarRol(5L, new CambiarRolRequest("admin"));

        assertEquals("ADMIN", dto.rol());
    }
}
