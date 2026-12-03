/**
 * @file Muestras.jsx
 * Componente para listar, editar, eliminar, registrar individualmente y cargar por archivo CSV muestras ambientales y mediciones de un río.
 * Exporta el componente Muestras por defecto.
 */

import { useCallback, useEffect, useState } from 'react'
import { api } from '../api.js'
import { useAuth } from '../auth.jsx'
import { aCsv, CABECERA_MUESTRAS, descargarCsv, descargarMuestra, hoyIso, leerCsv, nombreArchivo, SEPARADOR } from '../csv.js'

function ahoraLocal() {
  const d = new Date()
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset())
  return d.toISOString().slice(0, 16)
}

function fechaLocalCorta(iso) {
  if (!iso) return ''
  try {
    const d = new Date(iso)
    return d.toLocaleDateString(undefined, {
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
 * Sección de visualización y captura de muestras de calidad de agua o mediciones de campo de un río.
 *
 * @param {Object} props - Propiedades del componente.
 * @param {number|string} props.rioId - Identificador único del río en la base de datos.
 * @param {string} [props.nombre] - Nombre del río, para el archivo exportado.
 * @param {(muestras: Array<Object>) => void} [props.onMuestras] - Recibe la lista cada vez que cambia.
 * @returns {JSX.Element} Sección con tabla de muestras históricas y formularios de registro/subida.
 */
export default function Muestras({ rioId, nombre, onMuestras }) {
  const { usuario, token } = useAuth()
  const [muestras, setMuestras] = useState([])
  const [cargando, setCargando] = useState(true)
  const [error, setError] = useState('')

  // Formulario manual
  const [fecha, setFecha] = useState(ahoraLocal)
  const [parametro, setParametro] = useState('')
  const [valor, setValor] = useState('')
  const [unidad, setUnidad] = useState('')
  const [nota, setNota] = useState('')
  const [guardando, setGuardando] = useState(false)
  const [errorForm, setErrorForm] = useState('')

  // CSV
  const [subiendoCsv, setSubiendoCsv] = useState(false)
  const [msgCsv, setMsgCsv] = useState('')
  const [errorCsv, setErrorCsv] = useState('')

  // Edición en la tabla (la fecha no se edita)
  const [editandoId, setEditandoId] = useState(null)
  const [edicion, setEdicion] = useState({ parametro: '', valor: '', unidad: '', nota: '' })
  const [guardandoEdicion, setGuardandoEdicion] = useState(false)
  const [errorEdicion, setErrorEdicion] = useState('')
  const [borrandoId, setBorrandoId] = useState(null)

  const puedeEditar = usuario?.rol === 'ADMIN' || usuario?.rol === 'INVESTIGADOR'

  // El panel usa la última muestra de caudal en la tarjeta «Caudal: simulado vs. medido».
  useEffect(() => {
    onMuestras?.(muestras)
  }, [muestras, onMuestras])

  // Mismo formato que la subida: el archivo exportado se puede volver a subir sin cambios.
  const exportarCsv = () => {
    const filas = muestras.map((m) => [m.fecha, m.parametro, m.valor, m.unidad, m.nota])
    descargarCsv(`muestras_${nombreArchivo(nombre)}_${hoyIso()}.csv`, aCsv(CABECERA_MUESTRAS, filas))
  }

  const cargarMuestras = useCallback(() => {
    if (!rioId) return
    setCargando(true)
    setError('')
    api(`/api/rios/${rioId}/muestras`)
      .then((data) => {
        setMuestras(Array.isArray(data) ? data : [])
      })
      .catch((err) => {
        setError(err.message || 'Error al cargar muestras')
      })
      .finally(() => {
        setCargando(false)
      })
  }, [rioId])

  useEffect(() => {
    let activo = true
    if (!rioId) return
    setCargando(true)
    setError('')
    api(`/api/rios/${rioId}/muestras`)
      .then((data) => {
        if (!activo) return
        setMuestras(Array.isArray(data) ? data : [])
      })
      .catch((err) => {
        if (!activo) return
        setError(err.message || 'Error al cargar muestras')
      })
      .finally(() => {
        if (activo) setCargando(false)
      })
    return () => {
      activo = false
    }
  }, [rioId])

  const guardarMuestra = async (e) => {
    e.preventDefault()
    if (!parametro.trim() || valor === '') {
      setErrorForm('Indica el parámetro y el valor.')
      return
    }
    const valNum = Number(valor)
    if (isNaN(valNum)) {
      setErrorForm('El valor debe ser un número válido.')
      return
    }

    setGuardando(true)
    setErrorForm('')
    try {
      await api(`/api/rios/${rioId}/muestras`, {
        method: 'POST',
        token,
        body: {
          fecha: fecha || ahoraLocal(),
          parametro: parametro.trim(),
          valor: valNum,
          unidad: unidad.trim() || undefined,
          nota: nota.trim() || undefined,
        },
      })
      setParametro('')
      setValor('')
      setUnidad('')
      setNota('')
      setFecha(ahoraLocal())
      cargarMuestras()
    } catch (err) {
      setErrorForm(err.message || 'Error al registrar muestra')
    } finally {
      setGuardando(false)
    }
  }

  const empezarEdicion = (m) => {
    setEditandoId(m.id)
    setEdicion({
      parametro: m.parametro ?? '',
      valor: String(m.valor ?? ''),
      unidad: m.unidad ?? '',
      nota: m.nota ?? '',
    })
    setErrorEdicion('')
  }

  const cancelarEdicion = () => {
    setEditandoId(null)
    setErrorEdicion('')
  }

  const guardarEdicion = async (id) => {
    if (!edicion.parametro.trim() || edicion.valor === '') {
      setErrorEdicion('Indica el parámetro y el valor.')
      return
    }
    const valNum = Number(edicion.valor)
    if (isNaN(valNum)) {
      setErrorEdicion('El valor debe ser un número válido.')
      return
    }
    setGuardandoEdicion(true)
    setErrorEdicion('')
    try {
      const actualizada = await api(`/api/rios/${rioId}/muestras/${id}`, {
        method: 'PUT',
        token,
        body: {
          parametro: edicion.parametro.trim(),
          valor: valNum,
          unidad: edicion.unidad.trim() || undefined,
          nota: edicion.nota.trim() || undefined,
        },
      })
      setMuestras((prev) => prev.map((m) => (m.id === id ? actualizada : m)))
      setEditandoId(null)
    } catch (err) {
      setErrorEdicion(err.message || 'Error al editar la muestra')
    } finally {
      setGuardandoEdicion(false)
    }
  }

  const eliminarMuestra = async (m) => {
    if (!window.confirm(`¿Eliminar la muestra de ${m.parametro} (${fechaLocalCorta(m.fecha)})?`)) return
    setBorrandoId(m.id)
    setError('')
    try {
      await api(`/api/rios/${rioId}/muestras/${m.id}`, { method: 'DELETE', token })
      setMuestras((prev) => prev.filter((x) => x.id !== m.id))
      if (editandoId === m.id) setEditandoId(null)
    } catch (err) {
      setError(err.message || 'Error al eliminar la muestra')
    } finally {
      setBorrandoId(null)
    }
  }

  const cambiarEdicion = (campo) => (e) => setEdicion((prev) => ({ ...prev, [campo]: e.target.value }))

  const subirCsv = async (e) => {
    const input = e.target
    const file = input?.files?.[0]
    if (!file) return
    setSubiendoCsv(true)
    setMsgCsv('')
    setErrorCsv('')
    try {
      const texto = await leerCsv(file)
      const resp = await api(`/api/rios/${rioId}/muestras/csv`, {
        method: 'POST',
        token,
        raw: texto,
        contentType: 'text/csv; charset=utf-8',
      })
      const n = resp?.insertadas ?? resp
      setMsgCsv(`${n} muestra${n === 1 ? '' : 's'} guardada${n === 1 ? '' : 's'}`)
      cargarMuestras()
    } catch (err) {
      setErrorCsv(err.message || 'Error al procesar el archivo CSV')
    } finally {
      if (input) input.value = ''
      setSubiendoCsv(false)
    }
  }

  const descargarPlantilla = (e) => {
    e.preventDefault()
    // Mismo formato que la exportación: «;», UTF-8 con BOM; se abre en columnas en Excel.
    const filas = [
      ['2026-11-24T12:00:00Z', 'pH', 7.2, '', 'Muestra en puente'],
      ['2026-11-24T12:00:00Z', 'Caudal', 12.5, 'm³/s', 'Estación hidrológica'],
    ]
    descargarCsv(`plantilla_muestras_rio_${rioId}.csv`, aCsv(CABECERA_MUESTRAS, filas))
  }

  return (
    <section className="muestras-seccion">
      <h3 className="muestras-titulo">Muestras y mediciones</h3>

      {cargando && <p className="aviso">Cargando muestras…</p>}
      {error && <p className="error" role="alert">{error}</p>}

      {!cargando && muestras.length === 0 && !error && (
        <p className="aviso">Aún no hay muestras registradas.</p>
      )}

      {muestras.length > 0 && (
        <button type="button" className="btn btn--sec btn--chico btn--auto" onClick={exportarCsv}>
          Exportar CSV ({muestras.length})
        </button>
      )}

      {muestras.length > 0 && (
        <div className="tabla-wrap">
          <table className="tabla tabla--muestras">
            <thead>
              <tr>
                <th>Fecha</th>
                <th>Parámetro</th>
                <th>Valor</th>
                <th>Responsable</th>
                <th>Nota</th>
                <th>Acciones</th>
              </tr>
            </thead>
            <tbody>
              {muestras.map((m) => (
                editandoId === m.id ? (
                  <tr key={m.id} className="fila-editando">
                    <td title="La fecha no se puede editar">{fechaLocalCorta(m.fecha)}</td>
                    <td>
                      <input
                        className="ed-param"
                        aria-label="Parámetro"
                        list="params-sug"
                        value={edicion.parametro}
                        onChange={cambiarEdicion('parametro')}
                        disabled={guardandoEdicion}
                      />
                    </td>
                    <td>
                      <div className="ed-valor-unidad">
                      <input
                        className="ed-valor"
                        aria-label="Valor"
                        type="number"
                        step="any"
                        value={edicion.valor}
                        onChange={cambiarEdicion('valor')}
                        disabled={guardandoEdicion}
                      />
                      <input
                        className="ed-unidad"
                        aria-label="Unidad"
                        list="unidades-sug"
                        placeholder="Unidad"
                        value={edicion.unidad}
                        onChange={cambiarEdicion('unidad')}
                        disabled={guardandoEdicion}
                      />
                      </div>
                    </td>
                    <td>{m.responsable || '—'}</td>
                    <td>
                      <input
                        className="ed-nota"
                        aria-label="Nota"
                        value={edicion.nota}
                        onChange={cambiarEdicion('nota')}
                        disabled={guardandoEdicion}
                      />
                    </td>
                    <td><div className="acciones-muestra">
                      <button type="button" className="btn btn--chico" onClick={() => guardarEdicion(m.id)} disabled={guardandoEdicion}>
                        {guardandoEdicion ? 'Guardando…' : 'Guardar'}
                      </button>
                      <button type="button" className="btn btn--chico btn--sec" onClick={cancelarEdicion} disabled={guardandoEdicion}>
                        Cancelar
                      </button>
                      {errorEdicion && <p className="error" role="alert">{errorEdicion}</p>}
                    </div></td>
                  </tr>
                ) : (
                  <tr key={m.id}>
                    <td>{fechaLocalCorta(m.fecha)}</td>
                    <td><strong>{m.parametro}</strong></td>
                    <td>{m.valor} {m.unidad || ''}</td>
                    <td>{m.responsable || '—'}</td>
                    <td>{m.nota || '—'}</td>
                    <td><div className="acciones-muestra">
                      <button type="button" className="btn btn--chico btn--sec" onClick={() => descargarMuestra(m, nombre)} title="Descargar solo esta muestra en CSV">
                        CSV
                      </button>
                      {puedeEditar && (
                        <>
                          <button type="button" className="btn btn--chico btn--sec" onClick={() => empezarEdicion(m)} disabled={borrandoId === m.id}>
                            Editar
                          </button>
                          <button type="button" className="btn btn--chico btn--peligro" onClick={() => eliminarMuestra(m)} disabled={borrandoId === m.id}>
                            {borrandoId === m.id ? 'Eliminando…' : 'Eliminar'}
                          </button>
                        </>
                      )}
                    </div></td>
                  </tr>
                )
              ))}
            </tbody>
          </table>
        </div>
      )}

      {puedeEditar && (
        <div className="muestras-edicion">
          <h4 style={{ margin: '14px 0 6px', fontSize: 15 }}>Registrar muestra</h4>
          <form className="form-muestra" onSubmit={guardarMuestra}>
            <div className="form-fila">
              <div className="campo">
                <label htmlFor={`m-fecha-${rioId}`}>Fecha y hora</label>
                <input
                  id={`m-fecha-${rioId}`}
                  type="datetime-local"
                  value={fecha}
                  onChange={(e) => setFecha(e.target.value)}
                  disabled={guardando}
                  required
                />
              </div>
              <div className="campo">
                <label htmlFor={`m-param-${rioId}`}>Parámetro</label>
                <input
                  id={`m-param-${rioId}`}
                  list="params-sug"
                  placeholder="Parámetro"
                  value={parametro}
                  onChange={(e) => setParametro(e.target.value)}
                  disabled={guardando}
                  required
                />
                <datalist id="params-sug">
                  <option value="Caudal" />
                  <option value="Nivel" />
                  <option value="pH" />
                  <option value="Turbidez" />
                  <option value="Oxígeno disuelto" />
                  <option value="Temperatura" />
                  <option value="Conductividad" />
                  <option value="Coliformes" />
                </datalist>
              </div>
            </div>

            <div className="form-fila">
              <div className="campo">
                <label htmlFor={`m-valor-${rioId}`}>Valor</label>
                <input
                  id={`m-valor-${rioId}`}
                  type="number"
                  step="any"
                  placeholder="Valor"
                  value={valor}
                  onChange={(e) => setValor(e.target.value)}
                  disabled={guardando}
                  required
                />
              </div>
              <div className="campo">
                <label htmlFor={`m-unidad-${rioId}`}>Unidad</label>
                <input
                  id={`m-unidad-${rioId}`}
                  list="unidades-sug"
                  placeholder="Unidad (opcional)"
                  value={unidad}
                  onChange={(e) => setUnidad(e.target.value)}
                  disabled={guardando}
                />
                <datalist id="unidades-sug">
                  <option value="m³/s" />
                  <option value="m" />
                  <option value="NTU" />
                  <option value="mg/L" />
                  <option value="°C" />
                  <option value="µS/cm" />
                  <option value="NMP/100mL" />
                </datalist>
              </div>
            </div>

            <div className="campo">
              <label htmlFor={`m-nota-${rioId}`}>Nota</label>
              <input
                id={`m-nota-${rioId}`}
                type="text"
                placeholder="Observaciones (opcional)"
                value={nota}
                onChange={(e) => setNota(e.target.value)}
                disabled={guardando}
              />
            </div>

            {errorForm && <p className="error" role="alert">{errorForm}</p>}

            <button type="submit" className="btn btn--chico" disabled={guardando}>
              {guardando ? 'Guardando…' : 'Guardar muestra'}
            </button>
          </form>

          <div className="subir-csv-wrap" style={{ marginTop: 14 }}>
            <h4 style={{ margin: '0 0 6px', fontSize: 15 }}>Subir CSV</h4>
            <input
              type="file"
              accept=".csv,text/csv"
              onChange={subirCsv}
              disabled={subiendoCsv}
            />
            {subiendoCsv && <p className="aviso">Procesando archivo CSV…</p>}
            {msgCsv && <p className="aviso" role="status">{msgCsv}</p>}
            {errorCsv && <p className="error" role="alert" style={{ whiteSpace: 'pre-wrap' }}>{errorCsv}</p>}

            <p className="k" style={{ marginTop: 8 }}>
              Cabecera esperada: <code>{CABECERA_MUESTRAS.join(SEPARADOR)}</code> (separado por «;»; también se acepta «,») ·{' '}
              <a href="#descargar" onClick={descargarPlantilla}>Descargar plantilla</a>
            </p>
          </div>
        </div>
      )}
    </section>
  )
}
