-- Referencia lógica: la entrega pertenece a entregas-service.
ALTER TABLE pedido
    ADD COLUMN id_entrega_actual INTEGER;
