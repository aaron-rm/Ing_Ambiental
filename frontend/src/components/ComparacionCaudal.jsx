/**
 * @file ComparacionCaudal.jsx
 * Compara el caudal simulado por GEOGLOWS con el caudal medido en la estación
 * del Canal de Panamá (portal AQUARIUS) más cercana al río.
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

/**
 * Tarjeta con el caudal simulado (GEOGLOWS) a un lado y el medido (AQUARIUS) al otro.
 *
 * @param {Object} props - Propiedades del componente.
 * @param {number|string} props.rioId - Identificador del río.
 * @param {number|null} props.simulado - Caudal actual simulado por GEOGLOWS en m³/s.
 * @returns {JSX.Element} Sección de comparación.
 */
export default function ComparacionCaudal({ rioId, simulado }) {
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

  const hayMedido = obs?.disponible && obs.caudalActual != null
  // Un aforo manual de hace semanas no sirve para comparar con el caudal simulado de hoy.
  const medidoReciente = hayMedido && obs.fechaUltimoDato
    && Date.now() - new Date(obs.fechaUltimoDato).getTime() < 24 * 3600 * 1000
  const diferencia = medidoReciente && simulado != null && obs.caudalActual > 0
    ? ((simulado - obs.caudalActual) / obs.caudalActual) * 100
    : null

  return (
    <section className="comparacion" aria-label="Caudal simulado y medido">
      <h3>Caudal: simulado vs. medido</h3>
      <div className="comparacion__cols">
        <div className="comparacion__col comparacion__col--sim">
          <p className="k">Simulado · GEOGLOWS</p>
          <p className="v">{fmt(simulado)} m³/s</p>
          <p className="k">Modelo hidrológico, punto de referencia del tramo.</p>
        </div>
        <div className="comparacion__col comparacion__col--obs">
          <p className="k">Medido · Canal de Panamá</p>
          {cargando ? (
            <p className="aviso">Consultando…</p>
          ) : hayMedido ? (
            <>
              <p className={medidoReciente ? 'v' : 'v v--chico'}>{fmt(obs.caudalActual)} m³/s</p>
              <p className="k">
                {obs.estacionNombre || obs.estacionId}
                {obs.distanciaKm != null ? ` · a ${fmt(obs.distanciaKm)} km` : ''}
                {obs.fechaUltimoDato ? ` · ${fechaHora(obs.fechaUltimoDato)}` : ''}
              </p>
            </>
          ) : (
            <>
              <p className="v v--chico">Sin dato</p>
              <p className="k">{error || obs?.advertencia || 'No hay medición disponible.'}</p>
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
      {hayMedido && obs.advertencia && <p className="k">{obs.advertencia}</p>}
      {obs?.umbrales && (
        <p className="k">
          Caudal de riesgo según lo medido ({obs.umbrales.anios} años, {obs.umbrales.periodo}): vigilancia{' '}
          {fmt(obs.umbrales.q2, 0)}, alerta {fmt(obs.umbrales.q5, 0)} y emergencia {fmt(obs.umbrales.q25, 0)} m³/s.
          {obs.nivelMedido && medidoReciente && (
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
      {hayMedido && (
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
