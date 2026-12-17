import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

/** Provided. */
@Component({
  selector: 'app-forbidden-page',
  imports: [RouterLink],
  template: `<h1 data-testid="forbidden">You do not have access to this page</h1><a routerLink="/a03">Back</a>`,
})
export class ForbiddenPage {}
