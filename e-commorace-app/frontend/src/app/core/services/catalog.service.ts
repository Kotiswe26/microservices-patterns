import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Product, ProductFilterState } from '../models';
import { API_BASE_URL } from '../tokens/api.tokens';

const DEFAULT_FILTERS: ProductFilterState = {
  search: '',
  category: null,
  minPrice: null,
  maxPrice: null,
  inStockOnly: true,
  sortBy: 'name'
};

@Injectable({ providedIn: 'root' })
export class CatalogService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  private readonly allProducts = signal<Product[]>([]);
  private readonly loading = signal(false);
  private readonly error = signal<string | null>(null);
  private readonly filters = signal<ProductFilterState>({ ...DEFAULT_FILTERS });
  private readonly pageSize = signal(12);
  private readonly visibleCount = signal(12);

  readonly isLoading = this.loading.asReadonly();
  readonly loadError = this.error.asReadonly();
  readonly filterState = this.filters.asReadonly();

  readonly categories = computed(() => {
    const set = new Set(
      this.allProducts()
        .map((p) => p.category)
        .filter((c): c is string => !!c)
    );
    return Array.from(set).sort();
  });

  readonly filteredProducts = computed(() => {
    const filters = this.filters();
    let products = [...this.allProducts()];

    if (filters.search.trim()) {
      const term = filters.search.toLowerCase();
      products = products.filter(
        (p) =>
          p.name.toLowerCase().includes(term) ||
          p.description?.toLowerCase().includes(term) ||
          p.sku.toLowerCase().includes(term)
      );
    }

    if (filters.category) {
      products = products.filter((p) => p.category === filters.category);
    }

    if (filters.minPrice !== null) {
      products = products.filter((p) => p.price >= filters.minPrice!);
    }

    if (filters.maxPrice !== null) {
      products = products.filter((p) => p.price <= filters.maxPrice!);
    }

    if (filters.inStockOnly) {
      products = products.filter((p) => p.availableQuantity > 0 && p.status === 'ACTIVE');
    }

    switch (filters.sortBy) {
      case 'price-asc':
        products.sort((a, b) => a.price - b.price);
        break;
      case 'price-desc':
        products.sort((a, b) => b.price - a.price);
        break;
      case 'stock':
        products.sort((a, b) => b.availableQuantity - a.availableQuantity);
        break;
      default:
        products.sort((a, b) => a.name.localeCompare(b.name));
    }

    return products;
  });

  readonly visibleProducts = computed(() =>
    this.filteredProducts().slice(0, this.visibleCount())
  );

  readonly hasMore = computed(() => this.visibleCount() < this.filteredProducts().length);
  readonly totalFiltered = computed(() => this.filteredProducts().length);

  loadProducts(): void {
    this.loading.set(true);
    this.error.set(null);

    this.http.get<Product[]>(`${this.apiBaseUrl}/api/inventory/products`).subscribe({
      next: (products) => {
        this.allProducts.set(products);
        this.visibleCount.set(this.pageSize());
        this.loading.set(false);
      },
      error: () => {
        this.error.set('Unable to load products. Please try again.');
        this.loading.set(false);
      }
    });
  }

  getProductById(id: number) {
    return this.http.get<Product>(`${this.apiBaseUrl}/api/inventory/products/${id}`);
  }

  updateFilters(partial: Partial<ProductFilterState>): void {
    this.filters.update((current) => ({ ...current, ...partial }));
    this.visibleCount.set(this.pageSize());
  }

  resetFilters(): void {
    this.filters.set({ ...DEFAULT_FILTERS });
    this.visibleCount.set(this.pageSize());
  }

  loadMore(): void {
    if (this.hasMore()) {
      this.visibleCount.update((count) => count + this.pageSize());
    }
  }
}
