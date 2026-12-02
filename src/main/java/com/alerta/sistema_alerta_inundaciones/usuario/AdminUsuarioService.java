package com.alerta.sistema_alerta_inundaciones.usuario;

import com.alerta.sistema_alerta_inundaciones.auth.AuthService;
import com.alerta.sistema_alerta_inundaciones.auth.UsuarioDTO;
import com.alerta.sistema_alerta_inundaciones.push.DispositivoPushRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;

/**
 * Servicio de negocio para que los administradores consulten, editen y eliminen cuentas,
 * y modifiquen el rol de usuarios entre {@link Rol#USER} e {@link Rol#INVESTIGADOR}.
 */
@Service
public class AdminUsuarioService {

    private final UsuarioRepository usuarioRepository;
    private final UsuarioRioRepository usuarioRioRepository;
    private final DispositivoPushRepository dispositivoPushRepository;
    private final PasswordEncoder passwordEncoder;

    /**
     * Crea el servicio administrativo de usuarios.
     *
     * @param usuarioRepository         repositorio de usuarios
     * @param usuarioRioRepository      repositorio de ríos seguidos
     * @param dispositivoPushRepository repositorio de dispositivos push
     * @param passwordEncoder           codificador de contraseñas
     */
    public AdminUsuarioService(UsuarioRepository usuarioRepository,
                               UsuarioRioRepository usuarioRioRepository,
                               DispositivoPushRepository dispositivoPushRepository,
                               PasswordEncoder passwordEncoder) {
        this.usuarioRepository = usuarioRepository;
        this.usuarioRioRepository = usuarioRioRepository;
        this.dispositivoPushRepository = dispositivoPushRepository;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * Devuelve todos los usuarios registrados ordenados por identificador ascendente.
     *
     * @return lista de {@link UsuarioDTO}
     */
    @Transactional(readOnly = true)
    public List<UsuarioDTO> listarUsuarios() {
        return usuarioRepository.findAllByOrderByIdentificadorAsc().stream()
                .map(UsuarioDTO::desde)
                .toList();
    }

    /**
     * Cambia el rol de un usuario no administrador a {@link Rol#USER} o {@link Rol#INVESTIGADOR}.
     *
     * @param id        identificador del usuario a actualizar
     * @param solicitud cuerpo con el nombre del nuevo rol
     * @return DTO del usuario con el rol actualizado
     * @throws ResponseStatusException con estado 400 si el rol es inválido o el objetivo es ADMIN,
     *                                 o 404 si el usuario no existe
     */
    @Transactional
    public UsuarioDTO cambiarRol(Long id, CambiarRolRequest solicitud) {
        String rolTexto = solicitud == null || solicitud.rol() == null
                ? ""
                : solicitud.rol().trim().toUpperCase(Locale.ROOT);
        Rol nuevoRol;
        if ("USER".equals(rolTexto)) {
            nuevoRol = Rol.USER;
        } else if ("INVESTIGADOR".equals(rolTexto)) {
            nuevoRol = Rol.INVESTIGADOR;
        } else {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Rol inválido. Solo se admite USER o INVESTIGADOR.");
        }

        Usuario usuario = usuarioRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "No existe un usuario con ID " + id + "."));

        if (usuario.getRol() == Rol.ADMIN) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "No se puede cambiar el rol de un administrador.");
        }

        usuario.setRol(nuevoRol);
        return UsuarioDTO.desde(usuarioRepository.save(usuario));
    }

    /**
     * Edita identificador, contraseña y/o rol de una cuenta. Los campos vacíos no se cambian.
     * Un administrador solo puede editar su propia cuenta entre las cuentas ADMIN, y nunca su rol.
     *
     * @param id        identificador del usuario a editar
     * @param solicitud nuevos valores
     * @param actual    administrador que hace la petición
     * @return DTO del usuario actualizado
     * @throws ResponseStatusException 400 si algún dato es inválido o el objetivo es otro ADMIN,
     *                                 404 si no existe, 409 si el identificador ya está en uso
     */
    @Transactional
    public UsuarioDTO editar(Long id, EditarUsuarioRequest solicitud, Usuario actual) {
        Usuario usuario = buscar(id);
        boolean esPropio = actual != null && usuario.getId() != null && usuario.getId().equals(actual.getId());
        if (usuario.getRol() == Rol.ADMIN && !esPropio) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No se puede editar a otro administrador.");
        }
        if (solicitud == null) {
            return UsuarioDTO.desde(usuario);
        }

        if (tieneTexto(solicitud.identificador())) {
            String nuevo;
            try {
                nuevo = AuthService.normalizarYValidar(solicitud.identificador());
            } catch (IllegalArgumentException e) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
            }
            if (!nuevo.equals(usuario.getIdentificador())) {
                if (usuarioRepository.existsByIdentificador(nuevo)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Ese identificador ya está registrado.");
                }
                usuario.setIdentificador(nuevo);
            }
        }

        if (tieneTexto(solicitud.password())) {
            int largo = solicitud.password().length();
            if (largo < 8 || largo > 72) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "La contraseña debe tener entre 8 y 72 caracteres.");
            }
            usuario.setPasswordHash(passwordEncoder.encode(solicitud.password()));
        }

        if (tieneTexto(solicitud.rol())
                && !solicitud.rol().trim().equalsIgnoreCase(usuario.getRol().name())) {
            if (usuario.getRol() == Rol.ADMIN) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "No se puede cambiar el rol de un administrador.");
            }
            usuario.setRol(parsearRol(solicitud.rol()));
        }

        return UsuarioDTO.desde(usuarioRepository.save(usuario));
    }

    /**
     * Elimina una cuenta no administradora junto con sus ríos seguidos y dispositivos push.
     * Las muestras que registró se conservan (guardan el identificador como texto).
     *
     * @param id identificador del usuario a eliminar
     * @throws ResponseStatusException 400 si el objetivo es un ADMIN (incluido uno mismo), 404 si no existe
     */
    @Transactional
    public void eliminar(Long id) {
        Usuario usuario = buscar(id);
        if (usuario.getRol() == Rol.ADMIN) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No se puede eliminar a un administrador.");
        }
        usuarioRioRepository.deleteByUsuarioId(id);
        dispositivoPushRepository.deleteByUsuarioId(id);
        usuarioRepository.delete(usuario);
    }

    // Busca un usuario o lanza 404.
    private Usuario buscar(Long id) {
        return usuarioRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "No existe un usuario con ID " + id + "."));
    }

    // Convierte el texto del rol a USER o INVESTIGADOR, o lanza 400.
    private static Rol parsearRol(String texto) {
        String rol = texto == null ? "" : texto.trim().toUpperCase(Locale.ROOT);
        if ("USER".equals(rol)) {
            return Rol.USER;
        }
        if ("INVESTIGADOR".equals(rol)) {
            return Rol.INVESTIGADOR;
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Rol inválido. Solo se admite USER o INVESTIGADOR.");
    }

    private static boolean tieneTexto(String valor) {
        return valor != null && !valor.isBlank();
    }
}
