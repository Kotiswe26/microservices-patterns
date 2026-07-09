import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '@core/services/auth.service';
import { NotificationService } from '@core/services/notification.service';
import { UserRegistration } from '@core/models';
import { FieldHintComponent } from '@shared/components/field-hint/field-hint.component';
import { UiIconComponent } from '@shared/ui/ui-icon.component';
import { fieldError, showFieldError } from '@shared/utils/form-validation';

@Component({
  selector: 'app-register',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    FieldHintComponent,
    UiIconComponent
  ],
  templateUrl: './register.component.html',
  styleUrl: './register.component.scss'
})
export class RegisterComponent {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly notification = inject(NotificationService);
  private readonly router = inject(Router);

  readonly loading = signal(false);
  readonly hidePassword = signal(true);
  readonly showFieldError = showFieldError;
  readonly fieldError = fieldError;

  readonly form = this.fb.nonNullable.group({
    username: ['', [Validators.required, Validators.minLength(3), Validators.maxLength(50)]],
    email: ['', [Validators.required, Validators.email]],
    password: ['', [Validators.required, Validators.minLength(8), Validators.maxLength(100)]],
    firstName: ['', [Validators.required, Validators.minLength(2)]],
    lastName: ['', [Validators.required, Validators.minLength(2)]],
    phoneNumber: [''],
    address: [''],
    city: [''],
    state: [''],
    postalCode: [''],
    country: ['']
  });

  submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.loading.set(true);
    this.auth.register(this.buildRegistrationPayload()).subscribe({
      next: () => {
        this.notification.success('Account created. Please sign in.');
        this.router.navigate(['/auth/login']);
        this.loading.set(false);
      },
      error: () => {
        this.loading.set(false);
      }
    });
  }

  private buildRegistrationPayload(): UserRegistration {
    const raw = this.form.getRawValue();
    const payload: UserRegistration = {
      username: raw.username.trim(),
      email: raw.email.trim(),
      password: raw.password,
      firstName: raw.firstName.trim(),
      lastName: raw.lastName.trim(),
      roles: 'ROLE_CUSTOMER'
    };

    if (raw.phoneNumber.trim()) {
      payload.phoneNumber = raw.phoneNumber.trim();
    }
    if (raw.address.trim()) {
      payload.address = raw.address.trim();
    }
    if (raw.city.trim()) {
      payload.city = raw.city.trim();
    }
    if (raw.state.trim()) {
      payload.state = raw.state.trim();
    }
    if (raw.postalCode.trim()) {
      payload.postalCode = raw.postalCode.trim();
    }
    if (raw.country.trim()) {
      payload.country = raw.country.trim();
    }

    return payload;
  }
}
