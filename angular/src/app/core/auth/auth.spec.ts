import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

// Lab A03, provided: the auth service and interceptor, against a fake backend (HttpTestingController).
const API = 'http://localhost:3000';
const settle = () => new Promise((resolve) => setTimeout(resolve, 0));
const jwt = (id: string) => [btoa('{"alg":"none"}'), btoa(JSON.stringify({ sub: 'celine', name: 'Celine', roles: ['customer'], id })), 'x'].join('.');
const tokens = (id: string, refresh: string) => ({ access_token: jwt(id), refresh_token: refresh, token_type: 'Bearer', expires_in: 300 });

describe('A03 auth', () => {
  let auth: AuthService;
  let http: HttpClient;
  let backend: HttpTestingController;

  beforeEach(async () => {
    localStorage.clear();
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(),
        provideRouter([{ path: '**', children: [] }])],
    });
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    const login = auth.login('celine', 'lab-password');
    backend.expectOne(`${API}/auth/token`).flush(tokens('A', 'r1'));
    await login;
  });

  it('keeps tokens out of web storage', () => {
    expect(auth.signedIn()).toBe(true);
    expect(localStorage.length + sessionStorage.length).toBe(0);
  });

  it('sends the token to the bank API only', () => {
    for (const url of [`${API}/api/v1/me`, 'http://localhost:3001/rates', 'https://evil.example/collect',
      'http://localhost:3000.evil.example/api', 'http://localhost:30001/api']) {
      http.get(url).subscribe();
      const header = backend.expectOne(url).request.headers.get('Authorization');
      expect(header, url).toBe(url === `${API}/api/v1/me` ? `Bearer ${jwt('A')}` : null);
    }
  });

  it('refreshes once on 401 and retries the request with the new token', async () => {
    let body: unknown;
    http.get(`${API}/api/v1/me`).subscribe((b) => (body = b));
    backend.expectOne(`${API}/api/v1/me`).flush({ title: 'Unauthorized' }, { status: 401, statusText: 'Unauthorized' });
    await settle();
    const refresh = backend.expectOne(`${API}/auth/refresh`);
    expect(refresh.request.body).toEqual({ refresh_token: 'r1' });
    refresh.flush(tokens('B', 'r2'));
    await settle();
    const retry = backend.expectOne(`${API}/api/v1/me`);
    expect(retry.request.headers.get('Authorization')).toBe(`Bearer ${jwt('B')}`);
    retry.flush({ name: 'Celine' });
    expect(body).toEqual({ name: 'Celine' });
  });

  it('shares one refresh between concurrent 401s', async () => {
    http.get(`${API}/api/v1/accounts`).subscribe();
    http.get(`${API}/api/v1/me`).subscribe();
    for (const url of [`${API}/api/v1/accounts`, `${API}/api/v1/me`]) {
      backend.expectOne(url).flush({}, { status: 401, statusText: 'Unauthorized' });
    }
    await settle();
    const refreshes = backend.match(`${API}/auth/refresh`);
    expect(refreshes).toHaveLength(1);
    refreshes[0].flush(tokens('B', 'r2'));
    await settle();
    expect(backend.match((r) => r.headers.get('Authorization') === `Bearer ${jwt('B')}`)).toHaveLength(2);
  });

  it('signs out when the refresh fails, and passes the error on', async () => {
    let failed = false;
    http.get(`${API}/api/v1/me`).subscribe({ error: () => (failed = true) });
    backend.expectOne(`${API}/api/v1/me`).flush({}, { status: 401, statusText: 'Unauthorized' });
    await settle();
    backend.expectOne(`${API}/auth/refresh`).flush({}, { status: 401, statusText: 'Unauthorized' });
    await settle();
    expect(failed).toBe(true);
    expect(auth.signedIn()).toBe(false);
    expect(backend.match(`${API}/auth/refresh`)).toHaveLength(0);
  });
});
