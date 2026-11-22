package backend.llegoya.pedidos.service;

import backend.llegoya.pedidos.api.CrearPedidoRequest;
import backend.llegoya.pedidos.api.ActualizarPedidoRequest;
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

    @Transactional
    public PedidoResponse actualizar(Integer nroPedido, ActualizarPedidoRequest request) {
        Pedido pedido = pedidoRepository.findWithLockByNroPedido(nroPedido)
                .orElseThrow(() -> noEncontrado(nroPedido));
        exigirPendiente(pedido, "modificar");

        DireccionPedidoRequest origen = request.direccionDestino();
        Direccion nuevaDireccion = direccionRepository.save(new Direccion(
                origen.calle(), origen.altura(), origen.piso(), origen.departamento(),
                origen.barrio(), origen.ciudad(), origen.provincia(), origen.codigoPostal(),
                origen.latitud(), origen.longitud()));
        pedido.setDireccion(nuevaDireccion);
        pedido.setIdDeposito(request.idDeposito());
        pedido.setDestinatario(request.destinatario());
        pedido.setPeso(request.peso());
        pedido.setVolumen(request.volumen());
        pedido.setValorDeclarado(request.valorDeclarado());
        pedido.setEsFragil(request.esFragil());
        return toResponse(pedidoRepository.save(pedido));
    }

    @Transactional
    public PedidoResponse cancelar(Integer nroPedido) {
        Pedido pedido = pedidoRepository.findWithLockByNroPedido(nroPedido)
                .orElseThrow(() -> noEncontrado(nroPedido));
        exigirPendiente(pedido, "cancelar");

        Estado cancelado = estadoRepository.findByNombreAndAmbito("CANCELADO", "PEDIDO")
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "No está configurado el estado CANCELADO."));
        Instant ahora = Instant.now();
        pedido.getHistoricos().stream()
                .filter(historico -> historico.getFechaFin() == null)
                .findFirst()
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "El pedido no tiene un estado vigente."))
                .setFechaFin(ahora);
        pedido.addHistorico(new HistoricoEstadoPedido(cancelado, ahora, null));
        return toResponse(pedidoRepository.save(pedido));
    }

    private void exigirPendiente(Pedido pedido, String accion) {
        String estadoActual = pedido.getEstadoActual() == null ? null : pedido.getEstadoActual().getNombre();
        if (!"PENDIENTE".equals(estadoActual)) {
            String nombre = estadoActual == null ? "sin estado vigente" : estadoActual;
            throw new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                    "No se puede " + accion + " el pedido " + pedido.getNroPedido()
                            + " porque se encuentra en estado " + nombre + ".");
        }
    }

    private BusinessException noEncontrado(Integer nroPedido) {
        return new BusinessException(HttpStatus.NOT_FOUND, ErrorCodes.RECURSO_NO_ENCONTRADO,
                "No existe el pedido " + nroPedido + ".");
    }

    private PedidoResponse toResponse(Pedido pedido) {
        var direccion = pedido.getDireccion();
        String estado = pedido.getEstadoActual() == null ? null : pedido.getEstadoActual().getNombre();
        return new PedidoResponse(pedido.getNroPedido(), pedido.getIdDeposito(), pedido.getDestinatario(),
                pedido.getPeso(), pedido.getVolumen(), pedido.getValorDeclarado(), pedido.getEsFragil(), estado,
                new DireccionDTO(direccion.getIdDireccion(), direccion.getCalle(), direccion.getAltura(),
                        direccion.getPiso(), direccion.getDepartamento(), direccion.getBarrio(),
                        direccion.getCiudad(), direccion.getProvincia(), direccion.getCodigoPostal(),
                        direccion.getLatitud(), direccion.getLongitud()), pedido.getFechaCreacion(),
                pedido.getCantIntentosFallidos());
    }

    private String generarTokenSeguimiento() {
        byte[] aleatorio = new byte[32];
        SECURE_RANDOM.nextBytes(aleatorio);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(aleatorio);
    }
}
