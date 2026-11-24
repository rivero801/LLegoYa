package backend.llegoya.entregas.entity;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.entregas.pedidos.TipoComandoPedido;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import org.springframework.http.HttpStatus;

@Entity
@Table(name = "comando_pendiente")
public class ComandoPendiente {
    public enum Fase { PENDIENTE, EN_ENVIO, CONFIRMADO, REVISION }

    @Id
    private String clave;
    private int codParada;
    private int idEntrega;
    private int nroPedido;
    @Enumerated(EnumType.STRING)
    private TipoComandoPedido tipo;
    @Column(columnDefinition = "text")
    private String payload;
    private String correlacion;
    @Enumerated(EnumType.STRING)
    private Fase fase;
    private int envios;
    private Instant disponibleDesde;
    private Integer ultimoHttp;
    private Integer errorEstado;
    private String errorCodigo;
    private String errorMensaje;
    @Version
    private long version;

    protected ComandoPendiente() {
    }

    public ComandoPendiente(int codParada, int idEntrega, int nroPedido, TipoComandoPedido tipo, String payload,
                            String correlacion, Instant disponibleDesde) {
        this.clave = tipo.clave(codParada);
        this.codParada = codParada;
        this.idEntrega = idEntrega;
        this.nroPedido = nroPedido;
        this.tipo = tipo;
        this.payload = payload;
        this.correlacion = correlacion;
        this.disponibleDesde = disponibleDesde;
        this.fase = Fase.PENDIENTE;
    }

    public String clave() { return clave; }
    public int codParada() { return codParada; }
    public int idEntrega() { return idEntrega; }
    public TipoComandoPedido tipo() { return tipo; }
    public String payload() { return payload; }
    public Fase fase() { return fase; }
    public int envios() { return envios; }
    public Instant disponibleDesde() { return disponibleDesde; }

    public Envio reclamar(Instant vencimiento) {
        fase = Fase.EN_ENVIO;
        disponibleDesde = vencimiento;
        return new Envio(clave, nroPedido, tipo, payload, correlacion, ++envios);
    }

    public boolean perteneceA(Envio envio) {
        return fase == Fase.EN_ENVIO && envios == envio.numero();
    }

    public void confirmar() {
        fase = Fase.CONFIRMADO;
        ultimoHttp = 200;
        errorEstado = null;
        errorCodigo = null;
        errorMensaje = null;
    }

    public void registrarFalla(Instant proximoEnvio, Integer estadoRemoto, BusinessException error) {
        fase = proximoEnvio == null ? Fase.REVISION : Fase.PENDIENTE;
        if (proximoEnvio != null) {
            disponibleDesde = proximoEnvio;
        }
        ultimoHttp = estadoRemoto;
        errorEstado = error.getStatus().value();
        errorCodigo = error.getCode();
        errorMensaje = error.getMessage();
    }

    public BusinessException error() {
        if (errorEstado == null || errorEstado == 503) {
            return new ExternalServiceUnavailableException("El servicio de pedidos no está disponible.");
        }
        return new BusinessException(HttpStatus.valueOf(errorEstado), errorCodigo, errorMensaje);
    }

    public record Envio(String clave, int nroPedido, TipoComandoPedido tipo, String payload,
                        String correlacion, int numero) {
    }
}
