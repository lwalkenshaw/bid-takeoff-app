import { Injectable, signal } from '@angular/core';
import Keycloak from 'keycloak-js';
import { loadAppConfig } from './app-config';

export interface CurrentUser {
  username: string;
  name: string;
  roles: string[];
}

/**
 * Login through Keycloak: authorization code flow with PKCE. The app never sees a password and
 * holds no client secret. Tokens stay in memory, so a page reload goes back through Keycloak,
 * which answers at once while its own session is alive.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private keycloak?: Keycloak;
  readonly user = signal<CurrentUser | null>(null);

  /** Runs before the app renders. Redirects to the Keycloak login page if there is no session. */
  async init(): Promise<void> {
    const config = await loadAppConfig();
    this.keycloak = new Keycloak({ url: config.keycloakUrl, realm: config.realm, clientId: config.clientId });
    const authenticated = await this.keycloak.init({
      onLoad: 'login-required',
      pkceMethod: 'S256',
      checkLoginIframe: false,
    });
    if (authenticated) {
      const claims = this.keycloak.tokenParsed ?? {};
      this.user.set({
        username: (claims['preferred_username'] as string) ?? '',
        name: (claims['name'] as string) ?? (claims['preferred_username'] as string) ?? '',
        roles: this.keycloak.realmAccess?.roles ?? [],
      });
    }
  }

  /** A token that is valid for at least the next 30 seconds, refreshed first if it is about to expire. */
  async token(): Promise<string | undefined> {
    if (!this.keycloak?.authenticated) {
      return undefined;
    }
    try {
      await this.keycloak.updateToken(30);
    } catch {
      // The refresh token has expired too: the session is over, so log in again.
      await this.keycloak.login();
      return undefined;
    }
    return this.keycloak.token;
  }

  hasRole(role: string): boolean {
    return this.user()?.roles.includes(role) ?? false;
  }

  logout(): Promise<void> {
    return this.keycloak?.logout({ redirectUri: window.location.origin }) ?? Promise.resolve();
  }
}
