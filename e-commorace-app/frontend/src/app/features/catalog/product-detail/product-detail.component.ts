import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { CatalogService } from '@core/services/catalog.service';
import { CartService } from '@core/services/cart.service';
import { AuthService } from '@core/services/auth.service';
import { NotificationService } from '@core/services/notification.service';
import { CurrencyFormatPipe } from '@shared/pipes';
import { Product } from '@core/models';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-product-detail',
  standalone: true,
  imports: [
    RouterLink,
    CurrencyFormatPipe,
    UiIconComponent
  ],
  templateUrl: './product-detail.component.html',
  styleUrl: './product-detail.component.scss'
})
export class ProductDetailComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly catalog = inject(CatalogService);
  private readonly cart = inject(CartService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly notification = inject(NotificationService);

  readonly product = signal<Product | null>(null);
  readonly loading = signal(true);
  readonly quantity = signal(1);
  readonly adding = signal(false);

  ngOnInit(): void {
    const id = Number(this.route.snapshot.paramMap.get('id'));
    if (!Number.isFinite(id) || id <= 0) {
      this.loading.set(false);
      return;
    }

    this.catalog.getProductById(id).subscribe({
      next: (product) => {
        this.product.set(product);
        this.loading.set(false);
      },
      error: () => {
        this.product.set(null);
        this.loading.set(false);
      }
    });
  }

  increment(): void {
    const product = this.product();
    if (!product) return;
    if (this.quantity() < product.availableQuantity) {
      this.quantity.update((q) => q + 1);
    }
  }

  decrement(): void {
    if (this.quantity() > 1) {
      this.quantity.update((q) => q - 1);
    }
  }

  async addToCart(): Promise<void> {
    const product = this.product();
    if (!product) return;

    if (!this.auth.isAuthenticated()) {
      this.notification.info('Please sign in to add items to your cart.');
      this.router.navigate(['/auth/login'], { queryParams: { returnUrl: `/catalog/${product.id}` } });
      return;
    }

    this.adding.set(true);
    try {
      await this.cart.addProduct(product, this.quantity());
    } finally {
      this.adding.set(false);
    }
  }
}
