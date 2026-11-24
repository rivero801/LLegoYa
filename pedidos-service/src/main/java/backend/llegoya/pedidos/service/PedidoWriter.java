package backend.llegoya.pedidos.service;

import backend.llegoya.pedidos.api.CrearPedidoRequest;
import backend.llegoya.pedidos.api.ActualizarPedidoRequest;
import backend.llegoya.pedidos.api.DireccionPedidoRequest;
import backend.llegoya.pedidos.api.PedidoCreadoResponse;
import backend.llegoya.pedidos.api.PedidoResponse;
import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.commons.dto.ResultadoIntentoPedidoDTO;
import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.pedidos.entity.ComandoPedidoAplicado;
import backend.llegoya.pedidos.entity.Direccion;
import backend.llegoya.pedidos.entity.Estado;
import backend.llegoya.pedidos.entity.HistoricoEstadoPedido;
import backend.llegoya.pedidos.entity.Pedido;
import backend.llegoya.pedidos.repository.DireccionRepository;
import backend.llegoya.pedidos.repository.ComandoPedidoAplicadoRepository;
import backend.llegoya.pedidos.repository.EstadoRepository;
import backend.llegoya.pedidos.repository.PedidoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Optional;

@Service
public class PedidoWriter {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final PedidoRepository pedidoRepository;
    private final DireccionRepository direccionRepository;
    private final EstadoRepository estadoRepository;
    private final ComandoPedidoAplicadoRepository comandoRepository;

    public PedidoWriter(PedidoRepository pedidoRepository,
                        DireccionRepository direccionRepository,
                        EstadoRepository estadoRepository,
                        ComandoPedidoAplicadoRepository comandoRepository) {
        this.pedidoRepository = pedidoRepository;
        this.direccionRepository = direccionRepository;
        this.estadoRepository = estadoRepository;
        this.comandoRepository = comandoRepository;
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

    @Transactional
    PedidoResponse iniciarRuta(Integer nroPedido, Integer idEntrega) {
        validarIdEntrega(idEntrega);
        Pedido pedido = pedidoRepository.findWithLockByNroPedido(nroPedido)
                .orElseThrow(() -> noEncontrado(nroPedido));
        String estadoActual = nombreEstadoActual(pedido);
        if ("EN_RUTA".equals(estadoActual)) {
            if (idEntrega.equals(pedido.getIdEntregaActual())) {
                return toResponse(pedido);
            }
            throw conflictoTransicion(pedido, "iniciar la ruta para otra entrega");
        }
        exigirEstado(pedido, "PENDIENTE", "iniciar la ruta");
        pedido.setIdEntregaActual(idEntrega);
        return transicionar(pedido, "EN_RUTA");
    }

    @Transactional
    public PedidoResponse iniciarRuta(Integer nroPedido, Integer idEntrega, Integer codParada,
                                      String claveIdempotencia) {
        validarComandoInterno(nroPedido, idEntrega, codParada, claveIdempotencia,
                "inicio-ruta", "El inicio de ruta requiere idEntrega, codParada y una clave válida.");
        Optional<ComandoPedidoAplicado> previo = comandoRepository.findByCodParadaAndTipo(
                codParada, ComandoPedidoAplicado.TIPO_INICIO_RUTA);
        if (previo.isPresent() && !previo.get().representaMismoInicioRuta(
                nroPedido, idEntrega, claveIdempotencia)) {
            throw conflictoComando("La parada ya fue asociada a otro comando de inicio de ruta.");
        }
        Optional<ComandoPedidoAplicado> mismoPedidoEntrega = comandoRepository
                .findByPedido_NroPedidoAndIdEntregaAndTipo(
                        nroPedido, idEntrega, ComandoPedidoAplicado.TIPO_INICIO_RUTA);
        if (mismoPedidoEntrega.isPresent()
                && (!mismoPedidoEntrega.get().getCodParada().equals(codParada)
                || !mismoPedidoEntrega.get().representaMismoInicioRuta(nroPedido, idEntrega, claveIdempotencia))) {
            throw conflictoComando("La entrega ya tiene un inicio de ruta registrado con otra parada o clave.");
        }

        Pedido pedido = pedidoRepository.findWithLockByNroPedido(nroPedido)
                .orElseThrow(() -> noEncontrado(nroPedido));
        previo = comandoRepository.findByCodParadaAndTipo(codParada, ComandoPedidoAplicado.TIPO_INICIO_RUTA);
        if (previo.isPresent()) {
            if (!previo.get().representaMismoInicioRuta(nroPedido, idEntrega, claveIdempotencia)) {
                throw conflictoComando("La parada ya fue asociada a otro comando de inicio de ruta.");
            }
            return toResponse(pedido);
        }
        mismoPedidoEntrega = comandoRepository.findByPedido_NroPedidoAndIdEntregaAndTipo(
                nroPedido, idEntrega, ComandoPedidoAplicado.TIPO_INICIO_RUTA);
        if (mismoPedidoEntrega.isPresent()) {
            throw conflictoComando("La entrega ya tiene un inicio de ruta registrado con otra parada o clave.");
        }
        if (comandoRepository.existsByCodParadaAndTipo(codParada, ComandoPedidoAplicado.TIPO_ENTREGA)
                || comandoRepository.existsByCodParadaAndTipo(
                        codParada, ComandoPedidoAplicado.TIPO_INTENTO_FALLIDO)) {
            throw conflictoComando("La parada ya tiene un desenlace registrado.");
        }

        String estadoActual = nombreEstadoActual(pedido);
        PedidoResponse response;
        if ("EN_RUTA".equals(estadoActual)) {
            if (!idEntrega.equals(pedido.getIdEntregaActual())) {
                throw conflictoTransicion(pedido, "iniciar la ruta para otra entrega");
            }
            response = toResponse(pedido);
        } else {
            exigirEstado(pedido, "PENDIENTE", "iniciar la ruta");
            pedido.setIdEntregaActual(idEntrega);
            response = transicionar(pedido, "EN_RUTA");
        }
        comandoRepository.save(new ComandoPedidoAplicado(ComandoPedidoAplicado.TIPO_INICIO_RUTA,
                codParada, pedido, idEntrega, claveIdempotencia, null, "EN_RUTA", Instant.now()));
        return response;
    }

    @Transactional
    PedidoResponse confirmarEntrega(Integer nroPedido, Integer idEntrega) {
        return confirmarEntrega(nroPedido, idEntrega, Instant.now());
    }

    @Transactional
    private PedidoResponse confirmarEntrega(Integer nroPedido, Integer idEntrega, Instant fechaEntrega) {
        validarIdEntrega(idEntrega);
        if (fechaEntrega == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "La fecha de entrega es obligatoria.");
        }
        Pedido pedido = pedidoRepository.findWithLockByNroPedido(nroPedido)
                .orElseThrow(() -> noEncontrado(nroPedido));
        String estadoActual = nombreEstadoActual(pedido);
        if ("ENTREGADO".equals(estadoActual)) {
            if (idEntrega.equals(pedido.getIdEntregaActual())) {
                return toResponse(pedido);
            }
            throw conflictoTransicion(pedido, "confirmar la entrega desde otra entrega");
        }
        exigirEstado(pedido, "EN_RUTA", "confirmar la entrega");
        if (!idEntrega.equals(pedido.getIdEntregaActual())) {
            throw conflictoTransicion(pedido, "confirmar la entrega desde otra entrega");
        }
        return transicionar(pedido, "ENTREGADO", fechaEntrega);
    }

