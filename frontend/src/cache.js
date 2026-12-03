/**
 * @file cache.js
 * Caché de respuestas de la API en la memoria de la página.
 *
 * Mientras la persona sigue en la app (aunque cambie entre Mapa, Mis ríos o Muestras),
 * un río ya consultado no se vuelve a pedir. Al recargar, cerrar la pestaña o salir de la
 * página, la memoria se borra y todo se vuelve a cargar: al entrar se consultan solos los
 * ríos que sigue el usuario y el resto solo cuando se tocan.
 *
 * Antes (PR #15) esto se guardaba en localStorage y sobrevivía a recargas; ya no se usa.
 */

import { api } from './api.js'

/**
 * Tiempos por tipo de dato.
 * - fresco: durante ese tiempo no se vuelve a pedir al servidor (Infinity = mientras dure la página).
 * - max: pasado ese tiempo lo guardado ya no se muestra.
 */
export const TIEMPOS = {
  catalogo: { fresco: Infinity, max: Infinity }, // lista de ríos y trazos del mapa
  estado: { fresco: Infinity, max: Infinity }, // estado y pronóstico de un río
  seguidos: { fresco: Infinity, max: Infinity }, // ríos que sigue el usuario
}

/** Claves de la caché, para leerlas y actualizarlas desde varias páginas. */
export const CLAVES = {
  rios: 'rios',
  mapa: 'mapa',
  seguidos: 'seguidos',
  estado: (rioId) => `estado:${rioId}`,
}

const memoria = new Map()
// Pedidos en curso por clave, para que dos páginas no pidan lo mismo a la vez.
const enVuelo = new Map()
// Sube al limpiar la caché: una respuesta que llegue después (de la sesión anterior) no se guarda.
let generacion = 0

// Se borra lo que haya quedado en localStorage de la versión anterior.
;(() => {
  try {
    const ls = window.localStorage
    for (let i = ls.length - 1; i >= 0; i--) {
      const k = ls.key(i)
      if (k?.startsWith('rios_cache_')) ls.removeItem(k)
    }
  } catch {
    // Sin acceso a localStorage no hay nada que borrar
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
  const entrada = memoria.get(clave)
  if (!entrada || Date.now() - entrada.t > max) return null
  return entrada
}

/**
 * Guarda un dato en la caché.
 *
 * @param {string} clave - Clave de la caché.
 * @param {*} datos - Dato a guardar.
 */
export function guardar(clave, datos) {
  memoria.set(clave, { t: Date.now(), d: datos })
}

/**
 * Modifica un dato ya guardado sin cambiar su fecha (por ejemplo, tras renombrar un río).
 *
 * @param {string} clave - Clave de la caché.
 * @param {(d: *) => *} cambio - Recibe el dato actual y devuelve el nuevo.
 */
export function modificar(clave, cambio) {
  const entrada = leer(clave)
  if (entrada) memoria.set(clave, { t: entrada.t, d: cambio(entrada.d) })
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
}

/** Borra toda la caché (al entrar o cerrar sesión). */
export function limpiarCache() {
  memoria.clear()
  enVuelo.clear()
  generacion++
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
 * Pide un recurso guardándolo en la memoria de la página.
 *
 * Si ya está guardado y vigente, se entrega al instante con `alDato(dato, true)` y no
 * se vuelve a pedir. Si no, se pide al servidor y se entrega con `alDato(dato, false)`.
 * Si otra página ya lo está pidiendo, se espera esa misma respuesta en vez de repetir el pedido.
 *
 * @param {string} clave - Clave de la caché.
 * @param {string} path - Ruta de la API.
 * @param {Object} opciones
 * @param {{fresco: number, max: number}} opciones.tiempos - Tiempos de vigencia.
 * @param {string} [opciones.token] - Token JWT.
 * @param {(dato: *, deCache: boolean) => void} opciones.alDato - Recibe cada dato.
 * @param {boolean} [opciones.forzar] - Pide al servidor aunque ya esté guardado (botón «Reintentar»).
 * @param {boolean} [opciones.cola] - Pasa por la cola de consultas en segundo plano (máx. 2 a la vez).
 * @returns {Promise<void>} Se rechaza si falla el servidor y no había nada guardado.
 */
export async function pedirConCache(clave, path, { tiempos, token, alDato, forzar = false, cola = false }) {
  const guardada = leer(clave, tiempos.max)
  if (guardada) alDato(guardada.d, true)
  if (guardada && !forzar && Date.now() - guardada.t < tiempos.fresco) return

  // Se reutiliza un pedido en curso, salvo que esté en la cola y ahora se pida directo.
  let vuelo = forzar ? null : enVuelo.get(clave)
  if (vuelo && vuelo.cola && !cola) vuelo = null
  if (!vuelo) {
    const pedido = cola ? enCola(() => api(path, { token })) : api(path, { token })
    const gen = generacion
    vuelo = { cola, p: pedido.then((d) => (gen === generacion && guardar(clave, d), d)) }
    enVuelo.set(clave, vuelo)
    const propio = vuelo
    vuelo.p.catch(() => {}).finally(() => enVuelo.get(clave) === propio && enVuelo.delete(clave))
  }
  try {
    const dato = await vuelo.p
    const igual = guardada && JSON.stringify(guardada.d) === JSON.stringify(dato)
    if (!igual) alDato(dato, false)
  } catch (e) {
    // Con un dato guardado ya mostrado, un fallo al refrescar no se trata como error.
    if (!guardada) throw e
  }
}

/**
 * Al entrar a la app con sesión, empieza a cargar el estado de todos los ríos que sigue el
 * usuario, esté en la página que esté. El resto de ríos se consulta solo al tocarlo.
 *
 * @param {string} token - Token JWT.
 */
export function precargarSeguidos(token) {
  if (!token) return
  pedirConCache(CLAVES.seguidos, '/api/usuarios/me/rios', {
    tiempos: TIEMPOS.seguidos,
    token,
    alDato: (lista) =>
      lista.forEach((r) =>
        pedirConCache(CLAVES.estado(r.rioId), `/api/alertas/rio/${r.rioId}`, {
          tiempos: TIEMPOS.estado,
          token,
          cola: true,
          alDato: () => {},
        }).catch(() => {}),
      ),
  }).catch(() => {})
}
