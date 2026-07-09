import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { NotificationService } from '@core/services/notification.service';
import { ToastContainerComponent } from '@shared/ui/toast-container.component';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [RouterOutlet, ToastContainerComponent],
  template: `
    <router-outlet />
    <app-toast-container
      [toasts]="notification.toasts()"
      (dismiss)="notification.dismiss($event)"
    />
  `
})
export class AppComponent {
  readonly notification = inject(NotificationService);
}