    @Transactional
    public PedidoResponse confirmarEntrega(Integer nroPedido, Integer idEntrega, Integer codParada,
                                           Instant fechaEntrega, String claveIdempotencia) {
        validarComandoInterno(nroPedido, idEntrega, codParada, claveIdempotencia,
                "entrega", "La entrega requiere idEntrega, codParada y una clave válida.");
        if (fechaEntrega == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "La fecha de entrega es obligatoria.");
        }
        Instant fechaNormalizada = fechaEntrega.truncatedTo(ChronoUnit.MICROS);
        Optional<ComandoPedidoAplicado> previo = comandoRepository.findByPedido_NroPedidoAndTipo(
                nroPedido, ComandoPedidoAplicado.TIPO_ENTREGA);
        if (previo.isPresent() && !previo.get().representaMismaEntrega(
                nroPedido, idEntrega, claveIdempotencia, codParada)) {
            throw conflictoComando("La entrega ya fue registrada con otros datos de parada o clave.");
        }

        Pedido pedido = pedidoRepository.findWithLockByNroPedido(nroPedido)
                .orElseThrow(() -> noEncontrado(nroPedido));
        previo = comandoRepository.findByPedido_NroPedidoAndTipo(nroPedido, ComandoPedidoAplicado.TIPO_ENTREGA);
        if (previo.isPresent()) {
            if (!previo.get().representaMismaEntrega(
                    nroPedido, idEntrega, claveIdempotencia, codParada)) {
                throw conflictoComando("La entrega ya fue registrada con otros datos de parada o clave.");
            }
            return toResponse(pedido);
        }
        if (comandoRepository.existsByCodParadaAndTipo(codParada, ComandoPedidoAplicado.TIPO_ENTREGA)) {
            throw conflictoComando("La parada ya fue registrada como entrega exitosa para otro pedido.");
        }
        if (comandoRepository.existsByCodParadaAndTipo(
                codParada, ComandoPedidoAplicado.TIPO_INTENTO_FALLIDO)) {
            throw conflictoComando("La parada ya tiene un intento fallido registrado.");
        }
        ComandoPedidoAplicado inicio = comandoRepository.findByCodParadaAndTipo(
                codParada, ComandoPedidoAplicado.TIPO_INICIO_RUTA)
                .orElseThrow(() -> conflictoComando("No existe un inicio de ruta para esta parada."));
        String claveInicioEsperada = "parada-" + codParada + "-inicio-ruta";
        if (!inicio.representaMismoInicioRuta(nroPedido, idEntrega, claveInicioEsperada)) {
            throw conflictoComando("El inicio de ruta no coincide con el pedido, entrega o parada informados.");
        }

