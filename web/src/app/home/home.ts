import { Component } from '@angular/core';
import { Documents } from '../documents/documents';
import { ServicesPanel } from './services-panel';

@Component({
  selector: 'app-home',
  imports: [Documents, ServicesPanel],
  template: `
    <div class="home">
      <app-documents />
      <app-services-panel />
    </div>
  `,
  styles: `.home { max-width: 1100px; margin: 0 auto; }`,
})
export class Home {}
