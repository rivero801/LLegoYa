package backend.llegoya.entregas.pedidos;

public enum TipoComandoPedido {
    INICIO("inicio-ruta", "inicio-ruta"),
    ENTREGA("entrega", "entrega"),
    FALLO("intento-fallido", "fallo");

    private final String endpoint;
    private final String sufijo;

    TipoComandoPedido(String endpoint, String sufijo) {
        this.endpoint = endpoint;
        this.sufijo = sufijo;
    }

    public String endpoint() {
        return endpoint;
    }

    public String clave(int codParada) {
        return "parada-" + codParada + "-" + sufijo;
    }
}
