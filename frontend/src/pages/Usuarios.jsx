/**
 * @file Usuarios.jsx
 * Página administrativa para gestionar usuarios: cambiar rol, editar identificador o contraseña y eliminar cuentas.
 * Exporta el componente Usuarios por defecto.
 */

import { useEffect, useState } from 'react'
import { Navigate } from 'react-router-dom'
import { api } from '../api.js'
import { useAuth } from '../auth.jsx'

/**
 * Vista de administración para consultar usuarios y actualizar sus roles (USER, INVESTIGADOR o ADMIN).
 *
 * @returns {JSX.Element} Tabla de gestión de usuarios o aviso de acceso restringido.
 */
export default function Usuarios() {
  const { token, usuario, cargando: authCargando, salir } = useAuth()
  const [usuarios, setUsuarios] = useState([])
  const [cargando, setCargando] = useState(true)
  const [error, setError] = useState('')
  const [mensajes, setMensajes] = useState({})
  const [guardandoId, setGuardandoId] = useState(null)
  const [edicion, setEdicion] = useState(null) // { id, identificador, password }

  useEffect(() => {
    if (!token || usuario?.rol !== 'ADMIN') return
    let activo = true
    setCargando(true)
    setError('')
    api('/api/admin/usuarios', { token })
      .then((data) => {
        if (activo) setUsuarios(Array.isArray(data) ? data : [])
      })
      .catch((err) => {
        if (activo) setError(err.message || 'Error al cargar usuarios')
      })
      .finally(() => {
        if (activo) setCargando(false)
      })
    return () => {
      activo = false
    }
  }, [token, usuario?.rol])

  if (authCargando) return <p className="aviso centrado">Cargando…</p>
  if (!token) return <Navigate to="/login?volver=/usuarios" replace />
  if (usuario?.rol !== 'ADMIN') {
    return (
      <section className="pagina">
        <h1>Usuarios</h1>
        <p className="error" role="alert">Solo para administradores</p>
      </section>
    )
  }

  const cambiarRol = async (id, nuevoRol) => {
    if (nuevoRol === 'ADMIN') {
      const u = usuarios.find((x) => x.id === id)
      const ok = window.confirm(
        `¿Hacer ADMIN a "${u?.identificador}"? Tendrá control total y después no se le podrá quitar el rol ni eliminar desde aquí.`,
      )
      if (!ok) return
    }
    setGuardandoId(id)
    setMensajes((m) => ({ ...m, [id]: null }))
    try {
      const actualizado = await api(`/api/admin/usuarios/${id}/rol`, {
        method: 'PUT',
        token,
        body: { rol: nuevoRol },
      })
      setUsuarios((prev) =>
        prev.map((u) => (u.id === id ? { ...u, rol: actualizado?.rol || nuevoRol } : u)),
      )
      setMensajes((m) => ({ ...m, [id]: { tipo: 'ok', texto: 'Rol actualizado' } }))
    } catch (err) {
      setMensajes((m) => ({ ...m, [id]: { tipo: 'error', texto: err.message || 'Error al cambiar rol' } }))
    } finally {
      setGuardandoId(null)
    }
  }

  const avisar = (id, tipo, texto) => setMensajes((m) => ({ ...m, [id]: { tipo, texto } }))

  const guardarEdicion = async (e) => {
    e.preventDefault()
    const { id, identificador, password } = edicion
    const original = usuarios.find((u) => u.id === id)
    setGuardandoId(id)
    setMensajes((m) => ({ ...m, [id]: null }))
    try {
      const actualizado = await api(`/api/admin/usuarios/${id}`, {
        method: 'PUT',
        token,
        body: { identificador, password: password || null },
      })
      // Si el admin cambió su propio identificador, su token deja de servir: debe volver a entrar.
      if (id === usuario?.id && actualizado?.identificador !== original?.identificador) {
        salir()
        return
      }
      setUsuarios((prev) => prev.map((u) => (u.id === id ? { ...u, ...actualizado } : u)))
      setEdicion(null)
      avisar(id, 'ok', 'Usuario actualizado')
    } catch (err) {
      avisar(id, 'error', err.message || 'Error al editar')
    } finally {
      setGuardandoId(null)
    }
  }

  const eliminar = async (u) => {
    if (!window.confirm(`¿Eliminar al usuario "${u.identificador}"? Esta acción no se puede deshacer.`)) return
    setGuardandoId(u.id)
    setMensajes((m) => ({ ...m, [u.id]: null }))
    try {
      await api(`/api/admin/usuarios/${u.id}`, { method: 'DELETE', token })
      setUsuarios((prev) => prev.filter((x) => x.id !== u.id))
    } catch (err) {
      avisar(u.id, 'error', err.message || 'Error al eliminar')
    } finally {
      setGuardandoId(null)
    }
  }

  return (
    <section className="pagina">
      <h1>Gestión de usuarios</h1>
      {error && <p className="error" role="alert">{error}</p>}
      {cargando && <p className="aviso">Cargando lista de usuarios…</p>}

      {!cargando && (
        <div className="tabla-wrap">
          <table className="tabla tabla--usuarios">
            <thead>
              <tr>
                <th>Identificador</th>
                <th>Rol</th>
                <th>Acción / Estado</th>
              </tr>
            </thead>
            <tbody>
              {usuarios.map((u) => {
                const esAdmin = u.rol === 'ADMIN'
                const esYo = u.id === usuario?.id
                const puedeEditar = !esAdmin || esYo
                const editando = edicion?.id === u.id
                const ocupado = guardandoId === u.id
                const msg = mensajes[u.id]
                return (
                  <tr key={u.id}>
                    <td>
                      {editando ? (
                        <form onSubmit={guardarEdicion} className="form-editar-usuario">
                          <input
                            value={edicion.identificador}
                            onChange={(e) => setEdicion({ ...edicion, identificador: e.target.value })}
                            aria-label="Identificador"
                            required
                          />
                          <input
                            type="password"
                            value={edicion.password}
                            onChange={(e) => setEdicion({ ...edicion, password: e.target.value })}
                            placeholder="Nueva contraseña (opcional)"
                            aria-label="Nueva contraseña"
                            minLength={8}
                            maxLength={72}
                            autoComplete="new-password"
                          />
                          <button type="submit" className="btn btn--chico" disabled={ocupado}>Guardar</button>
                          <button type="button" className="btn btn--sec btn--chico" disabled={ocupado} onClick={() => setEdicion(null)}>
                            Cancelar
                          </button>
                        </form>
                      ) : (
                        <strong>{u.identificador}{esYo && ' (tú)'}</strong>
                      )}
                    </td>
                    <td>
                      {esAdmin ? (
                        <span className="insignia" style={{ '--est-fondo': '#e0e7ff', '--est-color': '#3730a3' }}>
                          ADMIN
                        </span>
                      ) : (
                        <select
                          className="select-rol"
                          value={u.rol}
                          onChange={(e) => cambiarRol(u.id, e.target.value)}
                          disabled={guardandoId === u.id}
                          aria-label={`Cambiar rol de ${u.identificador}`}
                        >
                          <option value="USER">USER</option>
                          <option value="INVESTIGADOR">INVESTIGADOR</option>
                          <option value="ADMIN">ADMIN</option>
                        </select>
                      )}
                    </td>
                    <td>
                      {!editando && (
                        <span className="acciones-usuario">
                          {puedeEditar && (
                            <button
                              type="button"
                              className="btn btn--sec btn--chico"
                              disabled={ocupado}
                              onClick={() => setEdicion({ id: u.id, identificador: u.identificador, password: '' })}
                            >
                              Editar
                            </button>
                          )}
                          {!esAdmin && (
                            <button
                              type="button"
                              className="btn btn--chico btn--peligro"
                              disabled={ocupado}
                              onClick={() => eliminar(u)}
                            >
                              Eliminar
                            </button>
                          )}
                        </span>
                      )}
                      {ocupado && <span className="aviso">Guardando…</span>}
                      {msg && (
                        <span className={msg.tipo === 'error' ? 'error' : 'aviso'} role={msg.tipo === 'error' ? 'alert' : 'status'}>
                          {msg.texto}
                        </span>
                      )}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
