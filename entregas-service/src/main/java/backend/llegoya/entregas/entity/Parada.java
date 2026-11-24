package backend.llegoya.entregas.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;

@Entity
@Table(name = "parada")
public class Parada {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "cod_parada")
    private Integer codParada;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_entrega", nullable = false)
    private Entrega entrega;

    /**
     * Referencia lógica a PEDIDO.nro_Pedido (pedidos-service).
     * No posee restricción UNIQUE global ya que un mismo pedido puede
     * registrar múltiples paradas ante reintentos de entrega.
     */
    @Column(name = "nro_pedido", nullable = false)
    private Integer nroPedido;

    /**
     * Referencia lógica a PEDIDO.id_Direccion (pedidos-service).
     * Identifica la dirección de destino del pedido en el dominio de pedidos.
     * No posee clave foránea física contra entregas.direccion, ya que dicha
     * tabla solo gestiona las direcciones de depósitos de entregas-service.
     */
    @Column(name = "id_direccion", nullable = false)
    private Integer idDireccion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_estado", nullable = false)
    private Estado estado;

    @Column(name = "orden", nullable = false)
    private Integer orden;

    @Column(name = "distancia_tramo_metros")
    private Double distanciaTramoMetros;

    @Column(name = "duracion_tramo_segundos")
    private Double duracionTramoSegundos;

    @Column(name = "fecha_resolucion")
    private LocalDateTime fechaResolucion;

    @Column(name = "motivo_fallo")
    private String motivoFallo;

    @Column(name = "motivo_intento_fallo", length = 1000)
    private String motivoIntentoFallo;

    @Column(name = "fecha_intento_fallo")
    private Instant fechaIntentoFallo;

    public Parada() {
    }

    public Parada(Entrega entrega, Integer nroPedido, Integer idDireccion, Estado estado, Integer orden) {
        this.entrega = entrega;
        this.nroPedido = nroPedido;
        this.idDireccion = idDireccion;
        this.estado = estado;
        this.orden = orden;
    }

    public Integer getCodParada() {
        return codParada;
    }

    public void setCodParada(Integer codParada) {
        this.codParada = codParada;
    }

    public Entrega getEntrega() {
        return entrega;
    }

    public void setEntrega(Entrega entrega) {
        this.entrega = entrega;
    }

    public Integer getNroPedido() {
        return nroPedido;
    }

    public void setNroPedido(Integer nroPedido) {
        this.nroPedido = nroPedido;
    }

    public Integer getIdDireccion() {
        return idDireccion;
    }

    public void setIdDireccion(Integer idDireccion) {
        this.idDireccion = idDireccion;
    }

    public Estado getEstado() {
        return estado;
    }

    public void setEstado(Estado estado) {
        this.estado = estado;
    }

    public Integer getOrden() {
        return orden;
    }

    public void setOrden(Integer orden) {
        this.orden = orden;
    }

    public Double getDistanciaTramoMetros() {
        return distanciaTramoMetros;
    }

    public void setDistanciaTramoMetros(Double distanciaTramoMetros) {
        this.distanciaTramoMetros = distanciaTramoMetros;
    }

    public Double getDuracionTramoSegundos() {
        return duracionTramoSegundos;
    }

    public void setDuracionTramoSegundos(Double duracionTramoSegundos) {
        this.duracionTramoSegundos = duracionTramoSegundos;
    }

    public LocalDateTime getFechaResolucion() {
        return fechaResolucion;
    }

    public void setFechaResolucion(LocalDateTime fechaResolucion) {
        this.fechaResolucion = fechaResolucion;
    }

    public String getMotivoFallo() {
        return motivoFallo;
    }

    public void setMotivoFallo(String motivoFallo) {
        this.motivoFallo = motivoFallo;
    }

    public String getMotivoIntentoFallo() {
        return motivoIntentoFallo;
    }

    public void setMotivoIntentoFallo(String motivoIntentoFallo) {
        this.motivoIntentoFallo = motivoIntentoFallo;
    }

    public Instant getFechaIntentoFallo() {
        return fechaIntentoFallo;
    }

    public void setFechaIntentoFallo(Instant fechaIntentoFallo) {
        this.fechaIntentoFallo = fechaIntentoFallo;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Parada parada = (Parada) o;
        return Objects.equals(codParada, parada.codParada);
    }

    @Override
    public int hashCode() {
        return Objects.hash(codParada);
    }

    @Override
    public String toString() {
        return "Parada{" +
                "codParada=" + codParada +
                ", nroPedido=" + nroPedido +
                ", idDireccion=" + idDireccion +
                ", orden=" + orden +
                '}';
    }
}
