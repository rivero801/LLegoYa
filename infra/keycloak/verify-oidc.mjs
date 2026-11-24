import { createHash, createPublicKey, randomBytes, verify } from 'node:crypto';
import { once } from 'node:events';
import { createServer } from 'node:http';

const issuer = process.env.LLEGOYA_OIDC_ISSUER ?? 'http://127.0.0.1:8083/realms/llegoya';
const oidcBase = issuer + '/protocol/openid-connect';
const redirectUri = 'http://127.0.0.1:8090/callback';
const roles = ['ADMINISTRADOR', 'OPERADOR_LOGISTICO', 'REPARTIDOR'];

function check(condition, message) {
  if (!condition) throw new Error(message);
}

const randomValue = () => randomBytes(32).toString('base64url');

async function requestJson(url, options = {}) {
  const response = await fetch(url, {
    ...options,
    redirect: 'error',
    signal: AbortSignal.timeout(10_000)
  }).catch(() => { throw new Error('No se pudo consultar Keycloak local.'); });

  const data = await response.json().catch(() => {
    throw new Error('Keycloak no devolvió JSON (HTTP ' + response.status + ').');
  });
  return { status: response.status, data };
}

async function discover() {
  const { status, data } = await requestJson(issuer + '/.well-known/openid-configuration');
  check(status === 200 && data.issuer === issuer, 'Issuer o discovery inesperado.');
  check(data.authorization_endpoint === oidcBase + '/auth', 'Endpoint de autorización inesperado.');
  check(data.token_endpoint === oidcBase + '/token', 'Endpoint de token inesperado.');
  check(data.jwks_uri === oidcBase + '/certs', 'Endpoint JWKS inesperado.');
  check(data.code_challenge_methods_supported?.includes('S256'), 'S256 no anunciado.');

  const jwks = await requestJson(data.jwks_uri);
  check(jwks.status === 200 && jwks.data.keys?.some(key => key.alg === 'RS256' && key.use === 'sig'),
    'Falta una clave pública de firma RS256.');
  console.log('OK: discovery, issuer y JWKS.');
  return { metadata: data, keys: jwks.data.keys };
}

function verifyAccessToken(result, keys, clientId, audience, expectedRoles) {
  check(result.status === 200 && typeof result.data.access_token === 'string',
    'No se obtuvo un access token (HTTP ' + result.status + ').');
  const parts = result.data.access_token.split('.');
  check(parts.length === 3, 'Formato de access token inesperado.');
  const [encodedHeader, encodedClaims, signature] = parts;
  const header = JSON.parse(Buffer.from(encodedHeader, 'base64url').toString('utf8'));
  check(header.alg === 'RS256' && typeof header.kid === 'string', 'Algoritmo o kid inesperado.');
  const jwk = keys.find(key => key.kid === header.kid && key.alg === 'RS256' && key.use === 'sig');
  check(jwk, 'No se encontró la clave de firma en JWKS.');
  const publicKey = createPublicKey({ key: jwk, format: 'jwk' });
  check(verify('RSA-SHA256', Buffer.from(encodedHeader + '.' + encodedClaims),
    publicKey, Buffer.from(signature, 'base64url')), 'Firma JWT inválida.');

  const claims = JSON.parse(Buffer.from(encodedClaims, 'base64url').toString('utf8'));
  const audiences = Array.isArray(claims.aud) ? claims.aud : [claims.aud];
  const tokenRoles = claims.realm_access?.roles ?? [];
  const now = Math.floor(Date.now() / 1000);
  check(claims.iss === issuer && claims.azp === clientId, 'iss o azp inesperado.');
  check(audiences.length === 1 && audiences[0] === audience, 'Audiencia inesperada.');
  check(typeof claims.sub === 'string' && claims.sub && claims.typ === 'Bearer',
    'Sujeto o tipo de access token inesperado.');
  check(Number.isInteger(claims.exp) && claims.exp > now, 'Access token vencido o sin exp.');
  check(claims.nbf == null || (Number.isInteger(claims.nbf) && claims.nbf <= now),
    'Access token fuera de su período de validez.');
  check(Array.isArray(tokenRoles) && tokenRoles.length === expectedRoles.length
    && expectedRoles.every(role => tokenRoles.includes(role)), 'Roles de realm inesperados.');
  console.log('OK: vigencia restante (segundos): ' + (claims.exp - now) + '.');
  console.log('OK: firma y claims de ' + clientId + ', audiencia ' + audience
    + ', roles ' + (expectedRoles.join(', ') || 'ninguno') + '.');
}

