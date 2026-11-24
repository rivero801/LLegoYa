package backend.llegoya.entregas.service;

import backend.llegoya.commons.dto.DireccionDTO;
import backend.llegoya.commons.dto.EntregaPlanificadaResponseDTO;
import backend.llegoya.commons.dto.PedidoResumenDTO;
import backend.llegoya.commons.dto.PlanificarEntregaRequestDTO;
import backend.llegoya.commons.exception.ConflictException;
import backend.llegoya.commons.exception.ExternalServiceUnavailableException;
import backend.llegoya.entregas.entity.Direccion;
import backend.llegoya.entregas.geocoding.Coordenadas;
import backend.llegoya.entregas.geocoding.Geocodificador;
import backend.llegoya.entregas.routing.PuntoRuta;
import backend.llegoya.entregas.routing.Ruteador;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PlanificacionService {
    private final PlanificacionValidacionService validacion;
    private final Geocodificador geocodificador;
    private final Ruteador ruteador;
    private final ClimaService clima;
    private final PlanificacionPersistencia persistencia;

    public PlanificacionService(PlanificacionValidacionService validacion, Geocodificador geocodificador,
                                Ruteador ruteador, ClimaService clima, PlanificacionPersistencia persistencia) {
        this.validacion = validacion;
        this.geocodificador = geocodificador;
        this.ruteador = ruteador;
        this.clima = clima;
        this.persistencia = persistencia;
    }

    public EntregaPlanificadaResponseDTO planificar(PlanificarEntregaRequestDTO solicitud) {
        var validada = validacion.validar(solicitud);
        Coordenadas origen = resolverCoordenadas(direccionDelDeposito(validada.deposito().getDireccion()));
        List<Destino> destinos = validada.pedidos().stream().map(this::resolverDestino).toList();
        var ruta = ruteador.calcularRuta(puntoRuta(origen),
                destinos.stream().map(Destino::coordenadas).map(PlanificacionService::puntoRuta).toList());
        List<Destino> ordenados = ruta.ordenDestinos().stream().map(destinos::get).toList();

        // La API horaria necesita una ventana positiva incluso si el recorrido es de duración cero.
        Duration ventana = Duration.ofMillis(Math.max(1L, (long) Math.ceil(ruta.duracionSegundos() * 1000)));
        var puntosClimaticos = new LinkedHashSet<Coordenadas>();
        puntosClimaticos.add(origen);
        ordenados.forEach(destino -> puntosClimaticos.add(destino.coordenadas()));
        puntosClimaticos.forEach(punto -> clima.verificarApto(punto, ventana));

        try {
            return persistencia.crear(validada, ruta, ordenados);
        } catch (PlanificacionPersistencia.ColisionReserva colision) {
            throw new ConflictException(colision.codigo, colision.getMessage(), colision);
        }
    }

    private Destino resolverDestino(PedidoResumenDTO pedido) {
        DireccionDTO direccion = pedido.direccionDestino();
        if (direccion == null || direccion.idDireccion() == null || direccion.idDireccion() <= 0) {
            throw new ExternalServiceUnavailableException("Pedidos-service no devolvió el identificador de destino.");
        }
        Coordenadas punto = resolverCoordenadas(direccion);
        var resuelta = new DireccionDTO(direccion.idDireccion(), direccion.calle(), direccion.altura(),
                direccion.piso(), direccion.departamento(), direccion.barrio(), direccion.ciudad(),
                direccion.provincia(), direccion.codigoPostal(), punto.latitud(), punto.longitud());
        return new Destino(pedido.nroPedido(), resuelta, punto);
    }

    private Coordenadas resolverCoordenadas(DireccionDTO direccion) {
        if (direccion.latitud() != null && direccion.longitud() != null) {
            return new Coordenadas(direccion.latitud(), direccion.longitud());
        }
        return geocodificador.geocodificar(direccion);
    }

    private static PuntoRuta puntoRuta(Coordenadas punto) {
        return new PuntoRuta(punto.latitud(), punto.longitud());
    }

    private static DireccionDTO direccionDelDeposito(Direccion direccion) {
        return new DireccionDTO(direccion.getIdDireccion(), direccion.getCalle(), direccion.getAltura(),
                direccion.getPiso(), direccion.getDepartamento(), direccion.getBarrio(), direccion.getCiudad(),
                direccion.getProvincia(), direccion.getCodigoPostal(), direccion.getLatitud(), direccion.getLongitud());
    }

    record Destino(Integer nroPedido, DireccionDTO direccion, Coordenadas coordenadas) {}
}
