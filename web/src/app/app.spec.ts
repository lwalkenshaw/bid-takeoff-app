import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { App } from './app';
import { AuthService, CurrentUser } from './core/auth.service';
import { ServiceKey, ServiceStatus, StatusService } from './core/status.service';

describe('App', () => {
  const user = signal<CurrentUser | null>({ username: 'estimator', name: 'Sam Estimator', roles: ['estimator'] });
  const logout = vi.fn().mockResolvedValue(undefined);
  let results: Partial<Record<ServiceKey, ServiceStatus>>;

  beforeEach(async () => {
    results = {};
    logout.mockClear();
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { user, logout } },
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
    const fixture = TestBed.createComponent(App);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows who is logged in', async () => {
    expect((await render()).querySelector('.who')?.textContent).toContain('Sam Estimator');
  });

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

  it('logs out through the auth service', async () => {
    const el = await render();
    (el.querySelector('.topbar .btn') as HTMLButtonElement).click();
    expect(logout).toHaveBeenCalledOnce();
  });
});
