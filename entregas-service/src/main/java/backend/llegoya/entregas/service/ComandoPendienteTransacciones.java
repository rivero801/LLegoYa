package backend.llegoya.entregas.service;

import backend.llegoya.commons.dto.ConfirmarEntregaRequestDTO;
import backend.llegoya.commons.dto.InicioRutaRequestDTO;
import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.commons.util.CorrelationIdContext;
import backend.llegoya.entregas.dto.ParadaConsultaDTO;
import backend.llegoya.entregas.entity.ComandoPendiente;
import backend.llegoya.entregas.entity.ComandoPendiente.Envio;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.pedidos.TipoComandoPedido;
import backend.llegoya.entregas.repository.ComandoPendienteRepository;
import backend.llegoya.entregas.repository.ParadaRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import static backend.llegoya.entregas.entity.ComandoPendiente.Fase.*;
import static backend.llegoya.entregas.pedidos.TipoComandoPedido.*;

@Service
@Transactional(propagation = Propagation.REQUIRES_NEW)
class ComandoPendienteTransacciones {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final long[] DEMORAS_PARADA_MS = {300, 600, 60_000, 300_000, 900_000};
    private static final long[] DEMORAS_INICIO_MS = {60_000, 300_000, 900_000};

    private final ComandoPendienteRepository comandos;
    private final ParadaRepository paradas;
    private final InicioEntregaTransaccionalService inicio;
    private final ParadaFalloTransaccionalService resolucion;
    private final EntityManager entidades;

    ComandoPendienteTransacciones(ComandoPendienteRepository comandos, ParadaRepository paradas,
                                  InicioEntregaTransaccionalService inicio, ParadaFalloTransaccionalService resolucion,
                                  EntityManager entidades) {
        this.comandos = comandos;
        this.paradas = paradas;
        this.inicio = inicio;
        this.resolucion = resolucion;
        this.entidades = entidades;
    }

    List<String> prepararInicio(int idEntrega) {
        var validado = inicio.validarYBloquear(idEntrega);
        var itinerario = paradas.findByEntrega_IdEntregaOrderByOrdenAsc(idEntrega);
        if (itinerario.isEmpty()) {
            inicio.activar(validado);
        }
        return itinerario.stream()
                .map(p -> guardar(p.getCodParada(), idEntrega, p.getNroPedido(), INICIO,
                        new InicioRutaRequestDTO(idEntrega, p.getCodParada())))
                .toList();
    }

    Resolucion prepararEntrega(int codParada) {
        var preparada = resolucion.prepararEntrega(codParada);
        if (preparada.respuesta() != null) {
            return new Resolucion(null, preparada.respuesta());
        }
        var comando = preparada.comando();
        return new Resolucion(guardar(codParada, comando.idEntrega(), preparada.nroPedido(), ENTREGA, comando), null);
    }

    Resolucion prepararFallo(int codParada, String motivo) {
        var preparada = resolucion.preparar(codParada, motivo);
        if (preparada.yaConfirmada()) {
            return new Resolucion(null, preparada.respuesta());
        }
        var comando = new IntentoFallidoRequestDTO(preparada.idEntrega(), codParada, preparada.motivo(),
                preparada.fechaIntento());
        return new Resolucion(guardar(codParada, preparada.idEntrega(), preparada.nroPedido(), FALLO, comando), null);
    }

    private String guardar(int codParada, int idEntrega, int nroPedido, TipoComandoPedido tipo, Object contenido) {
        String clave = tipo.clave(codParada);
        TipoComandoPedido desenlaceAlternativo = tipo == ENTREGA ? FALLO : tipo == FALLO ? ENTREGA : null;
        if (desenlaceAlternativo != null && comandos.existsByCodParadaAndTipo(codParada, desenlaceAlternativo)) {
            throw new BusinessException(org.springframework.http.HttpStatus.CONFLICT,
                    backend.llegoya.commons.exception.ErrorCodes.TRANSICION_ESTADO_INVALIDA,
                    "La parada ya tiene un desenlace pendiente o confirmado.");
        }
        if (!comandos.existsById(clave)) {
            comandos.save(new ComandoPendiente(codParada, idEntrega, nroPedido, tipo,
                    JSON.writeValueAsString(contenido), CorrelationIdContext.getCurrentOrGenerate(),
                    Instant.now().plusSeconds(10)));
        }
        return clave;
    }

