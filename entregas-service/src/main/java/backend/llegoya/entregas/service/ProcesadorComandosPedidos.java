package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.util.CorrelationIdContext;
import backend.llegoya.entregas.entity.ComandoPendiente.Envio;
import backend.llegoya.entregas.pedidos.PedidosClient;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import static backend.llegoya.entregas.entity.ComandoPendiente.Fase.*;
import static backend.llegoya.entregas.pedidos.TipoComandoPedido.INICIO;
import static backend.llegoya.entregas.service.ComandoPendienteTransacciones.noDisponible;

@Service
class ProcesadorComandosPedidos {
    private static final Logger LOG = LoggerFactory.getLogger(ProcesadorComandosPedidos.class);
    private final ComandoPendienteTransacciones transacciones;
    private final PedidosClient pedidos;

    ProcesadorComandosPedidos(ComandoPendienteTransacciones transacciones, PedidosClient pedidos) {
        this.transacciones = transacciones;
        this.pedidos = pedidos;
    }

    void enviarEnSolicitud(String clave) {
        while (true) {
            var reclamo = transacciones.reclamar(clave, true);
            var estado = reclamo.estado();
            if (estado.fase() == CONFIRMADO) {
                return;
            }
            if (reclamo.envio() == null) {
                throw estado.error();
            }
            if (enviar(reclamo.envio())) {
                return;
            }
            var pendiente = transacciones.consultarEstado(clave);
            if (pendiente.fase() == CONFIRMADO) {
                return;
            }
            if (pendiente.tipo() == INICIO || pendiente.fase() != PENDIENTE || pendiente.envios() >= 3) {
                throw pendiente.error();
            }
            esperarHasta(pendiente.disponibleDesde());
        }
    }

    void recuperarPendientes() {
        for (String clave : transacciones.listos()) {
            try {
                var reclamo = transacciones.reclamar(clave, false);
                if (reclamo.envio() != null) {
                    enviar(reclamo.envio());
                }
            } catch (RuntimeException error) {
                LOG.error("No se pudo procesar el comando pendiente {}", clave, error);
            }
        }
    }

    private boolean enviar(Envio envio) {
        String correlacionAnterior = CorrelationIdContext.getCurrent();
        try {
            CorrelationIdContext.set(envio.correlacion());
            pedidos.enviarComando(envio.nroPedido(), envio.tipo(), envio.clave(), envio.payload());
        } catch (PedidosClient.RespuestaComandoException error) {
            transacciones.fallar(envio, error.transitoria(), error.estadoRemoto(), error.errorPublico());
            return false;
        } catch (ExternalServiceUnavailableException error) {
            transacciones.fallar(envio, true, null, error);
            return false;
        } finally {
            CorrelationIdContext.clear();
            CorrelationIdContext.set(correlacionAnterior);
        }

        try {
            return transacciones.confirmar(envio);
        } catch (BusinessException error) {
            if (!error.getStatus().is4xxClientError()) {
                throw error;
            }
            transacciones.fallar(envio, false, 200, error);
            return false;
        }
    }

    private void esperarHasta(Instant disponible) {
        Duration espera = Duration.between(Instant.now(), disponible);
        if (espera.isPositive()) {
            try {
                Thread.sleep(espera.plusMillis(1));
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw noDisponible();
            }
        }
    }
}
