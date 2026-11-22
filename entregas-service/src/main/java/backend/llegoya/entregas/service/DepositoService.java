package backend.llegoya.entregas.service;

import backend.llegoya.commons.dto.DepositoDTO;
import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ErrorCodes;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.ActualizarDepositoRequest;
import backend.llegoya.entregas.dto.CrearDepositoRequest;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.mapper.DepositoMapper;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional
public class DepositoService {
    private final DepositoRepository depositoRepository;
    private final VehiculoRepository vehiculoRepository;
    private final DepositoMapper mapper;

    public DepositoService(DepositoRepository depositoRepository, VehiculoRepository vehiculoRepository,
                           DepositoMapper mapper) {
        this.depositoRepository = depositoRepository;
        this.vehiculoRepository = vehiculoRepository;
        this.mapper = mapper;
    }

    public DepositoDTO crear(CrearDepositoRequest request) {
        return mapper.toDto(depositoRepository.save(mapper.toEntity(request.nombre().trim(), request.direccion())));
    }

    @Transactional(readOnly = true)
    public List<DepositoDTO> listar(boolean incluirInactivos) {
        List<Deposito> depositos = incluirInactivos
                ? depositoRepository.findAllByOrderByIdDepositoAsc() : depositoRepository.findByActivoTrue();
        return depositos.stream().map(mapper::toDto).toList();
    }

    @Transactional(readOnly = true)
    public DepositoDTO obtener(Integer id) {
        return mapper.toDto(buscar(id));
    }

    public DepositoDTO actualizar(Integer id, ActualizarDepositoRequest request) {
        Deposito deposito = buscar(id);
        if (!request.activo() && !Boolean.FALSE.equals(deposito.getActivo())) {
            validarSinVehiculos(id);
        }
        deposito.setNombre(request.nombre().trim());
        deposito.setActivo(request.activo());
        mapper.updateDireccion(deposito.getDireccion(), request.direccion());
        return mapper.toDto(depositoRepository.save(deposito));
    }

    public DepositoDTO cambiarEstado(Integer id, boolean activo) {
        Deposito deposito = buscar(id);
        if (!activo && !Boolean.FALSE.equals(deposito.getActivo())) validarSinVehiculos(id);
        deposito.setActivo(activo);
        return mapper.toDto(depositoRepository.save(deposito));
    }

    private Deposito buscar(Integer id) {
        return depositoRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("El depósito " + id + " no existe."));
    }

    private void validarSinVehiculos(Integer id) {
        if (vehiculoRepository.existsByDeposito_IdDeposito(id)) {
            throw new BusinessException(HttpStatus.CONFLICT, ErrorCodes.DEPOSITO_INCOMPATIBLE,
                    "No se puede desactivar un depósito que tiene vehículos asignados.");
        }
    }
}
