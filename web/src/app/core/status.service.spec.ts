import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { StatusService } from './status.service';

describe('StatusService', () => {
  let service: StatusService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(StatusService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reports a service that answered through the gateway', async () => {
    const result = firstValueFrom(service.ping('ingestion'));
    http.expectOne('/api/ingestion/ping').flush({ service: 'ingestion-service', user: 'estimator', roles: ['ROLE_estimator'] });
    expect(await result).toEqual({ key: 'ingestion', state: 'up', detail: 'ingestion-service answered estimator' });
  });

  it('tells a missing role apart from a service that is down', async () => {
    const forbidden = firstValueFrom(service.ping('search'));
    http.expectOne('/api/search/ping').flush('', { status: 403, statusText: 'Forbidden' });
    expect((await forbidden).state).toBe('forbidden');

    const down = firstValueFrom(service.ping('sync'));
    http.expectOne('/api/sync/ping').flush('', { status: 503, statusText: 'Service Unavailable' });
    expect(await down).toEqual({ key: 'sync', state: 'down', detail: 'HTTP 503' });
  });
});
