package backend.llegoya.entregas.mapper;

import backend.llegoya.entregas.dto.VehiculoDTO;
import backend.llegoya.entregas.entity.Vehiculo;
import org.springframework.stereotype.Component;

@Component
public class VehiculoMapper {
    public VehiculoDTO toDto(Vehiculo vehiculo) {
        return new VehiculoDTO(vehiculo.getCodMatricula(), vehiculo.getDeposito().getIdDeposito(),
                vehiculo.getEstado().getNombre(), vehiculo.getCapacidadPeso(), vehiculo.getCapacidadVolumen());
    }
}
