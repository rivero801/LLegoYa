package backend.llegoya.commons.dto;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ContratosT04JsonTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final DireccionDTO DIRECCION_DEPOSITO = new DireccionDTO(
            10, "Av. Colón", 1250, null, null, "Alberdi", "Córdoba", "Córdoba", "X5000",
            -31.4125, -64.1982);
    private static final DireccionDTO DESTINO_101 = new DireccionDTO(
            88, "Av. Rafael Núñez", 4320, null, null, "Cerro de las Rosas", "Córdoba", "Córdoba", "X5009",
            null, null);
    private static final DireccionDTO DESTINO_102 = new DireccionDTO(
            89, "Bv. San Juan", 650, "3", "B", "Nueva Córdoba", "Córdoba", "Córdoba", "X5000",
            null, null);
    private static final ParadaPlanificadaDTO PARADA_501 = new ParadaPlanificadaDTO(
            501, 102, 1, "PENDIENTE",
            new DireccionDTO(89, "Bv. San Juan", 650, "3", "B", "Nueva Córdoba", "Córdoba", "Córdoba",
                    "X5000", -31.4201, -64.1888));
    private static final ParadaPlanificadaDTO PARADA_502 = new ParadaPlanificadaDTO(
            502, 101, 2, "PENDIENTE",
            new DireccionDTO(88, "Av. Rafael Núñez", 4320, null, null, "Cerro de las Rosas", "Córdoba",
                    "Córdoba", "X5009", -31.3662, -64.2345));

    @Test
    void direccionConCamposNulosYCoordenadas() throws IOException {
        assertRoundTrip(fixture("deposito").get("direccion"), DireccionDTO.class, DIRECCION_DEPOSITO);
        assertRoundTrip(fixture("pedidos-por-lote").get(0).get("direccionDestino"),
                DireccionDTO.class, DESTINO_101);
    }

    @Test
    void depositoConDireccionAnidada() throws IOException {
        assertRoundTrip(fixture("deposito"), DepositoDTO.class,
                new DepositoDTO(4, "Depósito Central Córdoba", true, DIRECCION_DEPOSITO));
    }

    @Test
    void loteDePedidosConOrdenDecimalesYFragilidad() throws IOException {
        JsonNode contrato = fixture("pedidos-por-lote");
        List<PedidoResumenDTO> expected = List.of(
                new PedidoResumenDTO(101, 4, "PENDIENTE", 12.5, 0.08, true, DESTINO_101),
                new PedidoResumenDTO(102, 4, "PENDIENTE", 8.0, 0.05, false, DESTINO_102));

        List<PedidoResumenDTO> actual = JSON.readValue(contrato.toString(), new TypeReference<>() {});
        assertEquals(expected, actual);
        assertJsonEquals(contrato, expected);
    }

    @Test
    void inicioDeRuta() throws IOException {
        assertRoundTrip(fixture("inicio-ruta"), InicioRutaRequestDTO.class, new InicioRutaRequestDTO(70, 501));
    }

    @Test
    void confirmacionDeEntregaConFechaUtc() throws IOException {
        assertRoundTrip(fixture("confirmar-entrega"), ConfirmarEntregaRequestDTO.class,
                new ConfirmarEntregaRequestDTO(70, 501, Instant.parse("2026-11-20T14:35:00Z")));
    }

    @Test
    void intentoFallidoConMotivoYFechaUtc() throws IOException {
        assertRoundTrip(fixture("intento-fallido"), IntentoFallidoRequestDTO.class,
                new IntentoFallidoRequestDTO(70, 501, "Domicilio cerrado, nadie responde",
                        Instant.parse("2026-11-20T15:10:00Z")));
    }

    @Test
    void resultadoDeIntentoFallidoConContador() throws IOException {
        assertRoundTrip(fixture("resultado-intento-pedido"), ResultadoIntentoPedidoDTO.class,
                new ResultadoIntentoPedidoDTO(101, 3, "DEVUELTO"));
    }

    @Test
    void solicitudDePlanificacionConListaOrdenadaDePedidos() throws IOException {
        assertRoundTrip(fixture("planificar-entrega"), PlanificarEntregaRequestDTO.class,
                new PlanificarEntregaRequestDTO(4, "AE123BC", List.of(101, 102)));
    }

    @Test
    void paradaPlanificadaConDireccionDeDestino() throws IOException {
        assertRoundTrip(fixture("entrega-planificada").get("paradas").get(0),
                ParadaPlanificadaDTO.class, PARADA_501);
    }

    @Test
    void entregaPlanificadaConFechaUtcYOrdenDeVisita() throws IOException {
        assertRoundTrip(fixture("entrega-planificada"), EntregaPlanificadaResponseDTO.class,
                new EntregaPlanificadaResponseDTO(70, 4, "AE123BC", "PLANIFICADO",
                        Instant.parse("2026-11-20T14:10:00Z"), List.of(PARADA_501, PARADA_502)));
    }

    @Test
    void conservaLosValoresQueDebenValidarLosServicios() {
        JsonNode planificacionInvalida = JSON.readTree("""
                {"idDeposito":0,"codMatricula":"","pedidosIds":[101,101]}
                """);
        assertRoundTrip(planificacionInvalida, PlanificarEntregaRequestDTO.class,
                new PlanificarEntregaRequestDTO(0, "", List.of(101, 101)));

        JsonNode intentoSinMotivo = JSON.readTree("""
                {"idEntrega":70,"codParada":501,"motivo":"","fechaIntento":"2026-11-20T15:10:00Z"}
                """);
        assertRoundTrip(intentoSinMotivo, IntentoFallidoRequestDTO.class,
                new IntentoFallidoRequestDTO(70, 501, "", Instant.parse("2026-11-20T15:10:00Z")));
    }

    private static JsonNode fixture(String name) throws IOException {
        String path = "/contratos-t04/" + name + ".json";
        try (InputStream stream = ContratosT04JsonTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return JSON.readTree(stream);
        }
    }

    private static <T> void assertRoundTrip(JsonNode contrato, Class<T> type, T expected) {
        assertEquals(expected, JSON.treeToValue(contrato, type));
        assertJsonEquals(contrato, expected);
    }

    private static void assertJsonEquals(JsonNode contrato, Object value) {
        assertEquals(contrato, JSON.readTree(JSON.writeValueAsString(value)));
    }
}
