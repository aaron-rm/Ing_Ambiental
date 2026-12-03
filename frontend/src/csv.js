/**
 * @file csv.js
 * Utilidades para exportar muestras a CSV y descargarlas desde el navegador.
 */

// Encierra el valor entre comillas si contiene separador, comillas o saltos de línea.
function celda(v) {
  if (v === null || v === undefined) return ''
  const s = String(v)
  return /[",\n\r]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s
}

/**
 * Convierte filas en texto CSV (separado por comas, fin de línea \n).
 *
 * @param {string[]} cabecera - Nombres de las columnas.
 * @param {Array<Array<*>>} filas - Valores de cada fila, en el orden de la cabecera.
 * @returns {string} Contenido CSV.
 */
export function aCsv(cabecera, filas) {
  return [cabecera, ...filas].map((f) => f.map(celda).join(',')).join('\n') + '\n'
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
