\set ON_ERROR_STOP on
\set VERBOSITY terse
\getenv pedidos_app_password PEDIDOS_APP_PASSWORD
\getenv pedidos_migrator_password PEDIDOS_MIGRATOR_PASSWORD
\getenv entregas_app_password ENTREGAS_APP_PASSWORD
\getenv entregas_migrator_password ENTREGAS_MIGRATOR_PASSWORD

BEGIN;
SET LOCAL log_statement = 'none';
SET LOCAL log_min_error_statement = 'panic';
SET LOCAL password_encryption = 'scram-sha-256';

REVOKE ALL ON DATABASE llegoya_db FROM PUBLIC;
REVOKE ALL ON SCHEMA public FROM PUBLIC;

CREATE ROLE pedidos_app LOGIN NOINHERIT PASSWORD :'pedidos_app_password';
CREATE ROLE pedidos_migrator LOGIN NOINHERIT PASSWORD :'pedidos_migrator_password';
GRANT CONNECT ON DATABASE llegoya_db TO pedidos_app, pedidos_migrator;

CREATE SCHEMA pedidos AUTHORIZATION pedidos_migrator;
GRANT USAGE ON SCHEMA pedidos TO pedidos_app;
ALTER ROLE pedidos_app IN DATABASE llegoya_db SET search_path = pedidos;
ALTER ROLE pedidos_migrator IN DATABASE llegoya_db SET search_path = pedidos;

CREATE ROLE entregas_app LOGIN NOINHERIT PASSWORD :'entregas_app_password';
CREATE ROLE entregas_migrator LOGIN NOINHERIT PASSWORD :'entregas_migrator_password';
GRANT CONNECT ON DATABASE llegoya_db TO entregas_app, entregas_migrator;

CREATE SCHEMA entregas AUTHORIZATION entregas_migrator;
GRANT USAGE ON SCHEMA entregas TO entregas_app;
ALTER ROLE entregas_app IN DATABASE llegoya_db SET search_path = entregas;
ALTER ROLE entregas_migrator IN DATABASE llegoya_db SET search_path = entregas;

COMMIT;
