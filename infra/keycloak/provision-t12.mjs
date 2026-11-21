import { readFileSync } from 'node:fs';

const exportRealm = JSON.parse(readFileSync(new URL('./import/llegoya-realm.json', import.meta.url), 'utf8'));
const issuer = new URL(process.env.LLEGOYA_OIDC_ISSUER ?? 'http://127.0.0.1:8083/realms/llegoya');
const local = ['127.0.0.1', 'localhost', '[::1]'].includes(issuer.hostname);
if ((!local && issuer.protocol !== 'https:') || !['http:', 'https:'].includes(issuer.protocol)
    || issuer.username || issuer.password || issuer.search || issuer.hash || !issuer.pathname.endsWith('/realms/llegoya')) {
  throw new Error('Configurá un issuer HTTPS del realm llegoya, o usá HTTP por loopback local.');
}
if (process.stdin.isTTY) throw new Error('Pasá el token administrativo por stdin.');
const token = readFileSync(0, 'utf8').trim();
if (!token) throw new Error('Falta el token administrativo.');
const admin = new URL(issuer);
admin.pathname = issuer.pathname.replace(/\/realms\/llegoya$/, '/admin/realms/llegoya');

async function api(method, path, body, expected = [200]) {
  const response = await fetch(admin.href + path, {
    method,
    redirect: 'error',
    signal: AbortSignal.timeout(10_000),
    headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body)
  }).catch(() => { throw new Error('Keycloak no está disponible.'); });
  if (!expected.includes(response.status)) {
    throw new Error('Keycloak devolvió HTTP ' + response.status + ' durante ' + method + ' ' + path + '.');
  }
  return response.status === 200 ? await response.json() : undefined;
}

async function ensureRealmRole(role) {
  const path = '/roles/' + encodeURIComponent(role.name);
  const current = await api('GET', path, undefined, [200, 404]);
  if (current) return current;
  await api('POST', '/roles', role, [201]);
  return api('GET', path);
}

async function ensureMapping(path, role) {
  const current = await api('GET', path);
  if (!current.some(entry => entry.id === role.id)) {
    await api('POST', path, [role], [204]);
  }
}

async function ensureClient(desired) {
  const query = '/clients?clientId=' + encodeURIComponent(desired.clientId);
  let current = (await api('GET', query)).find(client => client.clientId === desired.clientId);
  if (!current) {
    await api('POST', '/clients', desired, [201]);
    current = (await api('GET', query)).find(client => client.clientId === desired.clientId);
  }
  if (!current) throw new Error('No se encontró el cliente técnico esperado.');

  // Los clientes existentes conservan el secreto y las propiedades ajenas a T12.
  const { protocolMappers, defaultClientScopes, optionalClientScopes, ...settings } = desired;
  if (Object.entries(settings).some(([key, value]) => JSON.stringify(current[key]) !== JSON.stringify(value))) {
    const update = { ...current, ...settings };
    delete update.secret;
    delete update.protocolMappers;
    await api('PUT', '/clients/' + current.id, update, [204]);
  }

  const base = '/clients/' + current.id;
  const mappers = await api('GET', base + '/protocol-mappers/models');
  for (const desiredMapper of protocolMappers) {
    const mapper = mappers.find(entry => entry.name === desiredMapper.name);
    if (!mapper) {
      await api('POST', base + '/protocol-mappers/models', desiredMapper, [201]);
    } else if (mapper.protocol !== desiredMapper.protocol || mapper.protocolMapper !== desiredMapper.protocolMapper
        || Object.entries(desiredMapper.config).some(([key, value]) => mapper.config?.[key] !== value)) {
      await api('PUT', base + '/protocol-mappers/models/' + mapper.id,
        { ...mapper, ...desiredMapper, config: { ...mapper.config, ...desiredMapper.config } }, [204]);
    }
  }
  return base;
}

async function provision() {
  const role = await ensureRealmRole(exportRealm.roles.realm.find(entry => entry.name === 'INTERNAL_SERVICE'));
  if (role.composite || role.clientRole) {
    throw new Error('INTERNAL_SERVICE debe ser un rol de realm sin roles compuestos.');
  }
  const desiredClients = exportRealm.clients.filter(client => client.serviceAccountsEnabled);
  for (const desired of desiredClients) {
    const client = await ensureClient(desired);
    const account = await api('GET', client + '/service-account-user');
    const path = '/users/' + account.id + '/role-mappings';
    const effective = await api('GET', path + '/realm/composite');
    const functional = ['OPERADOR_LOGISTICO', 'REPARTIDOR', 'ADMINISTRADOR'];
    const administrative = ['realm-management', 'master-realm', 'admin-cli'];
    const clientRoles = await Promise.all(administrative.map(async name => {
      const query = '/clients?clientId=' + encodeURIComponent(name);
      const candidate = (await api('GET', query)).find(entry => entry.clientId === name);
      return candidate ? await api('GET', path + '/clients/' + candidate.id + '/composite') : [];
    }));
    if (effective.some(entry => functional.includes(entry.name) || entry.name === 'admin')
        || clientRoles.some(roles => roles.length > 0)) {
      throw new Error('La cuenta técnica tiene roles ajenos a T12. Revisá su configuración antes de continuar.');
    }
    await ensureMapping(client + '/scope-mappings/realm', role);
    await ensureMapping(path + '/realm', role);
    console.log('OK: cliente, alcance y cuenta de servicio de ' + desired.clientId + '.');
  }
}

try {
  await provision();
} catch (error) {
  console.error(error instanceof SyntaxError ? 'Keycloak devolvió una respuesta inesperada.' : error.message);
  process.exitCode = 1;
}
