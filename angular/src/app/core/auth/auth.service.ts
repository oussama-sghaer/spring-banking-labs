import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { API_BASE_URL } from '../api';
import { UserInfo } from '../models';

interface TokenResponse {
  access_token: string;
  refresh_token: string;
  expires_in: number;
}

/**
 * Provided, and deliberately naive: lab A03 asks you to fix it. What is wrong is listed in A03's EXERCISE.md.
 * The mock API issues JWT-shaped tokens (POST /auth/token); LedgerFlow uses Keycloak with Code + PKCE instead.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly api = inject(API_BASE_URL);
  private readonly accessToken = signal<string | null>(localStorage.getItem('access_token'));

  readonly user = computed<UserInfo | null>(() => decode(this.accessToken()));
  readonly signedIn = computed(() => this.user() !== null);

  token(): string | null {
    return this.accessToken();
  }

  async login(username: string, password: string): Promise<void> {
    const tokens = await firstValueFrom(this.http.post<TokenResponse>(`${this.api}/auth/token`, { username, password }));
    localStorage.setItem('access_token', tokens.access_token);
    localStorage.setItem('refresh_token', tokens.refresh_token);
    this.accessToken.set(tokens.access_token);
  }

  /**
   * Exchanges the refresh token for a new access token and returns it (lab A03: single-flight, rotation).
   * Rejects when the refresh fails; the caller then signs the user out.
   */
  refresh(): Promise<string> {
    throw new Error('TODO(A03): AuthService.refresh');
  }

  logout(): void {
    this.accessToken.set(null);
  }

  hasRole(role: string): boolean {
    return this.user()?.roles.includes(role) ?? false;
  }
}

function decode(token: string | null): UserInfo | null {
  if (!token) return null;
  const claims = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
  return { username: claims.sub, name: claims.name, roles: claims.roles };
}
