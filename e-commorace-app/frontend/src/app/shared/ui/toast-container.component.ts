import { Component, EventEmitter, Input, Output } from '@angular/core';

export interface ToastMessage {
  id: number;
  text: string;
  type: 'success' | 'error' | 'info';
}

@Component({
  selector: 'app-toast-container',
  standalone: true,
  template: `
    <div class="toast-stack" aria-live="polite" aria-atomic="true">
      @for (toast of toasts; track toast.id) {
        <div class="toast toast--{{ toast.type }}" role="status">
          <span>{{ toast.text }}</span>
          <button type="button" class="toast__close" (click)="dismiss.emit(toast.id)" aria-label="Dismiss">×</button>
        </div>
      }
    </div>
  `,
  styles: `
    .toast-stack {
      position: fixed;
      top: 1rem;
      right: 1rem;
      z-index: 9999;
      display: grid;
      gap: 0.75rem;
      max-width: min(24rem, calc(100vw - 2rem));
    }

    .toast {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
      padding: 0.875rem 1rem;
      border-radius: var(--radius-md);
      color: #fff;
      font-size: 0.875rem;
      box-shadow: var(--shadow-lg);
      animation: toast-in 0.35s cubic-bezier(0.22, 1, 0.36, 1);
      backdrop-filter: blur(12px);
    }

    .toast--success { background: linear-gradient(135deg, #059669, #10b981); }
    .toast--error { background: linear-gradient(135deg, #b91c1c, #ef4444); }
    .toast--info { background: linear-gradient(135deg, #1d4ed8, #3b82f6); }

    .toast__close {
      border: none;
      background: rgb(255 255 255 / 0.15);
      color: inherit;
      width: 1.75rem;
      height: 1.75rem;
      border-radius: 999px;
      cursor: pointer;
      font-size: 1.125rem;
      line-height: 1;
    }

    @keyframes toast-in {
      from { opacity: 0; transform: translateX(1rem); }
      to { opacity: 1; transform: translateX(0); }
    }
  `
})
export class ToastContainerComponent {
  @Input({ required: true }) toasts: ToastMessage[] = [];
  @Output() dismiss = new EventEmitter<number>();
}
