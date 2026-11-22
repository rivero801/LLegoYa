package backend.llegoya.entregas.mapper;

import backend.llegoya.commons.dto.DepositoDTO;
import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.entregas.dto.DireccionRequest;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Direccion;
import org.springframework.stereotype.Component;

@Component
public class DepositoMapper {
    public Deposito toEntity(String nombre, DireccionRequest request) {
        return new Deposito(nombre, true, toDireccion(request));
    }

    public Direccion toDireccion(DireccionRequest request) {
        return updateDireccion(new Direccion(), request);
    }

    public Direccion updateDireccion(Direccion direccion, DireccionRequest request) {
        direccion.setCalle(request.calle().trim());
        direccion.setAltura(request.altura());
        direccion.setPiso(request.piso());
        direccion.setDepartamento(request.departamento());
        direccion.setBarrio(request.barrio());
        direccion.setCiudad(request.ciudad().trim());
        direccion.setProvincia(request.provincia().trim());
        direccion.setCodigoPostal(request.codigoPostal().trim());
        direccion.setLatitud(request.latitud());
        direccion.setLongitud(request.longitud());
        return direccion;
    }

    public DepositoDTO toDto(Deposito deposito) {
        Direccion direccion = deposito.getDireccion();
        DireccionDTO direccionDto = new DireccionDTO(direccion.getIdDireccion(), direccion.getCalle(),
                direccion.getAltura(), direccion.getPiso(), direccion.getDepartamento(), direccion.getBarrio(),
                direccion.getCiudad(), direccion.getProvincia(), direccion.getCodigoPostal(),
                direccion.getLatitud(), direccion.getLongitud());
        return new DepositoDTO(deposito.getIdDeposito(), deposito.getNombre(), deposito.getActivo(), direccionDto);
    }
}
