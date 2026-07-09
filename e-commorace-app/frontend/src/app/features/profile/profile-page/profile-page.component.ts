import { Component, OnInit, effect, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AuthService } from '@core/services/auth.service';
import { NotificationService } from '@core/services/notification.service';
import { FieldHintComponent } from '@shared/components/field-hint/field-hint.component';
import { UiIconComponent } from '@shared/ui/ui-icon.component';
import { fieldError, showFieldError } from '@shared/utils/form-validation';

@Component({
  selector: 'app-profile-page',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    FieldHintComponent,
    UiIconComponent
  ],
  templateUrl: './profile-page.component.html',
  styleUrl: './profile-page.component.scss'
})
export class ProfilePageComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly notification = inject(NotificationService);

  readonly currentUser = this.auth.currentUser;
  readonly saving = signal(false);
  readonly showFieldError = showFieldError;
  readonly fieldError = fieldError;

  readonly form = this.fb.nonNullable.group({
    firstName: ['', [Validators.required, Validators.minLength(2)]],
    lastName: ['', [Validators.required, Validators.minLength(2)]],
    email: ['', [Validators.required, Validators.email]],
    phoneNumber: [''],
    address: [''],
    city: [''],
    state: [''],
    postalCode: [''],
    country: ['']
  });

  constructor() {
    effect(() => {
      const user = this.currentUser();
      if (user) {
        this.form.patchValue(user);
      }
    });
  }

  ngOnInit(): void {}

  save(): void {
    const user = this.currentUser();
    if (!user) return;

    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.saving.set(true);
    this.auth.updateProfile(user.id, this.form.getRawValue()).subscribe({
      next: () => {
        this.notification.success('Profile updated');
        this.saving.set(false);
      },
      error: () => this.saving.set(false)
    });
  }
}
