package backend.llegoya.pedidos.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.OrderBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "pedido")
public class Pedido {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "nro_pedido")
    private Integer nroPedido;

    /** Referencia lógica al depósito, propiedad de entregas-service. */
    @Column(name = "id_deposito", nullable = false)
    private Integer idDeposito;

    /** Referencia lógica a la entrega activa, propiedad de entregas-service. */
    @Column(name = "id_entrega_actual")
    private Integer idEntregaActual;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "id_direccion", nullable = false)
    private Direccion direccion;

    @Column(name = "destinatario", nullable = false, length = 255)
    private String destinatario;

    @Column(name = "peso", nullable = false)
    private Double peso;

    @Column(name = "volumen", nullable = false)
    private Double volumen;

    @Column(name = "valor_declarado", nullable = false)
    private Double valorDeclarado;

    @Column(name = "es_fragil", nullable = false)
    private Boolean esFragil;

    @Column(name = "token_seguimiento", nullable = false, unique = true, length = 128)
    private String tokenSeguimiento;

    @Column(name = "fecha_creacion", nullable = false)
    private Instant fechaCreacion;

    @Column(name = "cant_intentos_fallidos", nullable = false)
    private Integer cantIntentosFallidos = 0;

    @OneToMany(mappedBy = "pedido", cascade = {CascadeType.PERSIST, CascadeType.MERGE})
    @OrderBy("fechaInicio ASC")
    private List<HistoricoEstadoPedido> historicos = new ArrayList<>();

    protected Pedido() {
    }

    public Pedido(Integer idDeposito, Direccion direccion, String destinatario,
                  Double peso, Double volumen, Double valorDeclarado, Boolean esFragil,
                  String tokenSeguimiento, Instant fechaCreacion) {
        this.idDeposito = idDeposito;
        this.direccion = direccion;
        this.destinatario = destinatario;
        this.peso = peso;
        this.volumen = volumen;
        this.valorDeclarado = valorDeclarado;
        this.esFragil = esFragil;
        this.tokenSeguimiento = tokenSeguimiento;
        this.fechaCreacion = fechaCreacion;
        this.cantIntentosFallidos = 0;
    }

    public void addHistorico(HistoricoEstadoPedido historico) {
        historicos.add(historico);
        historico.setPedido(this);
    }

    public Estado getEstadoActual() {
        return historicos.stream()
                .filter(h -> h.getFechaFin() == null)
                .map(HistoricoEstadoPedido::getEstado)
                .findFirst()
                .orElse(null);
    }

    public Integer getNroPedido() { return nroPedido; }
    public Integer getIdDeposito() { return idDeposito; }
    public Integer getIdEntregaActual() { return idEntregaActual; }
    public Direccion getDireccion() { return direccion; }
    public String getDestinatario() { return destinatario; }
    public Double getPeso() { return peso; }
    public Double getVolumen() { return volumen; }
    public Double getValorDeclarado() { return valorDeclarado; }
    public Boolean getEsFragil() { return esFragil; }
    public String getTokenSeguimiento() { return tokenSeguimiento; }
    public Instant getFechaCreacion() { return fechaCreacion; }
    public Integer getCantIntentosFallidos() { return cantIntentosFallidos; }
    public List<HistoricoEstadoPedido> getHistoricos() { return historicos; }

    public void setNroPedido(Integer nroPedido) { this.nroPedido = nroPedido; }
    public void setIdDeposito(Integer idDeposito) { this.idDeposito = idDeposito; }
    public void setIdEntregaActual(Integer idEntregaActual) { this.idEntregaActual = idEntregaActual; }
    public void setDireccion(Direccion direccion) { this.direccion = direccion; }
    public void setDestinatario(String destinatario) { this.destinatario = destinatario; }
    public void setPeso(Double peso) { this.peso = peso; }
    public void setVolumen(Double volumen) { this.volumen = volumen; }
    public void setValorDeclarado(Double valorDeclarado) { this.valorDeclarado = valorDeclarado; }
    public void setEsFragil(Boolean esFragil) { this.esFragil = esFragil; }
    public void setTokenSeguimiento(String tokenSeguimiento) { this.tokenSeguimiento = tokenSeguimiento; }
    public void setFechaCreacion(Instant fechaCreacion) { this.fechaCreacion = fechaCreacion; }
    public void setCantIntentosFallidos(Integer cantIntentosFallidos) { this.cantIntentosFallidos = cantIntentosFallidos; }
}
