import { Component, Input } from '@angular/core';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-field-hint',
  standalone: true,
  imports: [UiIconComponent],
  template: `
    <button
      type="button"
      class="btn btn--icon field-hint-btn"
      [title]="hint"
      tabindex="-1"
      aria-label="Field help"
    >
      <ui-icon name="info" size="sm" />
    </button>
  `,
  styles: [
    `
      .field-hint-btn {
        width: 2rem;
        height: 2rem;
        padding: 0;
        color: var(--text-secondary, #64748b);
      }
    `
  ]
})
export class FieldHintComponent {
  @Input({ required: true }) hint!: string;
}
