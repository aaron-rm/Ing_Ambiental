package com.alerta.sistema_alerta_inundaciones.usuario;

/**
 * Cuerpo de solicitud para cambiar el rol de una cuenta de usuario.
 *
 * @param rol nombre del rol destino ({@code USER}, {@code INVESTIGADOR} o {@code ADMIN})
 */
public record CambiarRolRequest(String rol) {
}
