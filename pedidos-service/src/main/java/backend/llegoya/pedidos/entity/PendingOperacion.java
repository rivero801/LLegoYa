package backend.llegoya.pedidos.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.util.Objects;
import jakarta.persistence.Version;

@Entity
@Table(name = "pending_operaciones", indexes = {
        @Index(name = "idx_estado", columnList = "estado"),
        @Index(name = "idx_fecha_creacion", columnList = "fecha_creacion")
})
public class PendingOperacion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    /** Tipo de operación, por ejemplo "VALIDAR_DEPOSITO". */
    @Column(nullable = false, length = 50)
    private String tipoOperacion;

    /** Payload JSON de la solicitud original. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    /** Estado del intento: PENDING, PROCESSING, COMPLETED, FAILED. */
    @Column(nullable = false, length = 30)
    private String estado;

    /** Cantidad de intentos realizados. */
    @Column(nullable = false)
    private Integer intentos = 0;

    @Column(name = "fecha_creacion", nullable = false, updatable = false)
    private LocalDateTime fechaCreacion;

    @Column(name = "fecha_actualizacion")
    private LocalDateTime fechaActualizacion;

    /** Mensaje de error asociado al fallo, si lo hay. */
    @Column(columnDefinition = "TEXT")
    private String mensajeError;

    @PrePersist
    protected void onCreate() {
        this.fechaCreacion = LocalDateTime.now();
        this.fechaActualizacion = LocalDateTime.now();
        if (this.estado == null) this.estado = "PENDING";
        if (this.intentos == null) this.intentos = 0;
    }

    @PreUpdate
    protected void onUpdate() {
        this.fechaActualizacion = LocalDateTime.now();
    }

    // Getters and setters
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
    public String getTipoOperacion() { return tipoOperacion; }
    public void setTipoOperacion(String tipoOperacion) { this.tipoOperacion = tipoOperacion; }
    public String getPayload() { return payload; }
    public void setPayload(String payload) { this.payload = payload; }
    public String getEstado() { return estado; }
    public void setEstado(String estado) { this.estado = estado; }
    public Integer getIntentos() { return intentos; }
    public void setIntentos(Integer intentos) { this.intentos = intentos; }
    public LocalDateTime getFechaCreacion() { return fechaCreacion; }
    public LocalDateTime getFechaActualizacion() { return fechaActualizacion; }
    public String getMensajeError() { return mensajeError; }
    public void setMensajeError(String mensajeError) { this.mensajeError = mensajeError; }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PendingOperacion that = (PendingOperacion) o;
        return id != null && id.equals(that.id);
    }

    @Override
    public int hashCode() { return Objects.hash(id); }

    @Override
    public String toString() {
        return "PendingOperacion{" +
                "id=" + id +
                ", tipoOperacion='" + tipoOperacion + '\'' +
                ", estado='" + estado + '\'' +
                ", intentos=" + intentos +
                '}';
    }
}
