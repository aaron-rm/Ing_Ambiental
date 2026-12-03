/**
 * @file Mapa.jsx
 * Página principal interactiva con mapa geográfico de Leaflet.
 * Presenta el catálogo de ríos con geometría GeoJSON, buscador predictivo,
 * puntos de referencia, selección de ríos, panel hidrológico lateral y registro de nuevos ríos.
 * Exporta el componente Mapa por defecto.
 */

import 'leaflet/dist/leaflet.css'
import L from 'leaflet'
import { Fragment, useCallback, useEffect, useRef, useState } from 'react'
import { CircleMarker, GeoJSON, MapContainer, TileLayer, Tooltip, useMap, useMapEvents, ZoomControl } from 'react-leaflet'
import { useNavigate } from 'react-router-dom'
import { api } from '../api.js'
import { CLAVES, guardar, invalidar, leer, modificar, pedirConCache, TIEMPOS } from '../cache.js'
import { useAuth } from '../auth.jsx'
import AgregarRio from '../components/AgregarRio.jsx'
import AyudaMapa from '../components/AyudaMapa.jsx'
import CarruselRios from '../components/CarruselRios.jsx'
import PanelRio from '../components/PanelRio.jsx'
import { visualRio } from '../estados.js'

const norm = (s) => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase()

// Mueve el mapa cuando cambia el destino (buscar un río o cargar el mapa).
function Enfocar({ destino }) {
  const map = useMap()
  useEffect(() => {
    if (!destino) return
    if (destino.bounds) map.fitBounds(destino.bounds, { padding: [48, 48], maxZoom: 14 })
    else if (destino.centro) map.flyTo(destino.centro, 13)
  }, [destino, map])
  return null
}

// Leaflet programa un setTimeout de 250 ms para cerrar la animación de zoom.
// Si se cambia de ruta antes de que termine, ese callback intenta mover un
// mapPane que ya fue eliminado y lanza «Cannot read properties of undefined
// (reading '_leaflet_pos')». Al desmontar se anula la animación pendiente.
function LimpiarAnimacion() {
  const map = useMap()
  useEffect(() => () => {
    map._animatingZoom = false
  }, [map])
  return null
}

// Invalida el tamaño de Leaflet cuando el contenedor cambia de dimensiones (al abrir/cerrar panel o redimensionar).
function RedimensionarMapa() {
  const map = useMap()
  useEffect(() => {
    const contenedor = map.getContainer()
    if (!contenedor || typeof ResizeObserver === 'undefined') return
    const ro = new ResizeObserver(() => {
      map.invalidateSize()
    })
    ro.observe(contenedor)
    return () => ro.disconnect()
  }, [map])
  return null
}

function ClicMapa({ agregando, onClic }) {
  useMapEvents({
    click(e) {
      if (!agregando) return
      const lat = Number(e.latlng.lat.toFixed(5))
      const lng = Number(e.latlng.lng.toFixed(5))
      onClic({ lat, lng })
    },
  })
  return null
}

/**
 * Vista principal con mapa de ríos interactivo y panel lateral de monitoreo.
 *
 * @returns {JSX.Element} Estructura completa del mapa y sus paneles asociados.
 */