async function getAuthorizationCode(authorizationEndpoint, verifier) {
  const state = randomValue();
  const nonce = randomValue();
  const challenge = createHash('sha256').update(verifier).digest('base64url');
  const url = new URL(authorizationEndpoint);
  url.search = new URLSearchParams({
    client_id: 'llegoya-web',
    response_type: 'code',
    redirect_uri: redirectUri,
    scope: 'openid',
    prompt: 'login',
    state,
    nonce,
    code_challenge: challenge,
    code_challenge_method: 'S256'
  }).toString();

  const callback = new URL(redirectUri);
  const server = createServer((request, response) => {
    const received = new URL(request.url, callback.origin);
    const code = received.searchParams.get('code');
    const valid = request.method === 'GET' && received.pathname === callback.pathname
      && received.searchParams.get('state') === state && code
      && !received.searchParams.has('error');
    response.writeHead(valid ? 200 : 400, {
      'Content-Type': 'text/plain; charset=utf-8',
      'Cache-Control': 'no-store',
      'Referrer-Policy': 'no-referrer'
    });
    response.end(valid ? 'Callback recibido. Volvé a la terminal.' : 'Callback inválido.');
    if (valid) server.emit('authorizationCode', code);
  });

  try {
    server.listen(Number(callback.port), callback.hostname);
    await once(server, 'listening');
    const code = once(server, 'authorizationCode', { signal: AbortSignal.timeout(180_000) });
    console.log('Abrí este enlace y autentícate con el usuario de prueba:\n' + url);
    return (await code)[0];
  } catch {
    throw new Error('El callback en 8090 no pudo completarse. Revisá el puerto y el login.');
  } finally {
    server.close();
  }
}

function requestToken(metadata, params, authorization) {
  return requestJson(metadata.token_endpoint, {
    method: 'POST',
    headers: authorization ? { Authorization: authorization } : {},
    body: new URLSearchParams(params)
  });
}

async function verifyUser(metadata, keys, mode, argument) {
  const verifier = randomValue();
  const code = await getAuthorizationCode(metadata.authorization_endpoint, verifier);
  const params = {
    grant_type: 'authorization_code',
    client_id: 'llegoya-web',
    redirect_uri: redirectUri,
    code
  };
  if (mode === 'user') params.code_verifier = verifier;
  const result = await requestToken(metadata, params);
  if (mode === 'pkce-negative') {
    check(result.status === 400 && result.data.error === 'invalid_grant'
      && !result.data.access_token, 'No se comprobó el rechazo del intercambio sin code_verifier.');
    console.log('OK: el intercambio sin code_verifier fue rechazado.');
    return;
  }
  verifyAccessToken(result, keys, 'llegoya-web', 'llegoya-api', [argument]);
}

async function verifyService(metadata, keys, clientId) {
  check(!process.stdin.isTTY, 'Pasá el secreto por entrada estándar según el README.');
  process.stdin.setEncoding('utf8');
  let input = '';
  for await (const chunk of process.stdin) input += chunk;
  const secret = input.trim();
  check(secret, 'Falta el secreto local del cliente.');
  const auth = value => 'Basic ' + Buffer.from(clientId + ':' + value).toString('base64');
  const params = { grant_type: 'client_credentials' };

  verifyAccessToken(await requestToken(metadata, params, auth(secret)),
    keys, clientId, 'llegoya-api-interna', ['INTERNAL_SERVICE']);
  const rejected = await requestToken(metadata, params, auth(randomValue()));
  check(rejected.status === 401 && ['unauthorized_client', 'invalid_client'].includes(rejected.data.error)
    && !rejected.data.access_token, 'No se comprobó el rechazo de un secreto incorrecto.');
  console.log('OK: Client Credentials rechazó el secreto incorrecto.');
}

try {
  const [mode, argument] = process.argv.slice(2);
  check(['discovery', 'user', 'pkce-negative', 'service'].includes(mode)
    && (mode === 'user' ? roles.includes(argument)
      : mode === 'service' ? [undefined, 'llegoya-interno', 'llegoya-pedidos'].includes(argument) : argument === undefined),
    'Uso: node verify-oidc.mjs discovery | user ROL | pkce-negative | service [llegoya-interno|llegoya-pedidos]');
  const { metadata, keys } = await discover();
  if (mode === 'user' || mode === 'pkce-negative') await verifyUser(metadata, keys, mode, argument);
  if (mode === 'service') await verifyService(metadata, keys, argument ?? 'llegoya-interno');
} catch (error) {
  console.error(error instanceof SyntaxError ? 'Respuesta o JWT con formato inválido.' : error.message);
  process.exitCode = 1;
}
