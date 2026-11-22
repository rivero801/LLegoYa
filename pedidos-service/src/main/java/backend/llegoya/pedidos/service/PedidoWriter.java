package backend.llegoya.pedidos.service;

import backend.llegoya.pedidos.api.CrearPedidoRequest;
import backend.llegoya.pedidos.api.DireccionPedidoRequest;
import backend.llegoya.pedidos.api.PedidoCreadoResponse;
import backend.llegoya.pedidos.api.PedidoResponse;
import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.DireccionRepository;
import backend.llegoya.pedidos.repository.EstadoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;

@Service
public class PedidoWriter {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final PedidoRepository pedidoRepository;
    private final DireccionRepository direccionRepository;
    private final EstadoRepository estadoRepository;

    public PedidoWriter(PedidoRepository pedidoRepository,
                        DireccionRepository direccionRepository,
                        EstadoRepository estadoRepository) {
        this.pedidoRepository = pedidoRepository;
        this.direccionRepository = direccionRepository;
        this.estadoRepository = estadoRepository;
    }

    @Transactional
    public PedidoCreadoResponse crear(CrearPedidoRequest request) {
        DireccionPedidoRequest origen = request.direccionDestino();
        Direccion direccion = direccionRepository.save(new Direccion(
                origen.calle(), origen.altura(), origen.piso(), origen.departamento(),
                origen.barrio(), origen.ciudad(), origen.provincia(), origen.codigoPostal(),
                origen.latitud(), origen.longitud()));

        Estado pendiente = estadoRepository.findByNombreAndAmbito("PENDIENTE", "PEDIDO")
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado inicial del pedido."));

        Instant ahora = Instant.now();
        Pedido pedido = new Pedido(request.idDeposito(), direccion, request.destinatario(),
                request.peso(), request.volumen(), request.valorDeclarado(), request.esFragil(),
                generarTokenSeguimiento(), ahora);
        pedido.addHistorico(new HistoricoEstadoPedido(pendiente, ahora, null));
        Pedido guardado = pedidoRepository.save(pedido);
        return new PedidoCreadoResponse(new PedidoResponse(
                guardado.getNroPedido(), guardado.getIdDeposito(), guardado.getDestinatario(),
                guardado.getPeso(), guardado.getVolumen(), guardado.getValorDeclarado(), guardado.getEsFragil(),
                pendiente.getNombre(), new DireccionDTO(direccion.getIdDireccion(), direccion.getCalle(),
                direccion.getAltura(), direccion.getPiso(), direccion.getDepartamento(), direccion.getBarrio(),
                direccion.getCiudad(), direccion.getProvincia(), direccion.getCodigoPostal(),
                direccion.getLatitud(), direccion.getLongitud()), guardado.getFechaCreacion(),
                guardado.getCantIntentosFallidos()), guardado.getTokenSeguimiento());
    }

    private String generarTokenSeguimiento() {
        byte[] aleatorio = new byte[32];
        SECURE_RANDOM.nextBytes(aleatorio);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(aleatorio);
    }
}
