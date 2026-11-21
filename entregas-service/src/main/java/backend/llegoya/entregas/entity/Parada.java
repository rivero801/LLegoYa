package backend.llegoya.entregas.entity;

import jakarta.persistence.*;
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
    private Long nroPedido;

    /**
     * Snapshot de la dirección destino en el momento de la parada.
     */
    @ManyToOne(fetch = FetchType.LAZY, cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @JoinColumn(name = "id_direccion", nullable = false)
    private Direccion direccion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "id_estado", nullable = false)
    private Estado estado;

    @Column(name = "orden", nullable = false)
    private Integer orden;

    public Parada() {
    }

    public Parada(Entrega entrega, Long nroPedido, Direccion direccion, Estado estado, Integer orden) {
        this.entrega = entrega;
        this.nroPedido = nroPedido;
        this.direccion = direccion;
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

    public Long getNroPedido() {
        return nroPedido;
    }

    public void setNroPedido(Long nroPedido) {
        this.nroPedido = nroPedido;
    }

    public Direccion getDireccion() {
        return direccion;
    }

    public void setDireccion(Direccion direccion) {
        this.direccion = direccion;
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
                ", orden=" + orden +
                '}';
    }
}

