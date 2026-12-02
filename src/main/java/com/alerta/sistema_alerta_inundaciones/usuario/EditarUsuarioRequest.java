package com.alerta.sistema_alerta_inundaciones.usuario;

/**
 * Cuerpo de solicitud para que un administrador edite una cuenta.
 * Los campos nulos o vacíos se dejan sin cambios.
 *
 * @param identificador nuevo correo o nombre de usuario
 * @param password      nueva contraseña en texto plano (8 a 72 caracteres)
 * @param rol           nuevo rol ({@code USER}, {@code INVESTIGADOR} o {@code ADMIN})
 */
public record EditarUsuarioRequest(String identificador, String password, String rol) {
}
