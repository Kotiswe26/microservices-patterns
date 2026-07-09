import { Component, inject, OnInit, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { AdminService } from '@core/services/admin.service';
import { NotificationService } from '@core/services/notification.service';
import { Product } from '@core/models';
import { CurrencyFormatPipe } from '@shared/pipes';
import { FieldHintComponent } from '@shared/components/field-hint/field-hint.component';
import { UiIconComponent } from '@shared/ui/ui-icon.component';
import { fieldError, showFieldError } from '@shared/utils/form-validation';

@Component({
  selector: 'app-admin-products',
  standalone: true,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    CurrencyFormatPipe,
    FieldHintComponent,
    UiIconComponent
  ],
  templateUrl: './admin-products.component.html',
  styleUrl: './admin-products.component.scss'
})
export class AdminProductsComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly notify = inject(NotificationService);
  private readonly fb = inject(FormBuilder);

  readonly products = signal<Product[]>([]);
  readonly loading = signal(true);
  readonly saving = signal(false);
  readonly showFieldError = showFieldError;
  readonly fieldError = fieldError;

  readonly form = this.fb.nonNullable.group({
    sku: ['', Validators.required],
    name: ['', Validators.required],
    description: [''],
    category: [''],
    price: [0, [Validators.required, Validators.min(0.01)]],
    quantity: [0, [Validators.required, Validators.min(0)]]
  });

  ngOnInit(): void {
    this.loadProducts();
  }

  loadProducts(): void {
    this.loading.set(true);
    this.admin.getProducts().subscribe({
      next: (products) => {
        this.products.set(products);
        this.loading.set(false);
      },
      error: () => {
        this.notify.error('Failed to load products');
        this.loading.set(false);
      }
    });
  }

  createProduct(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.saving.set(true);
    this.admin.createProduct(this.form.getRawValue()).subscribe({
      next: () => {
        this.notify.success('Product created');
        this.form.reset({ price: 0, quantity: 0 });
        this.loadProducts();
        this.saving.set(false);
      },
      error: () => {
        this.notify.error('Failed to create product');
        this.saving.set(false);
      }
    });
  }

  addStock(product: Product): void {
    const qty = prompt(`Add stock for ${product.name}:`, '10');
    if (!qty) return;
    const amount = parseInt(qty, 10);
    if (Number.isNaN(amount) || amount <= 0) return;

    this.admin.updateStock(product.id, amount).subscribe({
      next: () => {
        this.notify.success('Stock updated');
        this.loadProducts();
      },
      error: () => this.notify.error('Failed to update stock')
    });
  }
}
