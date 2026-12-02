package com.alerta.sistema_alerta_inundaciones.observado;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;

/**
 * Caudal medido en una estación del Canal de Panamá, guardado en la base de
 * datos para conservar el historial aunque el portal deje de responder.
 */
@Entity
@Table(name = "mediciones_caudal",
        uniqueConstraints = @UniqueConstraint(name = "uk_medicion_caudal_estacion_fecha",
                columnNames = {"estacion_id", "fecha"}),
        indexes = @Index(name = "ix_medicion_caudal_estacion_fecha", columnList = "estacion_id, fecha"))
public class MedicionCaudal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "estacion_id", nullable = false, length = 40)
    private String estacionId;

    @Column(nullable = false)
    private Instant fecha;

    @Column(name = "caudal_m3s", nullable = false)
    private double caudalM3s;

    @Column(name = "data_set", length = 200)
    private String dataSet;

    @Column(name = "creado_en", nullable = false, updatable = false)
    private Instant creadoEn;

    /** Constructor requerido por JPA. */
    protected MedicionCaudal() {
    }

    /**
     * Crea una medición.
     *
     * @param estacionId identificador de la estación en AQUARIUS
     * @param fecha      instante de la medición
     * @param caudalM3s  caudal en m³/s
     * @param dataSet    conjunto de datos de origen
     */
    public MedicionCaudal(String estacionId, Instant fecha, double caudalM3s, String dataSet) {
        this.estacionId = estacionId;
        this.fecha = fecha;
        this.caudalM3s = caudalM3s;
        this.dataSet = dataSet;
        this.creadoEn = Instant.now();
    }

    /** @return identificador interno */
    public Long getId() {
        return id;
    }

    /** @return identificador de la estación */
    public String getEstacionId() {
        return estacionId;
    }

    /** @return instante de la medición */
    public Instant getFecha() {
        return fecha;
    }

    /** @return caudal en m³/s */
    public double getCaudalM3s() {
        return caudalM3s;
    }

    /** @return conjunto de datos de origen */
    public String getDataSet() {
        return dataSet;
    }
}
