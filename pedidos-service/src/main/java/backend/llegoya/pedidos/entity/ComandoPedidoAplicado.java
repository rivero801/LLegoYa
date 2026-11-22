package backend.llegoya.pedidos.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "comando_aplicado")
public class ComandoPedidoAplicado {

    public static final String TIPO_INTENTO_FALLIDO = "INTENTO_FALLIDO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id_comando")
    private Integer idComando;

    @Column(name = "tipo", nullable = false, length = 32)
    private String tipo;

    @Column(name = "cod_parada", nullable = false)
    private Integer codParada;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "nro_pedido", nullable = false)
    private Pedido pedido;

    @Column(name = "id_entrega", nullable = false)
    private Integer idEntrega;

    @Column(name = "clave_idempotencia", nullable = false, length = 100)
    private String claveIdempotencia;

    @Column(name = "motivo", nullable = false, columnDefinition = "text")
    private String motivo;

    @Column(name = "fecha_intento", nullable = false)
    private Instant fechaIntento;

    @Column(name = "estado_resultado", nullable = false, length = 50)
    private String estadoResultado;

    @Column(name = "cant_intentos_resultado", nullable = false)
    private Integer cantIntentosResultado;

    @Column(name = "fecha_aplicacion", nullable = false)
    private Instant fechaAplicacion;

    protected ComandoPedidoAplicado() {
    }

    public ComandoPedidoAplicado(Integer codParada, Pedido pedido, Integer idEntrega,
                                 String claveIdempotencia, String motivo, Instant fechaIntento,
                                 String estadoResultado, Integer cantIntentosResultado,
                                 Instant fechaAplicacion) {
        this.tipo = TIPO_INTENTO_FALLIDO;
        this.codParada = codParada;
        this.pedido = pedido;
        this.idEntrega = idEntrega;
        this.claveIdempotencia = claveIdempotencia;
        this.motivo = motivo;
        this.fechaIntento = fechaIntento;
        this.estadoResultado = estadoResultado;
        this.cantIntentosResultado = cantIntentosResultado;
        this.fechaAplicacion = fechaAplicacion;
    }

    public Integer getIdComando() { return idComando; }
    public String getTipo() { return tipo; }
    public Integer getCodParada() { return codParada; }
    public Pedido getPedido() { return pedido; }
    public Integer getIdEntrega() { return idEntrega; }
    public String getClaveIdempotencia() { return claveIdempotencia; }
    public String getMotivo() { return motivo; }
    public Instant getFechaIntento() { return fechaIntento; }
    public String getEstadoResultado() { return estadoResultado; }
    public Integer getCantIntentosResultado() { return cantIntentosResultado; }
    public Instant getFechaAplicacion() { return fechaAplicacion; }

    public boolean representaMismoComando(Integer nroPedido, Integer idEntrega, String clave,
                                          String motivo, Instant fechaIntento) {
        return pedido.getNroPedido().equals(nroPedido)
                && this.idEntrega.equals(idEntrega)
                && claveIdempotencia.equals(clave)
                && this.motivo.equals(motivo)
                && this.fechaIntento.equals(fechaIntento);
    }
}
