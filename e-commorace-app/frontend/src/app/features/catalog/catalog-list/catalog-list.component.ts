import { Component, ElementRef, HostListener, OnInit, ViewChild, inject, signal } from '@angular/core';
import { CatalogService } from '@core/services/catalog.service';
import { CartService } from '@core/services/cart.service';
import { AuthService } from '@core/services/auth.service';
import { NotificationService } from '@core/services/notification.service';
import { Router } from '@angular/router';
import { ProductCardComponent } from '@shared/components/product-card/product-card.component';
import { CatalogFiltersComponent } from '../catalog-filters/catalog-filters.component';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-catalog-list',
  standalone: true,
  imports: [
    UiIconComponent,
    ProductCardComponent,
    CatalogFiltersComponent
  ],
  templateUrl: './catalog-list.component.html',
  styleUrl: './catalog-list.component.scss'
})
export class CatalogListComponent implements OnInit {
  readonly catalog = inject(CatalogService);
  private readonly cart = inject(CartService);
  private readonly auth = inject(AuthService);
  private readonly notification = inject(NotificationService);
  private readonly router = inject(Router);

  readonly addingProductId = signal<number | null>(null);

  readonly products = this.catalog.visibleProducts;
  readonly loading = this.catalog.isLoading;
  readonly error = this.catalog.loadError;
  readonly hasMore = this.catalog.hasMore;
  readonly totalFiltered = this.catalog.totalFiltered;
  readonly categories = this.catalog.categories;
  readonly filters = this.catalog.filterState;

  @ViewChild('scrollSentinel') scrollSentinel?: ElementRef<HTMLElement>;

  ngOnInit(): void {
    this.catalog.loadProducts();
  }

  onFiltersChange(partial: Parameters<typeof this.catalog.updateFilters>[0]): void {
    this.catalog.updateFilters(partial);
  }

  resetFilters(): void {
    this.catalog.resetFilters();
  }

  loadMore(): void {
    this.catalog.loadMore();
  }

  @HostListener('window:scroll')
  onScroll(): void {
    if (!this.hasMore() || this.loading()) {
      return;
    }

    const sentinel = this.scrollSentinel?.nativeElement;
    if (!sentinel) {
      return;
    }

    const rect = sentinel.getBoundingClientRect();
    if (rect.top <= window.innerHeight + 200) {
      this.loadMore();
    }
  }

  async addToCart(productId: number, event: Event): Promise<void> {
    event.preventDefault();
    event.stopPropagation();

    if (!this.auth.isAuthenticated()) {
      this.notification.info('Please sign in to add items to your cart.');
      this.router.navigate(['/auth/login'], { queryParams: { returnUrl: '/catalog' } });
      return;
    }

    const product = this.catalog.filteredProducts().find((p) => p.id === productId);
    if (!product) {
      return;
    }

    this.addingProductId.set(productId);
    try {
      await this.cart.addProduct(product);
    } finally {
      this.addingProductId.set(null);
    }
  }
}