        exigirEstado(pedido, "EN_RUTA", "confirmar la entrega");
        if (!idEntrega.equals(pedido.getIdEntregaActual())) {
            throw conflictoTransicion(pedido, "confirmar la entrega desde otra entrega");
        }
        PedidoResponse response = transicionar(pedido, "ENTREGADO", fechaNormalizada);
        comandoRepository.save(new ComandoPedidoAplicado(ComandoPedidoAplicado.TIPO_ENTREGA,
                codParada, pedido, idEntrega, claveIdempotencia, fechaNormalizada,
                "ENTREGADO", Instant.now()));
        return response;
    }

    private void validarComandoInterno(Integer nroPedido, Integer idEntrega, Integer codParada, String clave,
                                       String tipo, String mensaje) {
        if (nroPedido == null || nroPedido <= 0 || idEntrega == null || idEntrega <= 0
                || codParada == null || codParada <= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA, mensaje);
        }
        String claveEsperada = "parada-" + codParada + "-" + tipo;
        if (!claveEsperada.equals(clave)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "X-Idempotency-Key no coincide con la parada y operación.");
        }
    }

    @Transactional
    public ResultadoIntentoPedidoDTO registrarIntentoFallido(Integer nroPedido,
                                                              IntentoFallidoRequestDTO request,
                                                              String claveIdempotencia) {
        validarIntentoFallido(request, claveIdempotencia);
        request = new IntentoFallidoRequestDTO(request.idEntrega(), request.codParada(), request.motivo().trim(),
                request.fechaIntento().truncatedTo(ChronoUnit.MICROS));
        Optional<ComandoPedidoAplicado> comandoPrevio = comandoRepository.findByCodParadaAndTipo(
                request.codParada(), ComandoPedidoAplicado.TIPO_INTENTO_FALLIDO);
        if (comandoPrevio.isPresent() && !representaMismoComando(
                comandoPrevio.get(), nroPedido, request, claveIdempotencia)) {
            throw conflictoComando("La clave o el contenido no coincide con el comando ya aplicado.");
        }

        Pedido pedido = pedidoRepository.findWithLockByNroPedido(nroPedido)
                .orElseThrow(() -> noEncontrado(nroPedido));

        comandoPrevio = comandoRepository.findByCodParadaAndTipo(
                request.codParada(), ComandoPedidoAplicado.TIPO_INTENTO_FALLIDO);
        if (comandoPrevio.isPresent()) {
            if (!representaMismoComando(comandoPrevio.get(), nroPedido, request, claveIdempotencia)) {
                throw conflictoComando("La clave o el contenido no coincide con el comando ya aplicado.");
            }
            return resultadoActual(pedido);
        }

        if (comandoRepository.existsByCodParadaAndTipo(request.codParada(), "ENTREGA")) {
            throw conflictoComando("La parada ya tiene un desenlace exitoso registrado.");
        }
        exigirEstado(pedido, "EN_RUTA", "registrar el intento fallido");
        if (!request.idEntrega().equals(pedido.getIdEntregaActual())) {
            throw conflictoComando("La entrega no coincide con la asignada al pedido en ruta.");
        }
        if (pedido.getCantIntentosFallidos() >= 3) {
            throw conflictoComando("El pedido ya alcanzó el máximo de intentos fallidos.");
        }

        int cantidadIntentos = pedido.getCantIntentosFallidos() + 1;
        String estadoDestino = cantidadIntentos >= 3 ? "DEVUELTO" : "PENDIENTE";
        Estado nuevoEstado = estadoRepository.findByNombreAndAmbito(estadoDestino, "PEDIDO")
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR,
                        "No está configurado el estado " + estadoDestino + "."));
        Instant aplicadoEn = Instant.now();

        aplicarTransicion(pedido, nuevoEstado, aplicadoEn);
        pedido.setCantIntentosFallidos(cantidadIntentos);
        pedido.setIdEntregaActual(null);
        pedidoRepository.save(pedido);
        comandoRepository.save(new ComandoPedidoAplicado(request.codParada(), pedido,
                request.idEntrega(), claveIdempotencia, request.motivo(),
                request.fechaIntento().truncatedTo(ChronoUnit.MICROS),
                estadoDestino, cantidadIntentos, aplicadoEn));

        return resultadoActual(pedido);
    }

    private boolean representaMismoComando(ComandoPedidoAplicado comando, Integer nroPedido,
                                            IntentoFallidoRequestDTO request, String claveIdempotencia) {
        return comando.representaMismoComando(nroPedido, request.idEntrega(), claveIdempotencia,
                request.motivo(), request.fechaIntento().truncatedTo(ChronoUnit.MICROS));
    }

    private void validarIntentoFallido(IntentoFallidoRequestDTO request, String claveIdempotencia) {
        if (request == null || request.idEntrega() == null || request.idEntrega() <= 0
                || request.codParada() == null || request.codParada() <= 0
                || request.motivo() == null || request.motivo().isBlank()
                || request.motivo().trim().length() > 1000
                || request.fechaIntento() == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El intento fallido requiere idEntrega, codParada, motivo y fechaIntento válidos.");
        }
        String claveEsperada = "parada-" + request.codParada() + "-fallo";
        if (!claveEsperada.equals(claveIdempotencia)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "X-Idempotency-Key debe identificar la parada y el tipo de comando.");
        }
    }

    private ResultadoIntentoPedidoDTO resultadoActual(Pedido pedido) {
        return new ResultadoIntentoPedidoDTO(pedido.getNroPedido(), pedido.getCantIntentosFallidos(),
                nombreEstadoActual(pedido));
    }

    private BusinessException conflictoComando(String mensaje) {
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA, mensaje);
    }

    private PedidoResponse transicionar(Pedido pedido, String estadoDestino) {
        return transicionar(pedido, estadoDestino, Instant.now());
    }

    private PedidoResponse transicionar(Pedido pedido, String estadoDestino, Instant fechaTransicion) {
        Estado nuevoEstado = estadoRepository.findByNombreAndAmbito(estadoDestino, "PEDIDO")
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR,
                        "No está configurado el estado " + estadoDestino + "."));
        HistoricoEstadoPedido vigente = pedido.getHistoricos().stream()
                .filter(historico -> historico.getFechaFin() == null)
                .findFirst()
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "El pedido no tiene un estado vigente."));
        if (fechaTransicion.isBefore(vigente.getFechaInicio())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "La fecha de transición no puede ser anterior al inicio del estado vigente.");
        }
        aplicarTransicion(pedido, nuevoEstado, fechaTransicion);
        return toResponse(pedidoRepository.save(pedido));
    }

    private void aplicarTransicion(Pedido pedido, Estado nuevoEstado, Instant ahora) {
        HistoricoEstadoPedido vigente = pedido.getHistoricos().stream()
                .filter(historico -> historico.getFechaFin() == null)
                .findFirst()
                .orElseThrow(() -> new BusinessException(HttpStatus.INTERNAL_SERVER_ERROR,
                        ErrorCodes.ERROR_INTERNO_SERVIDOR, "El pedido no tiene un estado vigente."));
        vigente.setFechaFin(ahora);
        // La base admite un solo estado vigente por pedido. Cerrarlo en la base
        // antes de insertar el reemplazo evita que Hibernate ejecute primero el INSERT.
        pedidoRepository.flush();
        pedido.addHistorico(new HistoricoEstadoPedido(nuevoEstado, ahora, null));
    }

    private void exigirEstado(Pedido pedido, String esperado, String accion) {
        String estadoActual = nombreEstadoActual(pedido);
        if (!esperado.equals(estadoActual)) {
            throw conflictoTransicion(pedido, accion);
        }
    }

    private BusinessException conflictoTransicion(Pedido pedido, String accion) {
        String estadoActual = nombreEstadoActual(pedido);
        String nombre = estadoActual == null ? "sin estado vigente" : estadoActual;
        return new BusinessException(HttpStatus.CONFLICT, ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                "No se puede " + accion + " el pedido " + pedido.getNroPedido()
                        + " porque se encuentra en estado " + nombre + ".");
    }

    private void validarIdEntrega(Integer idEntrega) {
        if (idEntrega == null || idEntrega <= 0) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, ErrorCodes.SOLICITUD_INVALIDA,
                    "El id de entrega debe ser un entero positivo.");
        }
    }

    private String nombreEstadoActual(Pedido pedido) {
        Estado estado = pedido.getEstadoActual();
        return estado == null ? null : estado.getNombre();
    }

    private void exigirPendiente(Pedido pedido, String accion) {
        String estadoActual = nombreEstadoActual(pedido);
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
