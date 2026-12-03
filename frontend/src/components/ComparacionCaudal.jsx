/**
 * @file ComparacionCaudal.jsx
 * Compara el caudal simulado por GEOGLOWS con el caudal medido. El medido sale de:
 * 1. la estación del Canal de Panamá (portal AQUARIUS) más cercana, si mide de forma continua;
 * 2. si no, la medición puntual más reciente: una muestra de «Caudal» subida en
 *    «Muestras y mediciones» o un aforo manual del Canal. Si tiene más de un día
 *    se muestra con su antigüedad y no se compara con el simulado de hoy.
 * Exporta el componente ComparacionCaudal por defecto.
 */

import { useEffect, useState } from 'react'
import { api } from '../api.js'
import { ESTADOS, fmt } from '../estados.js'

const formatoHora = new Intl.DateTimeFormat('es-PA', {
  timeZone: 'America/Panama',
  day: 'numeric',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
})

function fechaHora(iso) {
  if (!iso) return ''
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '' : formatoHora.format(d)
}

// Línea con la serie medida y una línea punteada con el valor simulado actual.
function SerieMedida({ serie, simulado }) {
  if (!serie?.length || serie.length < 2) return null
  const ancho = 360
  const alto = 90
  const tiempos = serie.map((p) => new Date(p.fecha).getTime())
  const t0 = Math.min(...tiempos)
  const t1 = Math.max(...tiempos)
  const valores = serie.map((p) => p.caudal)
  const maximo = Math.max(...valores, simulado ?? 0, 1) * 1.1
  const x = (t) => (t1 === t0 ? 0 : ((t - t0) / (t1 - t0)) * ancho)
  const y = (v) => alto - (v / maximo) * alto
  const puntos = serie.map((p, i) => `${x(tiempos[i]).toFixed(1)},${y(p.caudal).toFixed(1)}`).join(' ')
  return (
    <svg className="pronostico" viewBox={`0 0 ${ancho} ${alto + 18}`} role="img"
      aria-label="Caudal medido en los últimos días comparado con el simulado">
      {simulado != null && (
        <line x1="0" x2={ancho} y1={y(simulado)} y2={y(simulado)} stroke="#7A5BB5" strokeWidth="1.5" strokeDasharray="5 4" />
      )}
      <polyline points={puntos} fill="none" stroke="#1F7A5C" strokeWidth="2" />
      <text x="0" y={alto + 14} fontSize="10" fill="#51605F">{fechaHora(serie[0].fecha)}</text>
      <text x={ancho} y={alto + 14} fontSize="10" fill="#51605F" textAnchor="end">{fechaHora(serie[serie.length - 1].fecha)}</text>
    </svg>
  )
}

const UN_DIA = 24 * 3600 * 1000

// Factor para pasar la unidad de una muestra a m³/s (null si no es una unidad de caudal).
function factorM3s(unidad) {
  const u = String(unidad ?? '').toLowerCase().replace(/\s+/g, '').replace('³', '3')
  if (u === '' || u === 'm3/s' || u === 'm3s-1' || u === 'cms') return 1
  if (u === 'l/s' || u === 'lps') return 0.001
  return null
}

