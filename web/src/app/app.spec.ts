import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { App } from './app';
import { AuthService, CurrentUser } from './core/auth.service';

describe('App', () => {
  const user = signal<CurrentUser | null>({ username: 'estimator', name: 'Sam Estimator', roles: ['estimator'] });
  const logout = vi.fn().mockResolvedValue(undefined);

  beforeEach(async () => {
    logout.mockClear();
    await TestBed.configureTestingModule({
      imports: [App],
      providers: [provideRouter([]), { provide: AuthService, useValue: { user, logout } }],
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

  it('links the brand back to the document list', async () => {
    expect((await render()).querySelector('a.brand')?.getAttribute('href')).toBe('/');
  });

  it('logs out through the auth service', async () => {
    const el = await render();
    (el.querySelector('.topbar .btn') as HTMLButtonElement).click();
    expect(logout).toHaveBeenCalledOnce();
  });
});
