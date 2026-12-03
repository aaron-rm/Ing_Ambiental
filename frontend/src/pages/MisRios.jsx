/**
 * @file MisRios.jsx
 * Página que lista los ríos seguidos por el usuario autenticado.
 * Permite ver el estado actual, abrir el detalle hidrológico, dejar de seguir ríos o simular crecidas (rol ADMIN).
 * Exporta el componente MisRios por defecto.
 */

import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../api.js'
import { CLAVES, modificar, pedirConCache, TIEMPOS } from '../cache.js'
import { useAuth } from '../auth.jsx'
import BotonPush from '../components/BotonPush.jsx'
import BotonSimular from '../components/BotonSimular.jsx'
import PanelRio from '../components/PanelRio.jsx'
import { diaDelPico, enCuantosDias, fmt, visualRio } from '../estados.js'

/**
 * Vista con el listado de ríos a los que el usuario está suscrito para recibir notificaciones.
 *
 * @returns {JSX.Element} Lista de tarjetas con el estado y acciones de cada río seguido.
 */
export default function MisRios() {
  const { token, usuario } = useAuth()
  const [lista, setLista] = useState(null)
  const [estados, setEstados] = useState({})
  const [abierto, setAbierto] = useState(null)
  const [error, setError] = useState('')
  const [mensajesSim, setMensajesSim] = useState({})
  const esAdmin = usuario?.rol === 'ADMIN'

  const cargarEstado = useCallback(
    (rioId, forzar = false, cola = false) => {
      setEstados((e) => ({ ...e, [rioId]: { ...e[rioId], cargando: true, error: '' } }))
      // Lo guardado en caché se muestra al instante y se refresca en segundo plano.
      pedirConCache(CLAVES.estado(rioId), `/api/alertas/rio/${rioId}`, {
        tiempos: TIEMPOS.estado,
        token,
        forzar,
        cola,
        alDato: (dto) => setEstados((e) => ({ ...e, [rioId]: { dto, cargando: false, error: '' } })),
      })
        .then(() => setEstados((e) => (e[rioId]?.cargando ? { ...e, [rioId]: { ...e[rioId], cargando: false } } : e)))
        .catch((err) => setEstados((e) => ({ ...e, [rioId]: { ...e[rioId], cargando: false, error: err.message } })))
    },
    [token],
  )

  useEffect(() => {
    let activo = true
    const pedidos = new Set()
    pedirConCache(CLAVES.seguidos, '/api/usuarios/me/rios', {
      tiempos: TIEMPOS.seguidos,
      token,
      alDato: (l) => {
        if (!activo) return
        setLista(l)
        // Si el refresco trae la misma lista, no se vuelve a pedir el estado de cada río.
        l.forEach((r) => {
          if (pedidos.has(r.rioId)) return
          pedidos.add(r.rioId)
          // En segundo plano y de pocos en pocos, para que ningún pedido se quede esperando tanto que se corte.
          cargarEstado(r.rioId, false, true)
        })
      },
    }).catch((e) => activo && setError(e.message))
    return () => {
      activo = false
    }
  }, [token, cargarEstado])

  const dejar = async (id) => {
    try {
      await api(`/api/usuarios/me/rios/${id}`, { method: 'DELETE', token })
      setLista((l) => l.filter((r) => r.rioId !== id))
      modificar(CLAVES.seguidos, (l) => l.filter((r) => r.rioId !== id))
      modificar(CLAVES.estado(id), (dto) => ({ ...dto, siguiendo: false }))
    } catch (e) {
      setError(e.message)
    }
  }

  return (
    <section className="pagina">
      <h1>Mis ríos</h1>
      {error && <p className="error" role="alert">{error}</p>}
      <BotonPush />
      {lista === null && !error && <p className="aviso">Cargando…</p>}
      {lista?.length === 0 && (
        <p className="aviso">
          Todavía no sigues ningún río. <Link to="/">Ve al mapa</Link> y toca uno para suscribirte.
        </p>
      )}
      <ul className="tarjetas">
        {lista?.map((r) => {
          const e = estados[r.rioId]
          const v = visualRio(e)
          const pico = diaDelPico(e?.dto)
          const abre = abierto === r.rioId
          return (
            <li key={r.rioId} className="tarjeta">
              <div className="tarjeta__cab">
                <h2>{r.nombre}</h2>
                <span className="insignia" style={{ '--est-fondo': v.fondo, '--est-color': v.color }}>{v.etiqueta}</span>
              </div>
              {e?.dto ? (
                <p className="k">
                  Caudal actual {fmt(e.dto.caudalActualOInicial)} m³/s · pico previsto {fmt(e.dto.caudalMaximoPronosticado)} m³/s
                  {pico ? ` ${enCuantosDias(pico.fecha)}` : ''}
                </p>
              ) : e?.error ? (
                <p className="error" role="alert">
                  No se pudo consultar ({e.error}).{' '}
                  <button type="button" className="btn btn--sec btn--chico" onClick={() => cargarEstado(r.rioId, true)}>Reintentar</button>
                </p>
              ) : (
                <p className="k">Consultando el pronóstico…</p>
              )}
              <div className="tarjeta__acciones">
                <button
                  type="button"
                  className="btn btn--sec btn--chico"
                  aria-expanded={abre}
                  onClick={() => {
                    setAbierto(abre ? null : r.rioId)
                    // Al abrirlo, si aún no tiene datos, se pide directo sin esperar a la cola.
                    if (!abre && !e?.dto) cargarEstado(r.rioId, true)
                  }}
                >
                  {abre ? 'Ocultar detalle' : 'Ver estado y pronóstico'}
                </button>
                <Link className="btn btn--sec btn--chico" to={`/?rio=${r.rioId}`}>Ver en el mapa</Link>
                <button type="button" className="btn btn--sec btn--chico" onClick={() => dejar(r.rioId)}>Dejar de seguir</button>
                {esAdmin && (
                  <BotonSimular
                    reachId={r.reachId}
                    nombre={r.nombre}
                    compacto
                    onMensaje={(m) => setMensajesSim((x) => ({ ...x, [r.rioId]: m }))}
                  />
                )}
              </div>
              {mensajesSim[r.rioId] && (
                <p className={mensajesSim[r.rioId].tipo === 'error' ? 'error' : 'aviso'} role={mensajesSim[r.rioId].tipo === 'error' ? 'alert' : 'status'}>
                  {mensajesSim[r.rioId].texto}
                </p>
              )}
              {abre && (
                <PanelRio
                  rioId={r.rioId}
                  nombre={r.nombre}
                  estado={e?.dto}
                  cargando={e?.cargando}
                  error={e?.error}
                  onReintentar={() => cargarEstado(r.rioId, true)}
                  mostrarSimulacion={false}
                />
              )}
            </li>
          )
        })}
      </ul>
    </section>
  )
}
