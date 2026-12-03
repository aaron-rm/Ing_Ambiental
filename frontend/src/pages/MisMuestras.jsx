/**
 * @file MisMuestras.jsx
 * Página con las muestras registradas en todos los ríos.
 * El INVESTIGADOR ve solo las suyas; el ADMIN ve las de todos y puede filtrar por responsable.
 * Permite editar (excepto la fecha), eliminar cada muestra y exportar a CSV lo que se ve con los filtros.
 * Exporta el componente MisMuestras por defecto.
 */

import { useEffect, useMemo, useState } from 'react'
import { api } from '../api.js'
import { useAuth } from '../auth.jsx'
import { aCsv, CABECERA_MUESTRAS, descargarCsv, descargarMuestra, hoyIso, nombreArchivo } from '../csv.js'

function fechaLocalCorta(iso) {
  if (!iso) return ''
  try {
    return new Date(iso).toLocaleDateString(undefined, {
      day: '2-digit',
      month: '2-digit',
      year: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
    })
  } catch {
    return iso
  }
}

/**
 * Vista de muestras del usuario (o de todos, si es ADMIN) con edición y borrado.
 *
 * @returns {JSX.Element} Tabla de muestras con filtros y acciones.
 */
export default function MisMuestras() {
  const { token, usuario, cargando: authCargando } = useAuth()
  const esAdmin = usuario?.rol === 'ADMIN'
  const puedeVer = esAdmin || usuario?.rol === 'INVESTIGADOR'

  const [muestras, setMuestras] = useState([])
  const [cargando, setCargando] = useState(true)
  const [error, setError] = useState('')
  const [filtroResp, setFiltroResp] = useState('')
  const [filtroRio, setFiltroRio] = useState('')

  const [editandoId, setEditandoId] = useState(null)
  const [edicion, setEdicion] = useState({ parametro: '', valor: '', unidad: '', nota: '' })
  const [guardando, setGuardando] = useState(false)
  const [errorEdicion, setErrorEdicion] = useState('')
  const [borrandoId, setBorrandoId] = useState(null)

  useEffect(() => {
    if (!puedeVer) return
    let activo = true
    api('/api/rios/muestras', { token })
      .then((data) => activo && setMuestras(Array.isArray(data) ? data : []))
      .catch((err) => activo && setError(err.message || 'Error al cargar muestras'))
      .finally(() => activo && setCargando(false))
    return () => {
      activo = false
    }
  }, [token, puedeVer])

  const responsables = useMemo(
    () => [...new Set(muestras.map((m) => m.responsable).filter(Boolean))].sort(),
    [muestras],
  )
  const rios = useMemo(
    () => [...new Map(muestras.map((m) => [m.rioId, m.rioNombre])).entries()].sort((a, b) => String(a[1]).localeCompare(String(b[1]))),
    [muestras],
  )
  const visibles = muestras.filter(
    (m) => (!filtroResp || m.responsable === filtroResp) && (!filtroRio || String(m.rioId) === filtroRio),
  )

  // Exporta lo filtrado con la misma cabecera que la subida de CSV (fecha,parametro,valor,unidad,nota),
  // para que cada archivo se pueda volver a subir en su río. Como la subida es por río, se genera
  // un archivo por cada río que aparezca en la lista.
  const exportarCsv = () => {
    const porRio = new Map()
    for (const m of visibles) {
      if (!porRio.has(m.rioId)) porRio.set(m.rioId, { nombre: m.rioNombre, filas: [] })
      porRio.get(m.rioId).filas.push([m.fecha, m.parametro, m.valor, m.unidad, m.nota])
    }
    let i = 0
    for (const { nombre, filas } of porRio.values()) {
      // Pequeña pausa entre descargas para que el navegador no descarte las siguientes.
      setTimeout(
        () => descargarCsv(`muestras_${nombreArchivo(nombre)}_${hoyIso()}.csv`, aCsv(CABECERA_MUESTRAS, filas)),
        i++ * 400,
      )
    }
  }
  const riosVisibles = new Set(visibles.map((m) => m.rioId)).size

  const empezarEdicion = (m) => {
    setEditandoId(m.id)
    setEdicion({ parametro: m.parametro ?? '', valor: String(m.valor ?? ''), unidad: m.unidad ?? '', nota: m.nota ?? '' })
    setErrorEdicion('')
  }

  const cambiar = (campo) => (e) => setEdicion((prev) => ({ ...prev, [campo]: e.target.value }))

  const guardarEdicion = async (m) => {
    if (!edicion.parametro.trim() || edicion.valor === '') {
      setErrorEdicion('Indica el parámetro y el valor.')
      return
    }
    const valNum = Number(edicion.valor)
    if (isNaN(valNum)) {
      setErrorEdicion('El valor debe ser un número válido.')
      return
    }
    setGuardando(true)
    setErrorEdicion('')
    try {
      const act = await api(`/api/rios/${m.rioId}/muestras/${m.id}`, {
        method: 'PUT',
        token,
        body: {
          parametro: edicion.parametro.trim(),
          valor: valNum,
          unidad: edicion.unidad.trim() || undefined,
          nota: edicion.nota.trim() || undefined,
        },
      })
      setMuestras((prev) => prev.map((x) => (x.id === m.id ? { ...x, ...act } : x)))
      setEditandoId(null)
    } catch (err) {
      setErrorEdicion(err.message || 'Error al editar la muestra')
    } finally {
      setGuardando(false)
    }
  }

  const eliminar = async (m) => {
    if (!window.confirm(`¿Eliminar la muestra de ${m.parametro} en ${m.rioNombre} (${fechaLocalCorta(m.fecha)})?`)) return
    setBorrandoId(m.id)
    setError('')
    try {
      await api(`/api/rios/${m.rioId}/muestras/${m.id}`, { method: 'DELETE', token })
      setMuestras((prev) => prev.filter((x) => x.id !== m.id))
    } catch (err) {
      setError(err.message || 'Error al eliminar la muestra')
    } finally {
      setBorrandoId(null)
    }
  }

  if (authCargando) return <p className="aviso centrado">Cargando…</p>
  if (!puedeVer) {
    return (
      <section className="pagina">
        <h1>Muestras</h1>
        <p className="error" role="alert">Solo para investigadores y administradores</p>
      </section>
    )
  }

  return (
    <section className="pagina pagina--ancha">
      <h1>{esAdmin ? 'Todas las muestras' : 'Mis muestras'}</h1>

      {muestras.length > 0 && (
        <div className="filtros-muestras">
          <label>
            Río{' '}
            <select value={filtroRio} onChange={(e) => setFiltroRio(e.target.value)}>
              <option value="">Todos</option>
              {rios.map(([id, nombre]) => (
                <option key={id} value={String(id)}>{nombre}</option>
              ))}
            </select>
          </label>
          {esAdmin && (
            <label>
              Responsable{' '}
              <select value={filtroResp} onChange={(e) => setFiltroResp(e.target.value)}>
                <option value="">Todos</option>
                {responsables.map((r) => (
                  <option key={r} value={r}>{r}</option>
                ))}
              </select>
            </label>
          )}
          <span className="k">{visibles.length} muestra{visibles.length === 1 ? '' : 's'}</span>
          <button type="button" className="btn btn--sec btn--chico btn--auto" onClick={exportarCsv} disabled={!visibles.length}>
            {riosVisibles > 1 ? `Exportar CSV (${riosVisibles} archivos, uno por río)` : 'Exportar CSV'}
          </button>
        </div>
      )}

      {cargando && <p className="aviso">Cargando muestras…</p>}
      {error && <p className="error" role="alert">{error}</p>}
      {!cargando && !error && muestras.length === 0 && (
        <p className="aviso">{esAdmin ? 'Aún no hay muestras registradas.' : 'Aún no has registrado muestras.'}</p>
      )}

      {visibles.length > 0 && (
        <div className="tabla-wrap">
          <table className="tabla tabla--muestras">
            <thead>
              <tr>
                <th>Río</th>
                <th>Fecha</th>
                <th>Parámetro</th>
                <th>Valor</th>
                {esAdmin && <th>Responsable</th>}
                <th>Nota</th>
                <th>Acciones</th>
              </tr>
            </thead>
            <tbody>
              {visibles.map((m) =>
                editandoId === m.id ? (
                  <tr key={m.id} className="fila-editando">
                    <td>{m.rioNombre}</td>
                    <td title="La fecha no se puede editar">{fechaLocalCorta(m.fecha)}</td>
                    <td>
                      <input className="ed-param" aria-label="Parámetro" value={edicion.parametro} onChange={cambiar('parametro')} disabled={guardando} />
                    </td>
                    <td>
                      <div className="ed-valor-unidad">
                        <input className="ed-valor" aria-label="Valor" type="number" step="any" value={edicion.valor} onChange={cambiar('valor')} disabled={guardando} />
                        <input className="ed-unidad" aria-label="Unidad" placeholder="Unidad" value={edicion.unidad} onChange={cambiar('unidad')} disabled={guardando} />
                      </div>
                    </td>
                    {esAdmin && <td>{m.responsable || '—'}</td>}
                    <td>
                      <input className="ed-nota" aria-label="Nota" value={edicion.nota} onChange={cambiar('nota')} disabled={guardando} />
                    </td>
                    <td><div className="acciones-muestra">
                      <button type="button" className="btn btn--chico" onClick={() => guardarEdicion(m)} disabled={guardando}>
                        {guardando ? 'Guardando…' : 'Guardar'}
                      </button>
                      <button type="button" className="btn btn--chico btn--sec" onClick={() => setEditandoId(null)} disabled={guardando}>
                        Cancelar
                      </button>
                      {errorEdicion && <p className="error" role="alert">{errorEdicion}</p>}
                    </div></td>
                  </tr>
                ) : (
                  <tr key={m.id}>
                    <td>{m.rioNombre}</td>
                    <td>{fechaLocalCorta(m.fecha)}</td>
                    <td><strong>{m.parametro}</strong></td>
                    <td>{m.valor} {m.unidad || ''}</td>
                    {esAdmin && <td>{m.responsable || '—'}</td>}
                    <td>{m.nota || '—'}</td>
                    <td><div className="acciones-muestra">
                      <button type="button" className="btn btn--chico btn--sec" onClick={() => descargarMuestra(m, m.rioNombre)} title="Descargar solo esta muestra en CSV">
                        CSV
                      </button>
                      <button type="button" className="btn btn--chico btn--sec" onClick={() => empezarEdicion(m)} disabled={borrandoId === m.id}>
                        Editar
                      </button>
                      <button type="button" className="btn btn--chico btn--peligro" onClick={() => eliminar(m)} disabled={borrandoId === m.id}>
                        {borrandoId === m.id ? 'Eliminando…' : 'Eliminar'}
                      </button>
                    </div></td>
                  </tr>
                ),
              )}
            </tbody>
          </table>
        </div>
      )}
    </section>
  )
}
