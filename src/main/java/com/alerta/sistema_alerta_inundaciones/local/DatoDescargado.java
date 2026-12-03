package com.alerta.sistema_alerta_inundaciones.local;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Respuesta de una API externa guardada en la base de datos local
 * (tabla {@code datos_descargados}): una fila por consulta, que se reemplaza
 * en cada descarga.
 */
@Entity
@Table(name = "datos_descargados")
public class DatoDescargado {

    @Id
    @Column(length = 300)
    private String clave;

    @Column(nullable = false, length = 20)
    private String fuente;

    @Column(nullable = false, columnDefinition = "text")
    private String cuerpo;

    @Column(name = "fecha_descarga", nullable = false)
    private Instant fechaDescarga;

    /** Constructor requerido por JPA. */
    protected DatoDescargado() {
    }

    /**
     * Crea una fila.
     *
     * @param clave         identificador de la consulta
     * @param fuente        API de origen
     * @param cuerpo        cuerpo JSON
     * @param fechaDescarga hora de la descarga
     */
    public DatoDescargado(String clave, String fuente, String cuerpo, Instant fechaDescarga) {
        this.clave = clave;
        this.fuente = fuente;
        this.cuerpo = cuerpo;
        this.fechaDescarga = fechaDescarga;
    }

    public String getClave() {
        return clave;
    }

    public String getFuente() {
        return fuente;
    }

    public String getCuerpo() {
        return cuerpo;
    }

    public Instant getFechaDescarga() {
        return fechaDescarga;
    }

    /**
     * Reemplaza el contenido con una descarga nueva.
     *
     * @param fuente        API de origen
     * @param cuerpo        cuerpo JSON
     * @param fechaDescarga hora de la descarga
     */
    public void actualizar(String fuente, String cuerpo, Instant fechaDescarga) {
        this.fuente = fuente;
        this.cuerpo = cuerpo;
        this.fechaDescarga = fechaDescarga;
    }
}
