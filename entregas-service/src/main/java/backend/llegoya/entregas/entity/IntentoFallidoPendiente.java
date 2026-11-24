package backend.llegoya.entregas.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

@Entity
@Table(name = "intento_fallido_pendiente", indexes = {
        @Index(name = "idx_intento_fallido_pendiente_estado_fecha", columnList = "estado, proximo_intento_en")
})
public class IntentoFallidoPendiente {
    public enum EstadoOperacion { PENDING, PROCESSING, COMPLETED, FAILED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    /** Una operación durable por parada; los reenvíos reutilizan esa fila y su clave idempotente. */
    @Column(name = "cod_parada", nullable = false, unique = true)
    private Integer codParada;

    @Column(name = "nro_pedido", nullable = false)
    private Integer nroPedido;

    @Column(name = "id_entrega", nullable = false)
    private Integer idEntrega;

    @Column(name = "clave_idempotencia", nullable = false, unique = true, length = 100)
    private String claveIdempotencia;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private EstadoOperacion estado = EstadoOperacion.PENDING;

    @Column(nullable = false)
    private Integer intentos = 0;

    @Column(name = "proximo_intento_en", nullable = false)
    private Instant proximoIntentoEn;

    @Column(name = "lease_hasta")
    private Instant leaseHasta;

    @Column(name = "fecha_creacion", nullable = false, updatable = false)
    private Instant fechaCreacion;

    @Column(name = "fecha_actualizacion", nullable = false)
    private Instant fechaActualizacion;

    @Column(name = "ultimo_error", columnDefinition = "TEXT")
    private String ultimoError;

    public IntentoFallidoPendiente() { }

    public Long getId() { return id; }
    public Long getVersion() { return version; }
    public Integer getCodParada() { return codParada; }
    public void setCodParada(Integer value) { codParada = value; }
    public Integer getNroPedido() { return nroPedido; }
    public void setNroPedido(Integer value) { nroPedido = value; }
    public Integer getIdEntrega() { return idEntrega; }
    public void setIdEntrega(Integer value) { idEntrega = value; }
    public String getClaveIdempotencia() { return claveIdempotencia; }
    public void setClaveIdempotencia(String value) { claveIdempotencia = value; }
    public String getPayload() { return payload; }
    public void setPayload(String value) { payload = value; }
    public EstadoOperacion getEstado() { return estado; }
    public void setEstado(EstadoOperacion value) { estado = value; }
    public Integer getIntentos() { return intentos; }
    public void setIntentos(Integer value) { intentos = value; }
    public Instant getProximoIntentoEn() { return proximoIntentoEn; }
    public void setProximoIntentoEn(Instant value) { proximoIntentoEn = value; }
    public Instant getLeaseHasta() { return leaseHasta; }
    public void setLeaseHasta(Instant value) { leaseHasta = value; }
    public Instant getFechaCreacion() { return fechaCreacion; }
    public void setFechaCreacion(Instant value) { fechaCreacion = value; }
    public Instant getFechaActualizacion() { return fechaActualizacion; }
    public void setFechaActualizacion(Instant value) { fechaActualizacion = value; }
    public String getUltimoError() { return ultimoError; }
    public void setUltimoError(String value) { ultimoError = value; }
}
