-- Flyway crea su historial antes de aplicar V1. Estos permisos solo afectan objetos futuros.
ALTER DEFAULT PRIVILEGES FOR ROLE pedidos_migrator IN SCHEMA pedidos
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO pedidos_app;

ALTER DEFAULT PRIVILEGES FOR ROLE pedidos_migrator IN SCHEMA pedidos
    GRANT USAGE ON SEQUENCES TO pedidos_app;
