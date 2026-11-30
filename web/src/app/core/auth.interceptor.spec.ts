import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let token: string | undefined;

  beforeEach(() => {
    token = 'abc.def.ghi';
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { token: async () => token } },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  /** The interceptor waits for the token promise, so let it resolve before looking for the request. */
  const settle = () => new Promise((resolve) => setTimeout(resolve));

  it('adds the bearer token to calls to our API', async () => {
    http.get('/api/search/ping').subscribe();
    await settle();
    expect(backend.expectOne('/api/search/ping').request.headers.get('Authorization')).toBe('Bearer abc.def.ghi');
  });

  it('never sends the token anywhere else', async () => {
    http.get('https://example.com/data').subscribe();
    http.get('/config.json').subscribe();
    await settle();
    expect(backend.expectOne('https://example.com/data').request.headers.has('Authorization')).toBe(false);
    expect(backend.expectOne('/config.json').request.headers.has('Authorization')).toBe(false);
  });

  it('sends the request without a header when there is no token', async () => {
    token = undefined;
    http.get('/api/search/ping').subscribe();
    await settle();
    expect(backend.expectOne('/api/search/ping').request.headers.has('Authorization')).toBe(false);
  });
});
