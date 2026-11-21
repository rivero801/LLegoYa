#!/bin/sh
set -eu

probe="t08_probe_$$"
pedidos_created=false
entregas_created=false

sql() {
    role=$1
    password_variable="$(printf '%s_PASSWORD' "$role" | tr '[:lower:]' '[:upper:]')"
    PGPASSWORD="$(printenv "$password_variable")" psql -X -qAt -v ON_ERROR_STOP=1 \
        -h 127.0.0.1 -d llegoya_db -U "$role"
}

execute() {
    printf '%s\n' "$2" | sql "$1"
}

expect_denied() {
    if result=$(printf '\\set VERBOSITY verbose\nBEGIN;\n%s\nROLLBACK;\n' "$2" | sql "$1" 2>&1); then
        printf 'Permiso indebido en el escenario %s (%s).\n' "$3" "$1" >&2
        exit 1
    fi
    case "$result" in
        *42501*) ;;
        *) printf 'Falló %s (%s) sin el SQLSTATE de permisos esperado.\n' "$3" "$1" >&2; exit 1 ;;
    esac
}

cleanup() {
    if "$pedidos_created"; then execute pedidos_migrator "DROP TABLE pedidos.$probe;"; fi
    if "$entregas_created"; then execute entregas_migrator "DROP TABLE entregas.$probe;"; fi
}
trap cleanup EXIT

execute pedidos_migrator "CREATE TABLE pedidos.$probe (id bigserial PRIMARY KEY, valor text NOT NULL);"
pedidos_created=true
execute entregas_migrator "CREATE TABLE entregas.$probe (id bigserial PRIMARY KEY, valor text NOT NULL);"
entregas_created=true

for own in pedidos entregas; do
    case "$own" in pedidos) other=entregas ;; entregas) other=pedidos ;; esac
    app="${own}_app"
    migrator="${own}_migrator"

    [ "$(execute "$app" "SELECT current_schema();")" = "$own" ]
    [ "$(execute "$app" "INSERT INTO $own.$probe (valor) VALUES ('inicial') RETURNING id;")" = '1' ]
    execute "$app" "UPDATE $own.$probe SET valor = 'editado' WHERE id = 1;"
    [ "$(execute "$app" "SELECT valor FROM $own.$probe WHERE id = 1;")" = 'editado' ]
    [ "$(execute "$app" "DELETE FROM $own.$probe WHERE id = 1 RETURNING id;")" = '1' ]

    for role in "$app" "$migrator"; do
        expect_denied "$role" "SELECT * FROM $other.$probe;" 'lectura cruzada'
        expect_denied "$role" "INSERT INTO $other.$probe (valor) VALUES ('bloqueado');" 'escritura cruzada'
        expect_denied "$role" "CREATE TABLE $other.${probe}_denegada (id integer);" 'DDL cruzado'
        expect_denied "$role" "CREATE TABLE public.${probe}_denegada (id integer);" 'DDL en public'
        expect_denied "$role" "SET ROLE ${other}_migrator;" 'asumir rol ajeno'
    done

    expect_denied "$app" "CREATE TABLE $own.${probe}_denegada (id integer);" 'DDL del runtime'
    expect_denied "$app" "ALTER TABLE $own.$probe ADD COLUMN denegada integer;" 'alteración del runtime'
    expect_denied "$app" "SET ROLE $migrator;" 'asumir el rol de migración'
    expect_denied "$app" "UPDATE $own.flyway_schema_history SET description = description WHERE false;" 'escritura del historial'
    [ "$(execute "$migrator" "SELECT count(*) FROM $own.flyway_schema_history WHERE success AND version = '1';")" = '1' ]
    printf 'OK %s: CRUD, secuencia, historial Flyway y aislamiento.\n' "$own"
done