    @Transactional(readOnly = true)
    List<String> listos() {
        return comandos.buscarListos(List.of(PENDIENTE, EN_ENVIO), Instant.now(), PageRequest.of(0, 32));
    }

    Reclamo reclamar(String clave, boolean solicitud) {
        entidades.clear(); // La sesión web puede conservar una fila leída antes de que otro worker la confirme.
        ComandoPendiente comando = comandos.buscarConBloqueo(clave).orElseThrow();
        if (comando.fase() == CONFIRMADO || comando.fase() == REVISION) {
            return new Reclamo(null, comando);
        }
        Instant ahora = Instant.now();
        boolean primerEnvioSincrono = solicitud && comando.envios() == 0;
        if (!primerEnvioSincrono && comando.disponibleDesde().isAfter(ahora)) {
            return new Reclamo(null, comando);
        }
        if (comando.envios() >= demoras(comando.tipo()).length + 1) {
            comando.registrarFalla(null, null, noDisponible());
            return new Reclamo(null, comando);
        }
        return new Reclamo(comando.reclamar(ahora.plusSeconds(60)), comando);
    }

    boolean confirmar(Envio envio) {
        entidades.clear();
        ComandoPendiente comando = comandos.buscarConBloqueo(envio.clave()).orElseThrow();
        if (!comando.perteneceA(envio)) {
            return comando.fase() == CONFIRMADO;
        }
        switch (comando.tipo()) {
            case INICIO -> inicio.confirmar(comando);
            case ENTREGA -> {
                var dto = JSON.readValue(comando.payload(), ConfirmarEntregaRequestDTO.class);
                resolucion.confirmarEntrega(dto);
                comando.confirmar();
            }
            case FALLO -> {
                var dto = JSON.readValue(comando.payload(), IntentoFallidoRequestDTO.class);
                resolucion.confirmar(new ParadaFalloTransaccionalService.Preparacion(dto.codParada(), dto.idEntrega(),
                        envio.nroPedido(), dto.motivo(), dto.fechaIntento(), null));
                comando.confirmar();
            }
        }
        return true;
    }

    void fallar(Envio envio, boolean transitoria, Integer estadoRemoto, BusinessException error) {
        entidades.clear();
        ComandoPendiente comando = comandos.buscarConBloqueo(envio.clave()).orElseThrow();
        if (comando.perteneceA(envio)) {
            long[] demoras = demoras(comando.tipo());
            Instant proximo = transitoria && envio.numero() <= demoras.length
                    ? Instant.now().plusMillis(demoras[envio.numero() - 1]) : null;
            comando.registrarFalla(proximo, estadoRemoto, error);
        }
    }

    @Transactional(readOnly = true)
    ComandoPendiente consultarEstado(String clave) {
        entidades.clear();
        return comandos.findById(clave).orElseThrow();
    }

    @Transactional(readOnly = true)
    Entrega entregaIniciada(int idEntrega) {
        entidades.clear();
        Entrega entrega = inicio.buscar(idEntrega);
        entrega.getHistoricos().size();
        entrega.getVehiculo().getEstado().getNombre();
        return entrega;
    }

    @Transactional(readOnly = true)
    ParadaConsultaDTO paradaConfirmada(int codParada) {
        entidades.clear();
        return resolucion.consultar(codParada);
    }

    private static long[] demoras(TipoComandoPedido tipo) {
        return tipo == INICIO ? DEMORAS_INICIO_MS : DEMORAS_PARADA_MS;
    }

    static ExternalServiceUnavailableException noDisponible() {
        return new ExternalServiceUnavailableException("El servicio de pedidos no está disponible.");
    }

    record Reclamo(Envio envio, ComandoPendiente estado) {
    }

    record Resolucion(String clave, ParadaConsultaDTO respuesta) {
    }
}
