/**
 * @file cache.js
 * Caché de respuestas de la API en localStorage (con copia en memoria).
 *
 * Sigue el patrón «stale-while-revalidate»: lo guardado se muestra al instante
 * y, si ya no está fresco, se vuelve a pedir en segundo plano. Así los ríos, sus
 * trazos y su estado no se vuelven a cargar desde cero al cambiar de pestaña de
 * la app ni al recargar la página.
 *
 * Cada entrada guarda la fecha en que se obtuvo. Las claves llevan la versión
 * del formato: al cambiarla, las entradas antiguas se descartan solas.
 */

import { api } from './api.js'

const VERSION = 'v1'
const PREFIJO = `rios_cache_${VERSION}:`
// Una sola respuesta más grande que esto se guarda solo en memoria (no en localStorage).
const MAX_BYTES = 2_000_000

const MIN = 60_000
const HORA = 60 * MIN

/**
 * Tiempos por tipo de dato.
 * - fresco: durante ese tiempo no se vuelve a pedir al servidor.
 * - max: pasado ese tiempo lo guardado ya no se muestra; se espera la respuesta nueva.
 */
export const TIEMPOS = {
  catalogo: { fresco: 10 * MIN, max: 7 * 24 * HORA }, // lista de ríos y trazos del mapa
  estado: { fresco: 5 * MIN, max: 6 * HORA }, // estado y pronóstico de un río
  seguidos: { fresco: 1 * MIN, max: 24 * HORA }, // ríos que sigue el usuario
}

/** Claves de la caché, para leerlas y actualizarlas desde varias páginas. */
export const CLAVES = {
  rios: 'rios',
  mapa: 'mapa',
  seguidos: 'seguidos',
  estado: (rioId) => `estado:${rioId}`,
}

const memoria = new Map()

