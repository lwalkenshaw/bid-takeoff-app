import { Component, OnInit, inject, signal } from '@angular/core';
import { forkJoin } from 'rxjs';
import { SERVICES, ServiceStatus, StatusService } from '../core/status.service';

/** Shows that each service can be reached through the gateway with the current user's token. */
@Component({
  selector: 'app-services-panel',
  template: `
    <section class="panel">
      <div class="panel-head">
        <h2>Services</h2>
        <button type="button" class="btn" [disabled]="checking()" (click)="check()">
          {{ checking() ? 'Checking…' : 'Check again' }}
        </button>
      </div>
      <p class="muted">
        Each row is a call from this page, through the gateway, to a service found in the registry, with your token
        checked on the way.
      </p>
      <ul class="services">
        @for (service of services; track service.key) {
          @let status = statuses()[service.key];
          <li>
            <span class="dot" [class]="'dot-' + (status?.state ?? 'pending')"></span>
            <span class="name">{{ service.label }}</span>
            <span class="muted">{{ service.does }}</span>
            <span class="detail">{{ status?.detail ?? 'Checking…' }}</span>
          </li>
        }
      </ul>
    </section>
  `,
  styles: `
    .services { list-style: none; margin: 12px 0 0; padding: 0; }
    .services li { display: grid; grid-template-columns: 14px 110px 1fr 1fr; gap: 10px; align-items: center; padding: 8px 0; border-top: 1px solid var(--rule); }
    .name { font-weight: 600; }
    .detail { font-family: var(--mono); font-size: 12px; text-align: right; }
    .dot { width: 10px; height: 10px; border-radius: 50%; background: var(--rule); }
    .dot-up { background: var(--ok); }
    .dot-forbidden { background: var(--warn); }
    .dot-down { background: var(--block); }
    @media (max-width: 700px) {
      .services li { grid-template-columns: 14px 1fr; }
      .detail { text-align: left; grid-column: 2; }
    }
  `,
})
export class ServicesPanel implements OnInit {
  private readonly status = inject(StatusService);

  protected readonly services = SERVICES;
  protected readonly statuses = signal<Record<string, ServiceStatus>>({});
  protected readonly checking = signal(false);

  ngOnInit(): void {
    this.check();
  }

  protected check(): void {
    this.checking.set(true);
    forkJoin(SERVICES.map((s) => this.status.ping(s.key))).subscribe((results) => {
      this.statuses.set(Object.fromEntries(results.map((r) => [r.key, r])));
      this.checking.set(false);
    });
  }
}
