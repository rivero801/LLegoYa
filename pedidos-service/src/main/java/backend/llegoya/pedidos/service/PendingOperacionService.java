package backend.llegoya.pedidos.service;

import backend.llegoya.pedidos.entity.PendingOperacion;
import backend.llegoya.pedidos.repository.PendingOperacionRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Service responsible for persisting and retrieving {@link PendingOperacion} instances.
 * Provides CRUD operations, state transitions and a scheduled retry processor.
 */
@Service
public class PendingOperacionService {

    private final PendingOperacionRepository repository;

    public PendingOperacionService(PendingOperacionRepository repository) {
        this.repository = repository;
    }

    /**
     * Persiste una operación pendiente antes de ejecutar la lógica real.
     * @param tipoOperacion nombre del tipo (e.g., "CREAR_PEDIDO")
     * @param payload datos necesarios para reproducir la operación (JSON)
     * @return la entidad persistida
     */
    @Transactional
    public PendingOperacion crearOperacion(String tipoOperacion, String payload) {
        // Evita duplicados si ya fue completada previamente
        repository.findByTipoOperacionAndPayloadAndEstado(tipoOperacion, payload, "COMPLETED")
                .ifPresent(existing -> {
                    throw new IllegalStateException("Operación ya completada previamente: " + existing.getId());
                });
        PendingOperacion operacion = new PendingOperacion();
        operacion.setTipoOperacion(tipoOperacion);
        operacion.setPayload(payload);
        operacion.setEstado("PENDING");
        operacion.setIntentos(0);
        operacion.setMensajeError(null);
        return repository.save(operacion);
    }

    /** Busca una operación pendiente por su identificador interno. */
    public Optional<PendingOperacion> buscarPorId(Long id) {
        return repository.findById(id);
    }

    /** Obtiene todas las operaciones pendientes. */
    public List<PendingOperacion> listarTodas() {
        return repository.findAll();
    }

    /** Marca la operación como completada. */
    @Transactional
    public void marcarCompletada(Long id) {
        repository.findById(id).ifPresent(op -> {
            op.setEstado("COMPLETED");
            op.setIntentos(op.getIntentos() + 1);
            repository.save(op);
        });
    }

    /** Marca la operación como fallida y registra el mensaje de error. */
    @Transactional
    public void marcarFallida(Long id, String mensaje) {
        repository.findById(id).ifPresent(op -> {
            op.setEstado("FAILED");
            op.setIntentos(op.getIntentos() + 1);
            op.setMensajeError(mensaje);
            repository.save(op);
        });
    }

    /** Scheduler que re‑intenta todas las operaciones pendientes.
     * Ejecuta cada minuto (cron expression configurable). */
    @Scheduled(cron = "0 * * * * *") // cada minuto
    @Transactional(readOnly = true)
    public void procesarPendientes() {
        List<PendingOperacion> pendientes = repository.findByEstado("PENDING");
        for (PendingOperacion operacion : pendientes) {
            try {
                // Lógica de re‑intento simplificada: imprimir y marcar completada.
                System.out.println("[T35] Reintentando operación " + operacion.getId() + " tipo=" + operacion.getTipoOperacion());
                // Aquí se podría deserializar el payload y volver a ejecutar la acción real.
                // Por simplicidad, consideramos que el reintento siempre tiene éxito.
                marcarCompletada(operacion.getId());
            } catch (Exception e) {
                marcarFallida(operacion.getId(), e.getMessage());
            }
        }
    }
}
