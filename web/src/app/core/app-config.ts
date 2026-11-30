/** Read from /config.json at start-up, so one built image can be pointed at any Keycloak. */
export interface AppConfig {
  keycloakUrl: string;
  realm: string;
  clientId: string;
}

export async function loadAppConfig(fetchFn: typeof fetch = fetch): Promise<AppConfig> {
  const response = await fetchFn('/config.json', { cache: 'no-store' });
  if (!response.ok) {
    throw new Error(`Could not load /config.json (HTTP ${response.status})`);
  }
  const config = (await response.json()) as Partial<AppConfig>;
  for (const key of ['keycloakUrl', 'realm', 'clientId'] as const) {
    if (!config[key]) {
      throw new Error(`/config.json is missing "${key}"`);
    }
  }
  return config as AppConfig;
}