function almacen() {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

// Al cargar el módulo se borran las entradas de versiones anteriores del formato.
;(() => {
  const ls = almacen()
  if (!ls) return
  try {
    for (let i = ls.length - 1; i >= 0; i--) {
      const k = ls.key(i)
      if (k?.startsWith('rios_cache_') && !k.startsWith(PREFIJO)) ls.removeItem(k)
    }
  } catch {
    // Sin acceso a localStorage la caché funciona solo en memoria
  }
})()

/**
 * Devuelve la entrada guardada ({ t, d }) o null si no existe o ya caducó.
 *
 * @param {string} clave - Clave de la caché.
 * @param {number} [max] - Antigüedad máxima aceptada en milisegundos.
 * @returns {{t: number, d: *}|null}
 */
export function leer(clave, max = Infinity) {
  let entrada = memoria.get(clave)
  if (!entrada) {
    try {
      const txt = almacen()?.getItem(PREFIJO + clave)
      if (txt) {
        entrada = JSON.parse(txt)
        memoria.set(clave, entrada)
      }
    } catch {
      entrada = null
    }
  }
  if (!entrada || Date.now() - entrada.t > max) return null
  return entrada
}

// Borra las entradas más antiguas de la caché para hacer sitio.
function liberarEspacio(ls, excepto) {
  const entradas = []
  for (let i = 0; i < ls.length; i++) {
    const k = ls.key(i)
    if (!k?.startsWith(PREFIJO) || k === excepto) continue
    let t = 0
    try {
      t = JSON.parse(ls.getItem(k))?.t ?? 0
    } catch {
      t = 0
    }
    entradas.push([k, t])
  }
  entradas.sort((a, b) => a[1] - b[1])
  // Se libera la mitad más antigua (al menos una).
  entradas.slice(0, Math.max(1, Math.ceil(entradas.length / 2))).forEach(([k]) => ls.removeItem(k))
  return entradas.length > 0
}

/**
 * Guarda un dato en la caché. Si no cabe en localStorage, queda solo en memoria.
 *
 * @param {string} clave - Clave de la caché.
 * @param {*} datos - Dato serializable a JSON.
 */
export function guardar(clave, datos) {
  const entrada = { t: Date.now(), d: datos }
  memoria.set(clave, entrada)
  const ls = almacen()
  if (!ls) return
  let txt
  try {
    txt = JSON.stringify(entrada)
  } catch {
    return
  }
  if (txt.length * 2 > MAX_BYTES) {
    // Demasiado grande: se evita llenar localStorage; queda en memoria esta sesión.
    try {
      ls.removeItem(PREFIJO + clave)
    } catch {
      // nada
    }
    return
  }
  try {
    ls.setItem(PREFIJO + clave, txt)
  } catch {
    // Probablemente sin espacio: se libera lo más antiguo y se intenta una vez más.
    try {
      if (liberarEspacio(ls, PREFIJO + clave)) ls.setItem(PREFIJO + clave, txt)
    } catch {
      // Sigue sin caber: queda solo en memoria
    }
  }
}

/**
 * Modifica un dato ya guardado sin cambiar su fecha (por ejemplo, tras renombrar un río).
 *
 * @param {string} clave - Clave de la caché.
 * @param {(d: *) => *} cambio - Recibe el dato actual y devuelve el nuevo.
 */
export function modificar(clave, cambio) {
  const entrada = leer(clave)
  if (!entrada) return
  const t = entrada.t
  guardar(clave, cambio(entrada.d))
  const nueva = memoria.get(clave)
  if (nueva) nueva.t = t
}

/**
 * Borra una entrada (o todas las que empiezan por el prefijo si termina en «:»).
 *
 * @param {string} clave - Clave o prefijo.
 */
export function invalidar(clave) {
  const esPrefijo = clave.endsWith(':')
  for (const k of [...memoria.keys()]) {
    if (esPrefijo ? k.startsWith(clave) : k === clave) memoria.delete(k)
  }
  const ls = almacen()
  if (!ls) return
  try {
    for (let i = ls.length - 1; i >= 0; i--) {
      const k = ls.key(i)
      if (!k?.startsWith(PREFIJO)) continue
      const propia = k.slice(PREFIJO.length)
      if (esPrefijo ? propia.startsWith(clave) : propia === clave) ls.removeItem(k)
    }
  } catch {
    // nada
  }
}

/** Borra toda la caché (al entrar o cerrar sesión). */
export function limpiarCache() {
  memoria.clear()
  const ls = almacen()
  if (!ls) return
  try {
    for (let i = ls.length - 1; i >= 0; i--) {
      const k = ls.key(i)
      if (k?.startsWith('rios_cache_')) ls.removeItem(k)
    }
  } catch {
    // nada
  }
}

// Cola para las consultas en segundo plano (ríos seguidos): como mucho 2 a la vez.
// El backend consulta GEOGloWS de una en una; si el navegador lanza 10 pedidos juntos,
// los últimos esperan tanto que el túnel o el proxy los corta y esos ríos quedan sin datos.
// El río que el usuario abre no pasa por la cola, así que no espera detrás de los demás.
const MAX_EN_COLA = 2
let activos = 0
const pendientes = []

function enCola(tarea) {
  return new Promise((resolve, reject) => {
    const correr = () => {
      activos++
      tarea()
        .then(resolve, reject)
        .finally(() => {
          activos--
          pendientes.shift()?.()
        })
    }
    if (activos < MAX_EN_COLA) correr()
    else pendientes.push(correr)
  })
}

/**
 * Pide un recurso con caché «stale-while-revalidate».
 *
 * Si hay un dato guardado y vigente, se entrega al instante con `alDato(dato, true)`.
 * Si no está fresco (o no hay), se pide al servidor; cuando llega se guarda y se
 * entrega con `alDato(dato, false)`, salvo que sea idéntico a lo ya mostrado.
 *
 * @param {string} clave - Clave de la caché.
 * @param {string} path - Ruta de la API.
 * @param {Object} opciones
 * @param {{fresco: number, max: number}} opciones.tiempos - Tiempos de vigencia.
 * @param {string} [opciones.token] - Token JWT.
 * @param {(dato: *, deCache: boolean) => void} opciones.alDato - Recibe cada dato.
 * @param {boolean} [opciones.forzar] - Pide al servidor aunque lo guardado esté fresco.
 * @param {boolean} [opciones.cola] - Pasa por la cola de consultas en segundo plano (máx. 2 a la vez).
 * @returns {Promise<void>} Se rechaza si falla el servidor y no había nada guardado.
 */
export async function pedirConCache(clave, path, { tiempos, token, alDato, forzar = false, cola = false }) {
  const guardada = leer(clave, tiempos.max)
  if (guardada) alDato(guardada.d, true)
  if (guardada && !forzar && Date.now() - guardada.t < tiempos.fresco) return

  try {
    const dato = await (cola ? enCola(() => api(path, { token })) : api(path, { token }))
    const igual = guardada && JSON.stringify(guardada.d) === JSON.stringify(dato)
    guardar(clave, dato)
    if (!igual) alDato(dato, false)
  } catch (e) {
    // Con un dato guardado ya mostrado, un fallo al refrescar no se trata como error.
    if (!guardada) throw e
  }
}
