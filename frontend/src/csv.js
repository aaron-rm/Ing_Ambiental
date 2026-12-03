/**
 * @file csv.js
 * Utilidades para exportar muestras a CSV y descargarlas desde el navegador.
 */

/**
 * Separador de columnas. Excel en español (y en la configuración regional de Panamá) usa «;»:
 * con comas, al abrir el archivo todo quedaba en una sola columna.
 */
export const SEPARADOR = ';'

// Encierra el valor entre comillas si contiene separador, comas, comillas o saltos de línea.
function celda(v) {
  if (v === null || v === undefined) return ''
  const s = String(v)
  return /[";,\n\r]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s
}

/**
 * Convierte filas en texto CSV separado por «;», una fila por medición y fin de línea \r\n (el de Excel).
 *
 * @param {string[]} cabecera - Nombres de las columnas.
 * @param {Array<Array<*>>} filas - Valores de cada fila, en el orden de la cabecera.
 * @returns {string} Contenido CSV.
 */
export function aCsv(cabecera, filas) {
  return [cabecera, ...filas].map((f) => f.map(celda).join(SEPARADOR)).join('\r\n') + '\r\n'
}

/**
 * Descarga un texto CSV como archivo. Se antepone la marca BOM para que Excel
 * muestre bien las tildes; el backend la ignora al volver a subir el archivo.
 *
 * @param {string} nombre - Nombre del archivo.
 * @param {string} contenido - Texto CSV.
 */
export function descargarCsv(nombre, contenido) {
  const blob = new Blob(['﻿', contenido], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = nombre
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 1000)
}

/**
 * Lee un archivo CSV como texto. Se intenta UTF-8; si el archivo no es UTF-8 válido (por ejemplo,
 * guardado en Excel como «CSV (delimitado por comas)», que usa Windows-1252), se lee en esa
 * codificación para no perder caracteres como «³» o las tildes.
 *
 * @param {File} archivo
 * @returns {Promise<string>}
 */
export async function leerCsv(archivo) {
  const bytes = await archivo.arrayBuffer()
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes)
  } catch {
    return new TextDecoder('windows-1252').decode(bytes)
  }
}

/** Cabecera que acepta la subida de CSV: un archivo exportado se puede volver a subir tal cual. */
export const CABECERA_MUESTRAS = ['fecha', 'parametro', 'valor', 'unidad', 'nota']

/**
 * Nombre de archivo seguro a partir de un texto (sin tildes ni espacios).
 *
 * @param {string} texto
 * @returns {string}
 */
export function nombreArchivo(texto) {
  return String(texto || 'rio')
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .replace(/[^A-Za-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .toLowerCase() || 'rio'
}

/** Fecha de hoy (AAAA-MM-DD) para el nombre del archivo. */
export function hoyIso() {
  return new Date().toISOString().slice(0, 10)
}

/**
 * Descarga una sola muestra como CSV, con la misma cabecera y formato que la exportación completa,
 * para poder volver a subirla tal cual en su río.
 *
 * @param {{id:*, fecha:string, parametro:string, valor:*, unidad?:string, nota?:string}} m - Muestra.
 * @param {string} nombreRio - Nombre del río (para el nombre del archivo).
 */
export function descargarMuestra(m, nombreRio) {
  const dia = String(m.fecha || '').slice(0, 10) || hoyIso()
  descargarCsv(
    `muestra_${nombreArchivo(nombreRio)}_${nombreArchivo(m.parametro)}_${dia}_${m.id}.csv`,
    aCsv(CABECERA_MUESTRAS, [[m.fecha, m.parametro, m.valor, m.unidad, m.nota]]),
  )
}
