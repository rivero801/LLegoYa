-- Flyway crea su historial antes de aplicar V1. Estos permisos solo afectan objetos futuros.
ALTER DEFAULT PRIVILEGES FOR ROLE entregas_migrator IN SCHEMA entregas
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO entregas_app;

ALTER DEFAULT PRIVILEGES FOR ROLE entregas_migrator IN SCHEMA entregas
    GRANT USAGE ON SEQUENCES TO entregas_app;
