import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';

@Component({
  selector: 'app-home',
  imports: [RouterLink],
  template: `
    <h1>Banking UI labs</h1>
    <p>Angular track of Spring Banking Labs. Each lab has a COURSE.md and an EXERCISE.md in labs/A0N-*.</p>
    <ul>
      <li><a routerLink="/a01/accounts">A01 Foundations: accounts and transactions</a></li>
      <li><a routerLink="/a02/pay">A02 Forms: a payment that never double-pays</a></li>
      <li><a routerLink="/a03">A03 Security: login, guards, a hostile remittance text</a></li>
      <li>A04 Real time: open a payment from A02, then /a04/payments/&lt;id&gt;</li>
    </ul>
  `,
})
export class Home {}
