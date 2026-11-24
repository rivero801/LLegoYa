package backend.llegoya.entregas.service;

import backend.llegoya.commons.exception.BusinessException;
import backend.llegoya.commons.exception.ResourceNotFoundException;
import backend.llegoya.entregas.dto.ActualizarVehiculoRequest;
import backend.llegoya.entregas.dto.CrearVehiculoRequest;
import backend.llegoya.entregas.entity.Deposito;
import backend.llegoya.entregas.entity.Estado;
import backend.llegoya.entregas.entity.Entrega;
import backend.llegoya.entregas.entity.HistoricoEstadoEntrega;
import backend.llegoya.entregas.entity.Vehiculo;
import backend.llegoya.entregas.entity.enums.EstadoVehiculo;
import backend.llegoya.entregas.mapper.VehiculoMapper;
import backend.llegoya.entregas.repository.DepositoRepository;
import backend.llegoya.entregas.repository.EntregaRepository;
import backend.llegoya.entregas.repository.EstadoRepository;
import backend.llegoya.entregas.repository.VehiculoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class VehiculoServiceTest {
    @Mock VehiculoRepository vehiculos;
    @Mock DepositoRepository depositos;
    @Mock EstadoRepository estados;
    @Mock EntregaRepository entregas;
    VehiculoService service;

    @BeforeEach void setUp() {
        service = new VehiculoService(vehiculos, depositos, estados, entregas, new VehiculoMapper());
    }

    @Test void creaDisponibleEnDepositoActivo() {
        configurarAlta();
        when(vehiculos.save(any())).thenAnswer(inv -> inv.getArgument(0));
        var creado = service.crear(new CrearVehiculoRequest("aa111bb", 1, 1200.0, 8.0));
        assertThat(creado.codMatricula()).isEqualTo("AA111BB");
        assertThat(creado.estado()).isEqualTo("DISPONIBLE");
    }

    @Test void rechazaMatriculaDuplicada() {
        when(vehiculos.existsByCodMatriculaIgnoreCase("AA111BB")).thenReturn(true);
        assertThatThrownBy(() -> service.crear(new CrearVehiculoRequest("AA111BB", 1, 1200.0, 8.0)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
    }

    @Test void rechazaDepositoInexistenteOInactivo() {
        when(vehiculos.existsByCodMatriculaIgnoreCase("AA111BB")).thenReturn(false);
        when(depositos.findByIdDepositoAndActivoTrue(1)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.crear(new CrearVehiculoRequest("AA111BB", 1, 1200.0, 8.0)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test void listaConFiltrosDeEstadoYDeposito() {
        when(vehiculos.findByEstadoAndDepositoOpcionales("DISPONIBLE", 1)).thenReturn(List.of());
        assertThat(service.listar("disponible", 1)).isEmpty();
        verify(vehiculos).findByEstadoAndDepositoOpcionales("DISPONIBLE", 1);
    }

    @Test void actualizaDatosYEstado() {
        Vehiculo vehiculo = vehiculo();
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        when(depositos.findByIdDepositoAndActivoTrue(2)).thenReturn(Optional.of(deposito(2)));
        when(vehiculos.existsByCodMatriculaIgnoreCaseAndCodMatriculaNot("BB222CC", "AA111BB")).thenReturn(false);
        when(vehiculos.save(any(Vehiculo.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var actual = service.actualizar("AA111BB", new ActualizarVehiculoRequest("BB222CC", 2, 1400.0, 9.0));
        assertThat(actual.codMatricula()).isEqualTo("BB222CC");
        assertThat(actual.depositoId()).isEqualTo(2);
        assertThat(actual.pesoMaximo()).isEqualTo(1400.0);
        assertThat(actual.volumenMaximo()).isEqualTo(9.0);
        assertThat(actual.estado()).isEqualTo("DISPONIBLE");
    }

    @Test void cambiaEstadoYBloqueaMantenimientoConEntregaActiva() {
        Vehiculo vehiculo = vehiculo();
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        when(estados.findByNombreAndAmbito("EN_MANTENIMIENTO", "VEHICULO"))
                .thenReturn(Optional.of(new Estado(4, "EN_MANTENIMIENTO", "VEHICULO")));
        when(entregas.findByVehiculo_CodMatricula("AA111BB")).thenReturn(List.of());
        when(vehiculos.save(any(Vehiculo.class))).thenAnswer(invocation -> invocation.getArgument(0));
        assertThat(service.cambiarEstado("AA111BB", EstadoVehiculo.EN_MANTENIMIENTO).estado())
                .isEqualTo("EN_MANTENIMIENTO");

        Entrega activa = new Entrega(vehiculo, java.time.LocalDateTime.now(), null);
        vehiculo.setEstado(new Estado(1, "DISPONIBLE", "VEHICULO"));
        activa.addHistorico(new backend.llegoya.entregas.entity.HistoricoEstadoEntrega(activa,
                new Estado(8, "EN_CURSO", "ENTREGA"), java.time.LocalDateTime.now(), null));
        when(entregas.findByVehiculo_CodMatricula("AA111BB")).thenReturn(List.of(activa));
        assertThatThrownBy(() -> service.cambiarEstado("AA111BB", EstadoVehiculo.EN_MANTENIMIENTO))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"AA111BB", "aa111bb", " Aa111bB "})
    void rechazaCambioDeDisponibilidadConEntregaPlanificada(String matricula) {
        Vehiculo vehiculo = vehiculo();
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        Entrega activa = new Entrega(vehiculo, null, null);
        activa.addHistorico(new backend.llegoya.entregas.entity.HistoricoEstadoEntrega(activa,
                new Estado(7, "PLANIFICADO", "ENTREGA"), java.time.LocalDateTime.now(), null));
        when(entregas.findByVehiculo_CodMatricula("AA111BB")).thenReturn(List.of(activa));
        assertThatThrownBy(() -> service.cambiarEstado(matricula, EstadoVehiculo.EN_MANTENIMIENTO))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus())
                .isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
        assertThat(vehiculo.getEstado().getNombre()).isEqualTo("DISPONIBLE");
        verify(vehiculos, never()).save(any());
    }

    @Test void permiteTransicionDeMantenimientoADisponible() {
        Vehiculo vehiculo = new Vehiculo("AA111BB", deposito(1),
                new Estado(4, "EN_MANTENIMIENTO", "VEHICULO"), 1200.0, 8.0);
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        when(estados.findByNombreAndAmbito("DISPONIBLE", "VEHICULO"))
                .thenReturn(Optional.of(new Estado(1, "DISPONIBLE", "VEHICULO")));
        when(entregas.findByVehiculo_CodMatricula("AA111BB")).thenReturn(List.of());
        when(vehiculos.save(any(Vehiculo.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(service.cambiarEstado("AA111BB", EstadoVehiculo.DISPONIBLE).estado()).isEqualTo("DISPONIBLE");
    }

    @Test void rechazaSolicitudDeEstadoEnViajePorCambioDeDisponibilidad() {
        assertThatThrownBy(() -> service.cambiarEstado("AA111BB", EstadoVehiculo.EN_VIAJE))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus())
                .isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
        verifyNoInteractions(vehiculos);
    }

    @Test void rechazaCambioDeDisponibilidadSiElVehiculoEstaEnViaje() {
        Vehiculo vehiculo = new Vehiculo("AA111BB", deposito(1),
                new Estado(2, "EN_VIAJE", "VEHICULO"), 1200.0, 8.0);
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        assertThatThrownBy(() -> service.cambiarEstado("AA111BB", EstadoVehiculo.DISPONIBLE))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus())
                .isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
        verifyNoInteractions(estados);
    }

    @Test void elegibilidadDeAsignacionRequiereEstadoDisponibleYSinEntregaActiva() {
        Vehiculo disponible = vehiculo();
        when(vehiculos.findById("AA111BB")).thenReturn(Optional.of(disponible));
        when(entregas.findByVehiculo_CodMatricula("AA111BB")).thenReturn(List.of());
        assertThat(service.obtenerDisponibleParaAsignacion("AA111BB")).isSameAs(disponible);

        for (String estado : List.of("EN_MANTENIMIENTO", "EN_VIAJE")) {
            Vehiculo noDisponible = new Vehiculo("AA111BB", deposito(1), new Estado(2, estado, "VEHICULO"),
                    1200.0, 8.0);
            when(vehiculos.findById("AA111BB")).thenReturn(Optional.of(noDisponible));
            assertThatThrownBy(() -> service.obtenerDisponibleParaAsignacion("AA111BB"))
                    .isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getStatus())
                    .isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
        }

        when(vehiculos.findById("AA111BB")).thenReturn(Optional.of(disponible));
        Entrega activa = new Entrega(disponible, java.time.LocalDateTime.now(), null);
        activa.addHistorico(new backend.llegoya.entregas.entity.HistoricoEstadoEntrega(activa,
                new Estado(8, "PLANIFICADO", "ENTREGA"), java.time.LocalDateTime.now(), null));
        when(entregas.findByVehiculo_CodMatricula("AA111BB")).thenReturn(List.of(activa));
        assertThatThrownBy(() -> service.obtenerDisponibleParaAsignacion("AA111BB"))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getStatus())
                .isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
    }

    @ParameterizedTest
    @EnumSource(value = EstadoVehiculo.class, names = {"DISPONIBLE", "EN_MANTENIMIENTO"})
    void bajaLogicaConservaElVehiculoYEsDefinitiva(EstadoVehiculo estadoInicial) {
        Vehiculo vehiculo = new Vehiculo("AA111BB", deposito(1),
                new Estado(1, estadoInicial.name(), "VEHICULO"), 1200.0, 8.0);
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        when(entregas.findByVehiculo_CodMatricula("AA111BB")).thenReturn(List.of());
        when(estados.findByNombreAndAmbito("DE_BAJA", "VEHICULO"))
                .thenReturn(Optional.of(new Estado(4, "DE_BAJA", "VEHICULO")));
        when(vehiculos.save(vehiculo)).thenReturn(vehiculo);

        assertThat(service.darDeBaja("AA111BB").estado()).isEqualTo("DE_BAJA");
        assertThatThrownBy(() -> service.cambiarEstado("AA111BB", EstadoVehiculo.DISPONIBLE))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(vehiculo.getEstado().getNombre()).isEqualTo("DE_BAJA");
        verify(vehiculos).save(vehiculo);
        verify(vehiculos, never()).delete(any());
    }

    @Test void rechazaBajaDeVehiculoComprometidoSinCambiarEstado() {
        Vehiculo vehiculo = vehiculo();
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        when(entregas.findByVehiculo_CodMatricula("AA111BB"))
                .thenReturn(List.of(entrega(vehiculo, "PLANIFICADO")));

        assertThatThrownBy(() -> service.darDeBaja("aa111bb"))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(vehiculo.getEstado().getNombre()).isEqualTo("DISPONIBLE");
        verify(vehiculos, never()).save(any());
        verify(vehiculos, never()).delete(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PLANIFICADO", "EN_CURSO"})
    void rechazaTrasladoDeDepositoConEntregaActivaSinCambiarCapacidades(String estadoEntrega) {
        Vehiculo vehiculo = vehiculo();
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        when(depositos.findByIdDepositoAndActivoTrue(2)).thenReturn(Optional.of(deposito(2)));
        when(entregas.findByVehiculo_CodMatricula("AA111BB"))
                .thenReturn(List.of(entrega(vehiculo, estadoEntrega)));

        assertThatThrownBy(() -> service.actualizar(" aa111bb ",
                new ActualizarVehiculoRequest("AA111BB", 2, 1400.0, 9.0)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(vehiculo.getDeposito().getIdDeposito()).isEqualTo(1);
        assertThat(vehiculo.getCapacidadPeso()).isEqualTo(1200.0);
        assertThat(vehiculo.getCapacidadVolumen()).isEqualTo(8.0);
        verify(vehiculos, never()).save(any());
    }

    @Test void rechazaRenombrarVehiculoParaConservarLaRelacionHistorica() {
        Vehiculo vehiculo = vehiculo();
        when(vehiculos.findWithLockByCodMatricula("AA111BB")).thenReturn(Optional.of(vehiculo));
        when(depositos.findByIdDepositoAndActivoTrue(1)).thenReturn(Optional.of(vehiculo.getDeposito()));
        when(entregas.findByVehiculo_CodMatricula("AA111BB"))
                .thenReturn(List.of(entrega(vehiculo, "FINALIZADO")));

        assertThatThrownBy(() -> service.actualizar("aa111bb",
                new ActualizarVehiculoRequest("BB222CC", 1, 1200.0, 8.0)))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
        assertThat(vehiculo.getCodMatricula()).isEqualTo("AA111BB");
        verify(vehiculos, never()).save(any());
        verify(vehiculos, never()).delete(any());
    }

    private static Entrega entrega(Vehiculo vehiculo, String estado) {
        Entrega entrega = new Entrega(vehiculo, null, null);
        entrega.addHistorico(new HistoricoEstadoEntrega(entrega, new Estado(estado, "ENTREGA"),
                LocalDateTime.now(), null));
        return entrega;
    }

    private void configurarAlta() {
        when(vehiculos.existsByCodMatriculaIgnoreCase("AA111BB")).thenReturn(false);
        when(depositos.findByIdDepositoAndActivoTrue(1)).thenReturn(Optional.of(deposito(1)));
        when(estados.findByNombreAndAmbito("DISPONIBLE", "VEHICULO"))
                .thenReturn(Optional.of(new Estado(1, "DISPONIBLE", "VEHICULO")));
    }

    private static Deposito deposito(Integer id) {
        Deposito deposito = new Deposito("Central", true, null);
        deposito.setIdDeposito(id);
        return deposito;
    }

    private static Vehiculo vehiculo() {
        return new Vehiculo("AA111BB", deposito(1), new Estado(1, "DISPONIBLE", "VEHICULO"), 1200.0, 8.0);
    }
}
