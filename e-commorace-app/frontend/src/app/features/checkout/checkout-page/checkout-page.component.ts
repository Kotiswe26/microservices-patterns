import { Component, OnInit, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '@core/services/auth.service';
import { CartService } from '@core/services/cart.service';
import { CheckoutService } from '@core/services/checkout.service';
import { PaymentMethod } from '@core/models';
import { CurrencyFormatPipe } from '@shared/pipes';
import { FieldHintComponent } from '@shared/components/field-hint/field-hint.component';
import { UiIconComponent } from '@shared/ui/ui-icon.component';
import { fieldError, showFieldError } from '@shared/utils/form-validation';

@Component({
  selector: 'app-checkout-page',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    CurrencyFormatPipe,
    FieldHintComponent,
    UiIconComponent
  ],
  templateUrl: './checkout-page.component.html',
  styleUrl: './checkout-page.component.scss'
})
export class CheckoutPageComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  private readonly cart = inject(CartService);
  private readonly checkout = inject(CheckoutService);
  private readonly router = inject(Router);

  readonly processing = this.checkout.processing;
  readonly cartSnapshot = this.cart.cart;
  readonly currentUser = this.auth.currentUser;

  readonly currentStep = signal<0 | 1 | 2>(0);

  readonly paymentMethods: PaymentMethod[] = ['CREDIT_CARD', 'DEBIT_CARD', 'PAYPAL', 'BANK_TRANSFER'];

  readonly addressForm = this.fb.nonNullable.group({
    shippingAddress: ['', Validators.required],
    shippingCity: ['', Validators.required],
    shippingState: ['', Validators.required],
    shippingPostalCode: ['', [Validators.required, Validators.pattern(/^[A-Za-z0-9\s-]{3,12}$/)]],
    shippingCountry: ['', Validators.required]
  });

  readonly paymentForm = this.fb.nonNullable.group({
    paymentMethod: ['CREDIT_CARD' as PaymentMethod, Validators.required],
    cardHolder: ['', Validators.required],
    cardNumber: ['', [Validators.required, Validators.pattern(/^\d{16}$/)]],
    expiry: ['', [Validators.required, Validators.pattern(/^(0[1-9]|1[0-2])\/\d{2}$/)]],
    cvv: ['', [Validators.required, Validators.pattern(/^\d{3,4}$/)]]
  });

  readonly mockProcessing = signal(false);
  readonly showFieldError = showFieldError;
  readonly fieldError = fieldError;

  ngOnInit(): void {
    void this.cart.loadCart();
  }

  goNext(): void {
    this.currentStep.update((s) => Math.min(2, s + 1) as 0 | 1 | 2);
  }

  goBack(): void {
    this.currentStep.update((s) => Math.max(0, s - 1) as 0 | 1 | 2);
  }

  prefillFromProfile(): void {
    const user = this.currentUser();
    if (!user) return;

    this.addressForm.patchValue({
      shippingAddress: user.address ?? '',
      shippingCity: user.city ?? '',
      shippingState: user.state ?? '',
      shippingPostalCode: user.postalCode ?? '',
      shippingCountry: user.country ?? ''
    });
  }

  saveAddress(): void {
    if (this.addressForm.invalid) {
      this.addressForm.markAllAsTouched();
      return;
    }

    this.checkout.setShipping(this.addressForm.getRawValue());
    this.goNext();
  }

  savePayment(): void {
    if (this.paymentForm.invalid) {
      this.paymentForm.markAllAsTouched();
      return;
    }

    this.checkout.setPaymentMethod(this.paymentForm.controls.paymentMethod.value);
    this.goNext();
  }

  async placeOrder(): Promise<void> {
    this.mockProcessing.set(true);
    try {
      const result = await this.checkout.submitCheckout();
      this.checkout.reset();
      await this.router.navigate(['/profile/orders', result.order.id], {
        queryParams: { placed: '1' }
      });
    } finally {
      this.mockProcessing.set(false);
    }
  }
}
