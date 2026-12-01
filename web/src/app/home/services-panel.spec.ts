import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { ServiceKey, ServiceStatus, StatusService } from '../core/status.service';
import { ServicesPanel } from './services-panel';

describe('ServicesPanel', () => {
  let results: Partial<Record<ServiceKey, ServiceStatus>>;

  beforeEach(async () => {
    results = {};
    await TestBed.configureTestingModule({
      imports: [ServicesPanel],
      providers: [
        {
          provide: StatusService,
          useValue: {
            ping: (key: ServiceKey) => of(results[key] ?? { key, state: 'up', detail: `${key}-service answered estimator` }),
          },
        },
      ],
    }).compileComponents();
  });

  async function render() {
    const fixture = TestBed.createComponent(ServicesPanel);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('lists all four services with what each answered', async () => {
    const rows = (await render()).querySelectorAll('.services li');
    expect(rows.length).toBe(4);
    expect(rows[0].textContent).toContain('ingestion-service answered estimator');
    expect(rows[0].querySelector('.dot-up')).toBeTruthy();
  });

  it('marks a service that could not be reached', async () => {
    results.search = { key: 'search', state: 'down', detail: 'HTTP 503' };
    const row = (await render()).querySelectorAll('.services li')[2];
    expect(row.querySelector('.dot-down')).toBeTruthy();
    expect(row.textContent).toContain('HTTP 503');
  });
});
