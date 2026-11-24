// Service for handling pending operations (persistencia de intentos fallidos)
/**
 * Service responsible for persisting and retrieving {@link backend.llegoya.pedidos.entity.PendingOperacion}
 * instances. It provides basic CRUD operations needed for the T35 feature.
 *
 * <p>All methods are transactional where appropriate. The {@code guardar}
 * method relies on the entity's {@code @PrePersist} callback to set audit
 * timestamps, ensuring compliance with audit requirements.</p>
 */
package backend.llegoya.pedidos.service;


import backend.llegoya.pedidos.entity.PendingOperacion;
import backend.llegoya.pedidos.repository.PendingOperacionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class PendingOperacionService {

    private final PendingOperacionRepository repository;

    public PendingOperacionService(PendingOperacionRepository repository) {
        this.repository = repository;
    }

    /**
     * Guarda una nueva operación pendiente.
     */
    @Transactional
    public PendingOperacion guardar(PendingOperacion operacion) {
        // La entidad maneja timestamps mediante @PrePersist/@PreUpdate
        return repository.save(operacion);
    }

    /**
     * Busca una operación pendiente por su identificador interno.
     */
    public Optional<PendingOperacion> buscarPorId(Long id) {
        return repository.findById(id);
    }

    /**
     * Obtiene todas las operaciones pendientes.
     */
    public List<PendingOperacion> listarTodas() {
        return repository.findAll();
    }
}
