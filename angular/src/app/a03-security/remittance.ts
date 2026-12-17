import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';

/**
 * Provided, and deliberately unsafe (lab A03, EXERCISE step 5): shows a transaction's remittance information with the
 * search term highlighted. Remittance text is written by whoever sent the money, so it is attacker-controlled.
 */
@Component({
  selector: 'app-remittance',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span data-testid="remittance" [innerHTML]="html()"></span>`,
})
export class RemittanceText {
  readonly text = input.required<string>();
  readonly term = input('');
  private readonly sanitizer = inject(DomSanitizer);

  readonly html = computed(() => this.sanitizer.bypassSecurityTrustHtml(highlight(this.text(), this.term())));
}

function highlight(text: string, term: string): string {
  return term ? text.replace(new RegExp(term, 'gi'), (match) => `<mark>${match}</mark>`) : text;
}
