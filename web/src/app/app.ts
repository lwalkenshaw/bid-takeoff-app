import { Component, OnInit, inject, signal } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { forkJoin } from 'rxjs';
import { AuthService } from './core/auth.service';
import { SERVICES, ServiceStatus, StatusService } from './core/status.service';

@Component({
  imports: [RouterOutlet],
  selector: 'app-root',
  styleUrl: './app.css',
  templateUrl: './app.html',
})
export class App implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly status = inject(StatusService);

  protected readonly services = SERVICES;
  protected readonly user = this.auth.user;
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

  protected logout(): void {
    void this.auth.logout();
  }
}
