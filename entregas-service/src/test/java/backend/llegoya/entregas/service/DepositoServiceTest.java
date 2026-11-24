package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.ActualizarDepositoRequest;
import backend.llegoya.entregas.dto.CrearDepositoRequest;
import backend.llegoya.entregas.dto.DireccionRequest;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Direccion;
import backend.llegoya.entregas.mapper.DepositoMapper;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DepositoServiceTest {
    @Mock DepositoRepository depositos;
    @Mock VehiculoRepository vehiculos;
    DepositoService service;

    @BeforeEach void setUp() { service = new DepositoService(depositos, vehiculos, new DepositoMapper()); }

    @Test void creaActivoConDireccion() {
        when(depositos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var creado = service.crear(new CrearDepositoRequest("Central", direccion()));
        assertThat(creado.activo()).isTrue();
        assertThat(creado.direccion().calle()).isEqualTo("Rivadavia");
    }

    @Test void listaPorDefectoSoloActivosYPermiteInactivos() {
        when(depositos.findByActivoTrue()).thenReturn(List.of());
        when(depositos.findAllByOrderByIdDepositoAsc()).thenReturn(List.of());
        service.listar(false);
        service.listar(true);
        verify(depositos).findByActivoTrue();
        verify(depositos).findAllByOrderByIdDepositoAsc();
    }

    @Test void obtenerInexistenteDevuelve404() {
        when(depositos.findById(9)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.obtener(9)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test void actualizaDepositoYDireccion() {
        Deposito deposito = deposito();
        when(depositos.findById(1)).thenReturn(Optional.of(deposito));
        when(depositos.save(deposito)).thenReturn(deposito);
        var actualizado = service.actualizar(1, new ActualizarDepositoRequest("Nuevo", true, direccion()));
        assertThat(actualizado.nombre()).isEqualTo("Nuevo");
        assertThat(actualizado.direccion().ciudad()).isEqualTo("Córdoba");
    }

    @Test void bajaLogicaYConflictoConVehiculos() {
        Deposito deposito = deposito();
        when(depositos.findById(1)).thenReturn(Optional.of(deposito));
        when(vehiculos.existsByDeposito_IdDeposito(1)).thenReturn(false);
        when(depositos.save(deposito)).thenReturn(deposito);
        assertThat(service.cambiarEstado(1, false).activo()).isFalse();

        deposito.setActivo(true);
        when(vehiculos.existsByDeposito_IdDeposito(1)).thenReturn(true);
        assertThatThrownBy(() -> service.cambiarEstado(1, false)).isInstanceOf(BusinessException.class);
    }

    @Test void actualizarNoDesactivaNiModificaUnDepositoConVehiculosAsignados() {
        Deposito deposito = deposito();
        when(depositos.findById(1)).thenReturn(Optional.of(deposito));
        when(vehiculos.existsByDeposito_IdDeposito(1)).thenReturn(true);

        assertThatThrownBy(() -> service.actualizar(1, new ActualizarDepositoRequest("Nuevo", false, direccion())))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(deposito.getActivo()).isTrue();
        assertThat(deposito.getNombre()).isEqualTo("Anterior");
        assertThat(deposito.getDireccion().getCalle()).isEqualTo("Otra");
        verify(depositos, never()).save(any());
    }

    private static Deposito deposito() {
        Deposito d = new Deposito("Anterior", true,
                new Direccion("Otra", 10, null, null, null, "Rosario", "Santa Fe", "2000", -32.9, -60.6));
        d.setIdDeposito(1);
        d.getDireccion().setIdDireccion(3);
        return d;
    }

    private static DireccionRequest direccion() {
        return new DireccionRequest("Rivadavia", 100, null, null, null, "Córdoba", "Córdoba", "5000", -31.4, -64.2);
    }
}
