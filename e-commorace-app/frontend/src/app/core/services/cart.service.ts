import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';
import { Cart, CartItem, Product } from '../models';
import { API_BASE_URL } from '../tokens/api.tokens';
import { AuthService } from './auth.service';
import { NotificationService } from './notification.service';

@Injectable({ providedIn: 'root' })
export class CartService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);
  private readonly auth = inject(AuthService);
  private readonly notification = inject(NotificationService);

  private readonly cartSignal = signal<Cart | null>(null);
  private readonly loadingSignal = signal(false);
  private readonly optimisticPending = signal(false);

  readonly cart = this.cartSignal.asReadonly();
  readonly loading = this.loadingSignal.asReadonly();
  readonly itemCount = computed(() => this.cartSignal()?.totalItems ?? 0);
  readonly totalPrice = computed(() => this.cartSignal()?.totalPrice ?? 0);
  readonly isEmpty = computed(() => (this.cartSignal()?.items?.length ?? 0) === 0);

  async loadCart(): Promise<void> {
    const user = this.auth.currentUser();
    if (!user) {
      return;
    }

    this.loadingSignal.set(true);
    try {
      const cart = await firstValueFrom(
        this.http.get<Cart>(`${this.apiBaseUrl}/api/carts/user/${user.id}`)
      );
      this.cartSignal.set(cart);
    } finally {
      this.loadingSignal.set(false);
    }
  }

  async addProduct(product: Product, quantity = 1): Promise<void> {
    const user = this.auth.currentUser();
    if (!user) {
      throw new Error('Authentication required');
    }

    const payload: CartItem = {
      productId: product.id,
      productName: product.name,
      price: product.price,
      quantity
    };

    this.applyOptimisticAdd(payload);
    this.optimisticPending.set(true);

    try {
      const cart = await firstValueFrom(
        this.http.post<Cart>(`${this.apiBaseUrl}/api/carts/user/${user.id}/items`, payload)
      );
      this.cartSignal.set(cart);
      this.notification.success(`${product.name} added to cart`);
    } catch (error) {
      await this.loadCart();
      throw error;
    } finally {
      this.optimisticPending.set(false);
    }
  }

  async updateQuantity(productId: number, quantity: number): Promise<void> {
    const user = this.auth.currentUser();
    if (!user) {
      return;
    }

    this.applyOptimisticQuantity(productId, quantity);

    try {
      const cart = await firstValueFrom(
        this.http.put<Cart>(
          `${this.apiBaseUrl}/api/carts/user/${user.id}/items/${productId}`,
          null,
          { params: { quantity: quantity.toString() } }
        )
      );
      this.cartSignal.set(cart);
    } catch (error) {
      await this.loadCart();
      throw error;
    }
  }

  async removeItem(productId: number): Promise<void> {
    const user = this.auth.currentUser();
    if (!user) {
      return;
    }

    this.applyOptimisticRemove(productId);

    try {
      const cart = await firstValueFrom(
        this.http.delete<Cart>(`${this.apiBaseUrl}/api/carts/user/${user.id}/items/${productId}`)
      );
      this.cartSignal.set(cart);
      this.notification.info('Item removed from cart');
    } catch (error) {
      await this.loadCart();
      throw error;
    }
  }

  async clearCart(): Promise<void> {
    const user = this.auth.currentUser();
    if (!user) {
      return;
    }

    const cart = await firstValueFrom(
      this.http.delete<Cart>(`${this.apiBaseUrl}/api/carts/user/${user.id}`)
    );
    this.cartSignal.set(cart);
  }

  clearLocal(): void {
    this.cartSignal.set(null);
  }

  private applyOptimisticAdd(item: CartItem): void {
    const current = this.cartSignal();
    if (!current) {
      this.cartSignal.set({
        userId: this.auth.currentUser()!.id,
        totalItems: item.quantity,
        totalPrice: item.price * item.quantity,
        items: [item]
      });
      return;
    }

    const existing = current.items.find((i) => i.productId === item.productId);
    const items = existing
      ? current.items.map((i) =>
          i.productId === item.productId
            ? {
                ...i,
                quantity: i.quantity + item.quantity,
                totalPrice: (i.quantity + item.quantity) * i.price
              }
            : i
        )
      : [...current.items, item];

    this.cartSignal.set({
      ...current,
      items,
      totalItems: items.reduce((sum, i) => sum + i.quantity, 0),
      totalPrice: items.reduce((sum, i) => sum + i.price * i.quantity, 0)
    });
  }

  private applyOptimisticQuantity(productId: number, quantity: number): void {
    const current = this.cartSignal();
    if (!current) {
      return;
    }

    const items =
      quantity <= 0
        ? current.items.filter((i) => i.productId !== productId)
        : current.items.map((i) =>
            i.productId === productId
              ? { ...i, quantity, totalPrice: i.price * quantity }
              : i
          );

    this.cartSignal.set({
      ...current,
      items,
      totalItems: items.reduce((sum, i) => sum + i.quantity, 0),
      totalPrice: items.reduce((sum, i) => sum + i.price * i.quantity, 0)
    });
  }

  private applyOptimisticRemove(productId: number): void {
    const current = this.cartSignal();
    if (!current) {
      return;
    }

    const items = current.items.filter((i) => i.productId !== productId);
    this.cartSignal.set({
      ...current,
      items,
      totalItems: items.reduce((sum, i) => sum + i.quantity, 0),
      totalPrice: items.reduce((sum, i) => sum + i.price * i.quantity, 0)
    });
  }
}
