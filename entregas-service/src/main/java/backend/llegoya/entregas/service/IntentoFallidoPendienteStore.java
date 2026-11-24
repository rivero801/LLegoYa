package backend.llegoya.entregas.service;

import backend.llegoya.commons.dto.IntentoFallidoRequestDTO;
import backend.llegoya.entregas.entity.IntentoFallidoPendiente;
import backend.llegoya.entregas.entity.IntentoFallidoPendiente.EstadoOperacion;
import backend.llegoya.entregas.repository.IntentoFallidoPendienteRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class IntentoFallidoPendienteStore {
    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final IntentoFallidoPendienteRepository repository;

    public IntentoFallidoPendienteStore(IntentoFallidoPendienteRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public IntentoFallidoPendiente guardar(ParadaFalloTransaccionalService.Preparacion prep) {
        String payload = JSON.writeValueAsString(new IntentoFallidoRequestDTO(prep.idEntrega(), prep.codParada(),
                prep.motivo(), prep.fechaIntento()));
        String key = clave(prep.codParada());
        var existente = repository.findByClaveIdempotencia(key);
        if (existente.isPresent()) {
            IntentoFallidoPendiente op = existente.get();
            validarMismoComando(op, prep, payload);
            return op;
        }
        Instant ahora = Instant.now();
        IntentoFallidoPendiente op = new IntentoFallidoPendiente();
        op.setCodParada(prep.codParada());
        op.setNroPedido(prep.nroPedido());
        op.setIdEntrega(prep.idEntrega());
        op.setClaveIdempotencia(key);
        op.setPayload(payload);
        op.setEstado(EstadoOperacion.PENDING);
        op.setIntentos(0);
        op.setProximoIntentoEn(ahora);
        op.setFechaCreacion(ahora);
        op.setFechaActualizacion(ahora);
        return repository.saveAndFlush(op);
    }

    @Transactional
    public IntentoFallidoPendiente reclamar(Long id) {
        IntentoFallidoPendiente op = repository.findByIdForUpdate(id).orElse(null);
        if (op == null || op.getEstado() == EstadoOperacion.COMPLETED || op.getEstado() == EstadoOperacion.FAILED) {
            return op;
        }
        Instant ahora = Instant.now();
        if (op.getEstado() == EstadoOperacion.PROCESSING && op.getLeaseHasta() != null
                && op.getLeaseHasta().isAfter(ahora)) return null;
        if (op.getEstado() == EstadoOperacion.PENDING && op.getProximoIntentoEn().isAfter(ahora)) return null;
        op.setEstado(EstadoOperacion.PROCESSING);
        op.setIntentos(op.getIntentos() + 1);
        op.setLeaseHasta(ahora.plus(LEASE));
        op.setFechaActualizacion(ahora);
        return repository.save(op);
    }

    @Transactional
    public List<IntentoFallidoPendiente> reclamarRecuperables(int limite) {
        Instant ahora = Instant.now();
        List<IntentoFallidoPendiente> candidatas = repository.findRecuperablesForUpdate(ahora,
                List.of(EstadoOperacion.PENDING), List.of(EstadoOperacion.PROCESSING), PageRequest.of(0, limite));
        for (IntentoFallidoPendiente op : candidatas) {
            op.setEstado(EstadoOperacion.PROCESSING);
            op.setIntentos(op.getIntentos() + 1);
            op.setLeaseHasta(ahora.plus(LEASE));
            op.setFechaActualizacion(ahora);
        }
        return repository.saveAll(candidatas);
    }

    @Transactional
    public void completar(Long id) {
        IntentoFallidoPendiente op = repository.findByIdForUpdate(id).orElseThrow();
        op.setEstado(EstadoOperacion.COMPLETED);
        op.setLeaseHasta(null);
        op.setUltimoError(null);
        op.setFechaActualizacion(Instant.now());
    }

    @Transactional
    public void reintentar(Long id, Throwable error) {
        IntentoFallidoPendiente op = repository.findByIdForUpdate(id).orElseThrow();
        long segundos = Math.min(300, 5L << Math.min(Math.max(op.getIntentos() - 1, 0), 6));
        op.setEstado(EstadoOperacion.PENDING);
        op.setLeaseHasta(null);
        op.setProximoIntentoEn(Instant.now().plusSeconds(segundos));
        op.setUltimoError(mensaje(error));
        op.setFechaActualizacion(Instant.now());
    }

    @Transactional
    public void fallar(Long id, Throwable error) {
        IntentoFallidoPendiente op = repository.findByIdForUpdate(id).orElseThrow();
        op.setEstado(EstadoOperacion.FAILED);
        op.setLeaseHasta(null);
        op.setUltimoError(mensaje(error));
        op.setFechaActualizacion(Instant.now());
    }

    private static void validarMismoComando(IntentoFallidoPendiente op,
                                            ParadaFalloTransaccionalService.Preparacion prep, String payload) {
        if (!Objects.equals(op.getCodParada(), prep.codParada())
                || !Objects.equals(op.getNroPedido(), prep.nroPedido())
                || !Objects.equals(op.getIdEntrega(), prep.idEntrega())
                || !Objects.equals(op.getPayload(), payload)) {
            throw new IllegalStateException("La clave idempotente ya está asociada a otro comando.");
        }
    }

    static String clave(Integer codParada) { return "parada-" + codParada + "-fallo"; }

    private static String mensaje(Throwable error) {
        String mensaje = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
        return mensaje.length() <= 2000 ? mensaje : mensaje.substring(0, 2000);
    }
}