export default function Mapa() {
  const { token, usuario } = useAuth()
  const esAdmin = usuario?.rol === 'ADMIN'
  const navigate = useNavigate()
  const [geo, setGeo] = useState(null)
  // Sube cuando llegan trazos nuevos del servidor, para que Leaflet redibuje las capas.
  const [geoVer, setGeoVer] = useState(0)
  const [rios, setRios] = useState([])
  const [errorCarga, setErrorCarga] = useState('')
  const [estados, setEstados] = useState({})
  const [sel, setSel] = useState(() => Number(new URLSearchParams(window.location.search).get('rio')) || null)
  const [destino, setDestino] = useState(null)
  const [consulta, setConsulta] = useState('')
  const [lista, setLista] = useState(false)
  const [ocupado, setOcupado] = useState(false)
  const [aviso, setAviso] = useState('')
  const [agregando, setAgregando] = useState(false)
  const [punto, setPunto] = useState(null)

  // Copia del estado para decidir, desde efectos, si un río ya se pidió sin volver a pedirlo.
  const estadosRef = useRef(estados)
  estadosRef.current = estados

  // El estado guardado en caché se muestra al instante y se refresca en segundo plano.
  // «cola»: consultas en segundo plano (ríos seguidos), de pocas en pocas; el río abierto va directo.
  const cargarEstado = useCallback(
    (rioId, forzar = false, cola = false) => {
      estadosRef.current = { ...estadosRef.current, [rioId]: { ...estadosRef.current[rioId], cargando: true } }
      setEstados((e) => ({ ...e, [rioId]: { ...e[rioId], cargando: true, error: '' } }))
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

  // Lista de ríos y trazos: se muestran desde la caché (si hay) y se refrescan en segundo plano.
  useEffect(() => {
    let activo = true
    let listaRios = null
    let mapa = null
    let encuadrado = false
    // El mapa se encuadra una sola vez, con los primeros datos disponibles; el refresco no lo mueve.
    const encuadrar = () => {
      if (encuadrado || !listaRios || !mapa) return
      encuadrado = true
      const inicial = Number(new URLSearchParams(window.location.search).get('rio')) || null
      const f = mapa.features?.find((x) => x.properties.rioId === inicial)
      const b = L.geoJSON(f ?? mapa).getBounds()
      // Sin río inicial se encuadran todos los ríos, también los que aún no tienen trazo
      // (por ejemplo, los de las estaciones del Canal recién registrados).
      if (!f) {
        for (const r of listaRios) {
          if (r.latitud != null && r.longitud != null) b.extend([r.latitud, r.longitud])
        }
      }
      if (b.isValid()) setDestino({ bounds: b })
      // No se consulta GEOGloWS para todos: solo los seguidos y el río que se seleccione.
    }
    const fallo = (e) => activo && setErrorCarga(e.message)
    pedirConCache(CLAVES.rios, '/api/rios', {
      tiempos: TIEMPOS.catalogo,
      alDato: (d) => {
        if (!activo) return
        listaRios = d
        setRios(d)
        // Los ríos ya consultados antes (en esta u otra visita) recuperan su color al instante,
        // en vez de volver a «Sin consultar» al regresar al mapa desde otra página.
        const guardados = {}
        for (const r of d) {
          const g = leer(CLAVES.estado(r.rioId), TIEMPOS.estado.max)
          if (g) guardados[r.rioId] = { dto: g.d, cargando: false, error: '' }
        }
        setEstados((e) => ({ ...guardados, ...e }))
        encuadrar()
      },
    }).catch(fallo)
    pedirConCache(CLAVES.mapa, '/api/rios/mapa', {
      tiempos: TIEMPOS.catalogo,
      alDato: (d) => {
        if (!activo) return
        mapa = d
        setGeo(d)
        setGeoVer((v) => v + 1)
        encuadrar()
      },
    }).catch(fallo)
    return () => {
      activo = false
    }
  }, [])

  // Con sesión, se cargan de entrada solo los ríos que el usuario sigue.
  useEffect(() => {
    if (!token) return
    let activo = true
    pedirConCache(CLAVES.seguidos, '/api/usuarios/me/rios', {
      tiempos: TIEMPOS.seguidos,
      token,
      alDato: (seguidos) => {
        if (!activo) return
        seguidos.forEach((r) => {
          if (!estadosRef.current[r.rioId]?.cargando) cargarEstado(r.rioId, false, true)
        })
      },
    }).catch(() => {
        // Sin la lista de seguidos, los ríos se consultan al tocarlos
      })
    return () => {
      activo = false
    }
  }, [token, cargarEstado])

  // El resto se consulta al seleccionarlo (en el mapa, el carrusel, la lista o el buscador).
  // Lo guardado se muestra al instante; solo se vuelve a pedir si ya no está fresco.
  useEffect(() => {
    if (sel != null) cargarEstado(sel)
  }, [sel, cargarEstado])

  const enfocarRio = (id) => {
    const f = geo?.features?.find((x) => x.properties.rioId === id)
    if (f) {
      const b = L.geoJSON(f).getBounds()
      if (b.isValid()) return setDestino({ bounds: b })
    }
    const r = rios.find((x) => x.rioId === id)
    if (r?.latitud != null) setDestino({ centro: [r.latitud, r.longitud] })
  }

  const elegir = (id, enfocar = false) => {
    setSel(id)
    setAgregando(false)
    setPunto(null)
    setAviso('')
    setLista(false)
    if (enfocar) enfocarRio(id)
  }

  const alternar = async (id) => {
    if (!token) {
      navigate(`/login?volver=${encodeURIComponent('/?rio=' + id)}`)
      return
    }
    const siguiendo = Boolean(estados[id]?.dto?.siguiendo)
    setOcupado(true)
    setAviso('')
    try {
      await api(`/api/usuarios/me/rios/${id}`, { method: siguiendo ? 'DELETE' : 'POST', token })
      setEstados((e) => ({ ...e, [id]: { ...e[id], dto: { ...e[id].dto, siguiendo: !siguiendo } } }))
      modificar(CLAVES.estado(id), (dto) => ({ ...dto, siguiendo: !siguiendo }))
      invalidar(CLAVES.seguidos)
    } catch (err) {
      setAviso(err.message)
    } finally {
      setOcupado(false)
    }
  }

  // Guarda el nuevo nombre y lo refleja en la lista, el mapa, el carrusel y el panel sin recargar.
  const renombrarRio = async (id, nombre) => {
    const actualizado = await api(`/api/rios/${id}`, { method: 'PATCH', body: { nombre }, token })
    const nuevo = actualizado?.nombre ?? nombre
    setRios((prev) => prev.map((r) => (r.rioId === id ? { ...r, nombre: nuevo } : r)))
    setGeo((prev) =>
      prev
        ? {
            ...prev,
            features: prev.features?.map((f) =>
              f.properties?.rioId === id ? { ...f, properties: { ...f.properties, nombre: nuevo } } : f,
            ),
          }
        : prev,
    )
    setEstados((e) => (e[id]?.dto ? { ...e, [id]: { ...e[id], dto: { ...e[id].dto, nombreRio: nuevo } } } : e))
    // Se actualiza también lo guardado para que el nombre nuevo aparezca en las demás páginas.
    modificar(CLAVES.rios, (l) => l.map((r) => (r.rioId === id ? { ...r, nombre: nuevo } : r)))
    modificar(CLAVES.mapa, (m) => ({
      ...m,
      features: m.features?.map((f) => (f.properties?.rioId === id ? { ...f, properties: { ...f.properties, nombre: nuevo } } : f)),
    }))
    modificar(CLAVES.seguidos, (l) => l.map((r) => (r.rioId === id ? { ...r, nombre: nuevo } : r)))
    modificar(CLAVES.estado(id), (dto) => ({ ...dto, nombreRio: nuevo }))
  }

  const eliminarRio = async () => {
    if (!sel) return
    if (!window.confirm(`¿Eliminar "${selRio?.nombre}"? Se borrarán también sus muestras y quienes lo siguen dejarán de verlo. No se puede deshacer.`)) {
      return
    }
    setOcupado(true)
    setAviso('')
    try {
      await api(`/api/admin/rios/${sel}`, { method: 'DELETE', token })
      const borrado = sel
      modificar(CLAVES.rios, (l) => l.filter((r) => r.rioId !== borrado))
      modificar(CLAVES.mapa, (m) => ({ ...m, features: m.features?.filter((f) => f.properties?.rioId !== borrado) ?? [] }))
      modificar(CLAVES.seguidos, (l) => l.filter((r) => r.rioId !== borrado))
      invalidar(CLAVES.estado(borrado))
      setRios((prev) => prev.filter((r) => r.rioId !== sel))
      setGeo((prev) => (prev ? { ...prev, features: prev.features?.filter((f) => f.properties?.rioId !== sel) ?? [] } : prev))
      setEstados((prev) => {
        const next = { ...prev }
        delete next[sel]
        return next
      })
      setSel(null)
    } catch (err) {
      setAviso(err.message)
    } finally {
      setOcupado(false)
    }
  }

  const sugerencias = rios.filter((r) => norm(r.nombre).includes(norm(consulta)))
  const selRio = rios.find((r) => r.rioId === sel)
  const est = sel ? estados[sel] : null

  return (
    <div className="mapa-layout">
      <div className="mapa-wrap">
        <div
          className="buscador"
          onBlur={(e) => !e.currentTarget.contains(e.relatedTarget) && setLista(false)}
        >
          <input
            type="search"
            placeholder="Buscar río..."
            aria-label="Buscar río"
            autoComplete="off"
            value={consulta}
            onChange={(e) => {
              setConsulta(e.target.value)
              setLista(true)
            }}
            onFocus={() => setLista(true)}
            onKeyDown={(e) => e.key === 'Escape' && setLista(false)}
          />
          {lista && sugerencias.length > 0 && (
            <ul className="sugerencias">
              {sugerencias.map((r) => (
                <li key={r.rioId}>
                  <button
                    type="button"
                    onClick={() => {
                      setConsulta(r.nombre)
                      elegir(r.rioId, true)
                    }}
                  >
                    {r.nombre}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>
        <button
          type="button"
          className="btn-agregar-rio"
          onClick={() => {
            setLista(false)
            if (!token) {
              navigate('/login?volver=/')
              return
            }
            setSel(null)
            setAgregando(true)
            setAviso('')
          }}
        >
          ＋ Agregar río
        </button>
        <CarruselRios rios={rios} estados={estados} sel={sel} onElegir={(id) => elegir(id, true)} />
        <AyudaMapa />
        {errorCarga && <p className="error error--mapa" role="alert">{errorCarga}</p>}

        <MapContainer center={[9.0, -79.5]} zoom={10} className="mapa" zoomControl={false}>
          <ZoomControl position="bottomright" />
          {/* Mosaicos de alta resolución (@2x, 512 px) de CARTO con datos de OpenStreetMap.
              Antes se estiraban mosaicos de 256 px a 512 px y el mapa se veía pixelado.
              Ahora cada imagen ya mide 512 px: los nombres se siguen viendo grandes, pero nítidos. */}
          <TileLayer
            attribution='&copy; colaboradores de <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> &copy; <a href="https://carto.com/attributions">CARTO</a>'
            url="https://{s}.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}@2x.png"
            subdomains="abcd"
            tileSize={512}
            zoomOffset={-1}
            minZoom={1}
            maxZoom={20}
          />
          <LimpiarAnimacion />
          <RedimensionarMapa />
          <Enfocar destino={destino} />
          <ClicMapa agregando={agregando} onClic={(p) => setPunto(p)} />
          {agregando && punto && (
            <CircleMarker
              center={[punto.lat, punto.lng]}
              radius={10}
              pathOptions={{ color: '#d97706', weight: 4, fillColor: '#fef3c7', fillOpacity: 0.95 }}
            >
              <Tooltip permanent>Punto elegido</Tooltip>
            </CircleMarker>
          )}
          {geo?.features?.map((f) => {
            const id = f.properties.rioId
            const v = visualRio(estados[id])
            const elegido = sel === id
            return (
              <Fragment key={`${id}-${geoVer}`}>
                <GeoJSON
                  key={`v-${id}-${v.trazo}-${elegido}`}
                  data={f}
                  interactive={false}
                  style={{ color: v.trazo, weight: elegido ? 8 : 5, opacity: elegido ? 0.95 : 0.8, fill: false, lineCap: 'round' }}
                />
                <GeoJSON
                  key={`h-${id}`}
                  data={f}
                  style={{ color: '#000000', weight: 28, opacity: 0.001, fill: false }}
                  eventHandlers={{
                    click: (e) => {
                      if (agregando) {
                        setPunto({ lat: Number(e.latlng.lat.toFixed(5)), lng: Number(e.latlng.lng.toFixed(5)) })
                      } else {
                        elegir(id)
                      }
                    },
                  }}
                >
                  <Tooltip sticky>{f.properties.nombre}</Tooltip>
                </GeoJSON>
              </Fragment>
            )
          })}
          {rios
            .filter((r) => r.latitud != null && r.longitud != null)
            .map((r) => (
              <CircleMarker
                key={`p-${r.rioId}`}
                center={[r.latitud, r.longitud]}
                radius={9}
                pathOptions={{ color: visualRio(estados[r.rioId]).trazo, weight: 4, fillColor: '#ffffff', fillOpacity: 1 }}
                eventHandlers={{
                  click: (e) => {
                    if (agregando) {
                      setPunto({ lat: Number(e.latlng.lat.toFixed(5)), lng: Number(e.latlng.lng.toFixed(5)) })
                    } else {
                      elegir(r.rioId)
                    }
                  },
                }}
              >
                <Tooltip>
                  {r.nombre}: punto de referencia del pronóstico (ubicación aproximada)
                  {r.reachId ? ` · tramo GEOGLOWS #${r.reachId}` : ''}
                </Tooltip>
              </CircleMarker>
            ))}
        </MapContainer>
        <div
          style={{ position: 'absolute', left: 12, bottom: 12, zIndex: 1000, background: '#fff', padding: '6px 10px', borderRadius: 8, fontSize: 12, boxShadow: '0 1px 6px rgba(0,0,0,.25)', display: 'flex', alignItems: 'center', gap: 6, maxWidth: 'calc(100% - 24px)' }}
        >
          <span aria-hidden="true" style={{ width: 12, height: 12, borderRadius: '50%', border: '3px solid #12302F', background: '#fff', display: 'inline-block', flexShrink: 0 }} />
          Punto de referencia del pronóstico (ubicación aproximada)
        </div>
      </div>

      <aside className={`panel ${sel || agregando ? 'panel--abierto' : ''} ${agregando ? 'panel--agregar' : ''}`} aria-label={agregando ? 'Agregar río' : 'Información del río'}>
        {agregando ? (
          <>
            <button
              type="button"
              className="panel__cerrar"
              aria-label="Cerrar panel"
              onClick={() => {
                setAgregando(false)
                setPunto(null)
              }}
            >
              ×
            </button>
            <AgregarRio
              punto={punto}
              onPuntoChange={setPunto}
              onCreado={async (nuevo) => {
                setRios((prev) => [...prev, nuevo])
                modificar(CLAVES.rios, (l) => [...l, nuevo])
                cargarEstado(nuevo.rioId)
                elegir(nuevo.rioId)
                if (nuevo?.latitud != null && nuevo?.longitud != null) {
                  setDestino({ centro: [nuevo.latitud, nuevo.longitud] })
                }
                try {
                  const mapa = await api('/api/rios/mapa')
                  guardar(CLAVES.mapa, mapa)
                  setGeo(mapa)
                  const f = mapa?.features?.find((x) => x.properties?.rioId === nuevo.rioId)
                  if (f) {
                    const b = L.geoJSON(f).getBounds()
                    if (b.isValid()) setDestino({ bounds: b })
                  }
                } catch {
                  // Si falla la petición, se queda como está
                }
              }}
              onCancelar={() => {
                setAgregando(false)
                setPunto(null)
              }}
            />
          </>
        ) : sel ? (
          <>
            <button type="button" className="panel__cerrar" aria-label="Cerrar panel" onClick={() => setSel(null)}>×</button>
            <PanelRio
              rioId={sel}
              nombre={selRio?.nombre ?? 'Río'}
              estado={est?.dto}
              cargando={est?.cargando}
              error={est?.error}
              onReintentar={() => cargarEstado(sel, true)}
              siguiendo={Boolean(est?.dto?.siguiendo)}
              ocupado={ocupado}
              onAlternar={() => alternar(sel)}
              mostrarPush={Boolean(token)}
              onRenombrar={(nombre) => renombrarRio(sel, nombre)}
            />
            {esAdmin && (
              <button type="button" className="btn btn--peligro btn--chico" style={{ display: 'block', margin: '12px auto 16px' }} disabled={ocupado} onClick={eliminarRio}>
                Eliminar río
              </button>
            )}
            {aviso && <p className="error panel__aviso" role="alert">{aviso}</p>}
          </>
        ) : null}
      </aside>
    </div>
  )
}
