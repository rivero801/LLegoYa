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
import java.util.Objects;

@Entity
@Table(name = "comando_aplicado")
public class ComandoPedidoAplicado {

    public static final String TIPO_INTENTO_FALLIDO = "INTENTO_FALLIDO";
    public static final String TIPO_INICIO_RUTA = "INICIO_RUTA";
    public static final String TIPO_ENTREGA = "ENTREGA";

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

    @Column(name = "motivo", columnDefinition = "text")
    private String motivo;

    @Column(name = "fecha_intento")
    private Instant fechaIntento;

    @Column(name = "fecha_entrega")
    private Instant fechaEntrega;

    @Column(name = "estado_resultado", nullable = false, length = 50)
    private String estadoResultado;

    @Column(name = "cant_intentos_resultado")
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
        this.fechaEntrega = null;
        this.estadoResultado = estadoResultado;
        this.cantIntentosResultado = cantIntentosResultado;
        this.fechaAplicacion = fechaAplicacion;
    }

    public ComandoPedidoAplicado(String tipo, Integer codParada, Pedido pedido, Integer idEntrega,
                                 String claveIdempotencia, Instant fechaEntrega,
                                 String estadoResultado, Instant fechaAplicacion) {
        this.tipo = tipo;
        this.codParada = codParada;
        this.pedido = pedido;
        this.idEntrega = idEntrega;
        this.claveIdempotencia = claveIdempotencia;
        this.motivo = null;
        this.fechaIntento = null;
        this.fechaEntrega = fechaEntrega;
        this.estadoResultado = estadoResultado;
        this.cantIntentosResultado = null;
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
    public Instant getFechaEntrega() { return fechaEntrega; }
    public String getEstadoResultado() { return estadoResultado; }
    public Integer getCantIntentosResultado() { return cantIntentosResultado; }
    public Instant getFechaAplicacion() { return fechaAplicacion; }

    public boolean representaMismoComando(Integer nroPedido, Integer idEntrega, String clave,
                                          String motivo, Instant fechaIntento) {
        return TIPO_INTENTO_FALLIDO.equals(tipo)
                && pedido != null
                && Objects.equals(pedido.getNroPedido(), nroPedido)
                && Objects.equals(this.idEntrega, idEntrega)
                && Objects.equals(claveIdempotencia, clave)
                && Objects.equals(this.motivo, motivo)
                && Objects.equals(this.fechaIntento, fechaIntento);
    }

    public boolean representaMismoInicioRuta(Integer nroPedido, Integer idEntrega, String clave) {
        return TIPO_INICIO_RUTA.equals(tipo)
                && pedido != null
                && Objects.equals(pedido.getNroPedido(), nroPedido)
                && Objects.equals(this.idEntrega, idEntrega)
                && Objects.equals(claveIdempotencia, clave);
    }

    public boolean representaMismaEntrega(Integer nroPedido, Integer idEntrega, String clave,
                                           Integer codParada, Instant fechaEntrega) {
        return TIPO_ENTREGA.equals(tipo)
                && pedido != null
                && Objects.equals(pedido.getNroPedido(), nroPedido)
                && Objects.equals(this.idEntrega, idEntrega)
                && Objects.equals(this.codParada, codParada)
                && Objects.equals(claveIdempotencia, clave)
                && Objects.equals(this.fechaEntrega, fechaEntrega);
    }
}
