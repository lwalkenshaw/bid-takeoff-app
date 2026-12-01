import { Routes } from '@angular/router';
import { Home } from './home/home';

export const routes: Routes = [
  { path: '', component: Home },
  // Loaded on demand: the review screen is most of the app's code.
  { path: 'documents/:id', loadComponent: () => import('./review/review').then((m) => m.Review) },
  { path: '**', redirectTo: '' },
];
