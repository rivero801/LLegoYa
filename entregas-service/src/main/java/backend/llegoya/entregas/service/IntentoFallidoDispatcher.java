package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.entity.IntentoFallidoPendiente;
import backend.llegoya.entregas.pedidos.NotificadorIntentoFallidoPedidos;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Reenvía comandos durablemente guardados en Entregas; nunca mantiene una transacción durante HTTP. */
@Component
public class IntentoFallidoDispatcher {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final IntentoFallidoPendienteStore store;
    private final NotificadorIntentoFallidoPedidos pedidos;
    private final ParadaFalloTransaccionalService paradas;

    public IntentoFallidoDispatcher(IntentoFallidoPendienteStore store,
                                    NotificadorIntentoFallidoPedidos pedidos,
                                    ParadaFalloTransaccionalService paradas) {
        this.store = store;
        this.pedidos = pedidos;
        this.paradas = paradas;
    }

    public ParadaConsultaDTO registrarYProcesar(ParadaFalloTransaccionalService.Preparacion prep) {
        IntentoFallidoPendiente op;
        try {
            op = store.guardar(prep);
        } catch (DataIntegrityViolationException colisionConcurrente) {
            // Otra petición pudo insertar la misma clave entre la lectura y el INSERT.
            op = store.guardar(prep);
        }
        IntentoFallidoPendiente reclamada = store.reclamar(op.getId());
        if (reclamada == null) throw new ExternalServiceUnavailableException(
                "El comando de fallo ya está siendo procesado; quedará disponible para recuperación.");
        if (reclamada.getEstado() == IntentoFallidoPendiente.EstadoOperacion.COMPLETED) {
            return paradas.confirmar(preparacion(reclamada, request(reclamada)));
        }
        if (reclamada.getEstado() == IntentoFallidoPendiente.EstadoOperacion.FAILED) {
            throw new BusinessException(org.springframework.http.HttpStatus.CONFLICT,
                    backend.llegoya.commons.exception.ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                    "El comando de fallo quedó rechazado: " + reclamada.getUltimoError());
        }
        return enviarSolicitado(reclamada);
    }

    @Scheduled(fixedDelayString = "${llegoya.t35.retry-delay:15000}")
    public void recuperarPendientes() {
        List<IntentoFallidoPendiente> pendientes = store.reclamarRecuperables(25);
        for (IntentoFallidoPendiente pendiente : pendientes) {
            try {
                enviarEnSegundoPlano(pendiente);
            } catch (RuntimeException ignored) {
                // El estado ya se persistió para reintento o quedó terminal; una operación no bloquea las demás.
            }
        }
    }

    private ParadaConsultaDTO enviarSolicitado(IntentoFallidoPendiente op) {
        try {
            return enviar(op);
        } catch (ExternalServiceUnavailableException error) {
            store.reintentar(op.getId(), error);
            throw error;
        } catch (BusinessException error) {
            store.fallar(op.getId(), error);
            throw error;
        } catch (RuntimeException error) {
            store.reintentar(op.getId(), error);
            throw new ExternalServiceUnavailableException(
                    "No se pudo confirmar el intento; se conservará para reintento.", error);
        }
    }

    private void enviarEnSegundoPlano(IntentoFallidoPendiente op) {
        try {
            enviar(op);
        } catch (ExternalServiceUnavailableException error) {
            store.reintentar(op.getId(), error);
        } catch (BusinessException error) {
            store.fallar(op.getId(), error);
        } catch (RuntimeException error) {
            store.reintentar(op.getId(), error);
        }
    }

    private ParadaConsultaDTO enviar(IntentoFallidoPendiente op) {
        IntentoFallidoRequestDTO request = request(op);
        pedidos.registrarIntentoFallido(op.getNroPedido(), op.getIdEntrega(), op.getCodParada(),
                request.motivo(), request.fechaIntento(), op.getClaveIdempotencia());
        ParadaConsultaDTO respuesta = paradas.confirmar(preparacion(op, request));
        store.completar(op.getId());
        return respuesta;
    }

    private static IntentoFallidoRequestDTO request(IntentoFallidoPendiente op) {
        return JSON.readValue(op.getPayload(), IntentoFallidoRequestDTO.class);
    }

    private static ParadaFalloTransaccionalService.Preparacion preparacion(
            IntentoFallidoPendiente op, IntentoFallidoRequestDTO request) {
        return new ParadaFalloTransaccionalService.Preparacion(op.getCodParada(), op.getIdEntrega(),
                op.getNroPedido(), request.motivo(), request.fechaIntento(), null);
    }

}
