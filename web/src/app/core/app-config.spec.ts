import { loadAppConfig } from './app-config';

const respond = (body: unknown, status = 200) =>
  (async () => new Response(JSON.stringify(body), { status })) as unknown as typeof fetch;

describe('loadAppConfig', () => {
  it('reads the Keycloak settings', async () => {
    const config = { keycloakUrl: 'http://localhost:8081', realm: 'bid-takeoff', clientId: 'bta-web' };
    expect(await loadAppConfig(respond(config))).toEqual(config);
  });

  it('names the missing setting instead of failing later inside the login redirect', async () => {
    await expect(loadAppConfig(respond({ keycloakUrl: 'http://localhost:8081', realm: 'bid-takeoff' }))).rejects.toThrow(/clientId/);
  });

  it('fails clearly when the file is not served', async () => {
    await expect(loadAppConfig(respond({}, 404))).rejects.toThrow(/HTTP 404/);
  });
});