const esCaudal = (parametro) =>
  String(parametro ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().includes('caudal')

/** Muestra de caudal más reciente del río, en m³/s, o null. */
function ultimaMuestraCaudal(muestras) {
  let mejor = null
  for (const m of muestras ?? []) {
    const f = factorM3s(m.unidad)
    const t = new Date(m.fecha).getTime()
    if (!esCaudal(m.parametro) || f == null || Number.isNaN(t)) continue
    if (!mejor || t > mejor.t) mejor = { t, caudal: m.valor * f, fecha: m.fecha, responsable: m.responsable }
  }
  return mejor
}

function antiguedad(ms) {
  const h = Math.floor(ms / 3600000)
  if (h < 1) return 'hace menos de 1 h'
  if (h < 24) return `hace ${h} h`
  const d = Math.floor(h / 24)
  return d === 1 ? 'hace 1 día' : `hace ${d} días`
}

/**
 * Tarjeta con el caudal simulado (GEOGLOWS) a un lado y el medido al otro.
 *
 * @param {Object} props - Propiedades del componente.
 * @param {number|string} props.rioId - Identificador del río.
 * @param {number|null} props.simulado - Caudal actual simulado por GEOGLOWS en m³/s.
 * @param {Array<Object>} [props.muestras] - Muestras del río (se usan las de «Caudal»).
 * @returns {JSX.Element} Sección de comparación.
 */
export default function ComparacionCaudal({ rioId, simulado, muestras }) {
  const [obs, setObs] = useState(null)
  const [cargando, setCargando] = useState(true)
  const [error, setError] = useState('')

  useEffect(() => {
    // El componente se monta con key=rioId, así que el estado inicial ya está limpio.
    let vigente = true
    api(`/api/rios/${rioId}/caudal-observado`)
      .then((r) => vigente && setObs(r))
      .catch((e) => vigente && setError(e.message || 'No se pudo consultar el caudal medido.'))
      .finally(() => vigente && setCargando(false))
    return () => {
      vigente = false
    }
  }, [rioId])

  const ahora = Date.now()
  const hayCanal = obs?.disponible && obs.caudalActual != null
  const tCanal = hayCanal && obs.fechaUltimoDato ? new Date(obs.fechaUltimoDato).getTime() : NaN
  // Estación con datos de las últimas 24 h: medición continua, comparable con el simulado de hoy.
  const continuo = hayCanal && ahora - tCanal < UN_DIA

  // Sin medición continua se usa la medición puntual más reciente (muestra subida o aforo del Canal).
  let medido = null
  if (continuo) {
    medido = { tipo: 'canal', caudal: obs.caudalActual, t: tCanal }
  } else {
    const muestra = ultimaMuestraCaudal(muestras)
    const aforo = hayCanal && !Number.isNaN(tCanal) ? { tipo: 'aforo', caudal: obs.caudalActual, t: tCanal } : null
    const deMuestra = muestra ? { tipo: 'muestra', ...muestra } : null
    medido = deMuestra && (!aforo || deMuestra.t >= aforo.t) ? deMuestra : aforo
  }
  const reciente = medido && ahora - medido.t < UN_DIA
  const diferencia = reciente && simulado != null && medido.caudal > 0
    ? ((simulado - medido.caudal) / medido.caudal) * 100
    : null

  const titulo = !medido
    ? ''
    : medido.tipo === 'canal'
      ? 'Medido · Canal de Panamá'
      : medido.tipo === 'aforo'
        ? 'Último aforo manual · Canal de Panamá'
        : 'Última muestra de caudal'
  const origen = !medido
    ? ''
    : medido.tipo === 'muestra'
      ? `Subida por ${medido.responsable || 'un investigador'} · ${fechaHora(medido.fecha)}`
      : `${obs.estacionNombre || obs.estacionId}${obs.distanciaKm != null ? ` · a ${fmt(obs.distanciaKm)} km` : ''} · ${fechaHora(obs.fechaUltimoDato)}`

  // Mientras se consulta, o si no hay ninguna medición, no se muestra una columna vacía.
  if (!cargando && !medido) {
    return (
      <section className="comparacion comparacion--vacia" aria-label="Caudal medido">
        <p className="k">
          <strong>Sin caudal medido para este río.</strong> No hay estación del Canal a menos de 15 km ni muestras de
          «Caudal». Un investigador puede registrar una en «Muestras y mediciones» (parámetro Caudal, unidad m³/s) y
          aparecerá aquí junto al simulado.
          {error ? ` (${error})` : ''}
        </p>
      </section>
    )
  }

  return (
    <section className="comparacion" aria-label="Caudal simulado y medido">
      <h3>Caudal: simulado vs. medido</h3>
      <div className="comparacion__cols">
        <div className="comparacion__col comparacion__col--sim">
          <p className="k">Simulado · GEOGLOWS</p>
          <p className="v">{fmt(simulado)} m³/s</p>
          <p className="k">Modelo hidrológico, hoy, en el punto de referencia del tramo.</p>
        </div>
        <div className="comparacion__col comparacion__col--obs">
          {cargando ? (
            <>
              <p className="k">Medido</p>
              <p className="aviso">Consultando…</p>
            </>
          ) : (
            <>
              <p className="k">{titulo}</p>
              <p className={reciente ? 'v' : 'v v--chico'}>{fmt(medido.caudal)} m³/s</p>
              <p className="k">
                {!reciente && <strong>{antiguedad(ahora - medido.t)}</strong>}
                {!reciente && ' · '}
                {origen}
              </p>
            </>
          )}
        </div>
      </div>
      {diferencia != null && (
        <p className="k">
          El modelo está {fmt(Math.abs(diferencia), 0)} %{' '}
          {diferencia >= 0 ? 'por encima' : 'por debajo'} de lo medido.
        </p>
      )}
      {medido && !reciente && (
        <p className="k comparacion__nota">
          Es una medición de un solo momento, no el caudal de hoy, así que no se compara con el simulado.
        </p>
      )}
      {obs?.umbrales && (
        <p className="k">
          Caudal de riesgo según lo medido ({obs.umbrales.anios} años, {obs.umbrales.periodo}): vigilancia{' '}
          {fmt(obs.umbrales.q2, 0)}, alerta {fmt(obs.umbrales.q5, 0)} y emergencia {fmt(obs.umbrales.q25, 0)} m³/s.
          {obs.nivelMedido && continuo && (
            <>
              {' '}Con lo medido ahora:{' '}
              <strong style={{ color: (ESTADOS[obs.nivelMedido] ?? ESTADOS.NORMAL).color }}>
                {(ESTADOS[obs.nivelMedido] ?? ESTADOS.NORMAL).etiqueta}
              </strong>
              .
            </>
          )}
        </p>
      )}
      {/* La línea solo tiene sentido con medición continua; con aforos sueltos confundía. */}
      {continuo && medido.tipo === 'canal' && (
        <>
          <SerieMedida serie={obs.serie} simulado={simulado} />
          <p className="k comparacion__leyenda">
            <span className="comparacion__marca comparacion__marca--obs" /> medido{' '}
            <span className="comparacion__marca comparacion__marca--sim" /> simulado actual
          </p>
        </>
      )}
    </section>
  )
}
