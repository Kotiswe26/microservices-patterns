import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { CreateOrder, Order, Product } from '../models';
import { API_BASE_URL } from '../tokens/api.tokens';

export interface CreateProductPayload {
  sku: string;
  name: string;
  description?: string;
  category?: string;
  price: number;
  quantity: number;
  reorderThreshold?: number;
}

@Injectable({ providedIn: 'root' })
export class AdminService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  getProducts() {
    return this.http.get<Product[]>(`${this.apiBaseUrl}/api/inventory/products`);
  }

  createProduct(payload: CreateProductPayload) {
    return this.http.post<Product>(`${this.apiBaseUrl}/api/inventory/products`, payload);
  }

  updateStock(productId: number, quantityDelta: number) {
    return this.http.post<Product>(`${this.apiBaseUrl}/api/inventory/stock`, {
      productId,
      quantity: quantityDelta
    });
  }

  getAllOrders() {
    return this.http.get<Order[]>(`${this.apiBaseUrl}/api/orders`);
  }

  updateOrderStatus(orderId: number, status: string) {
    return this.http.put<Order>(`${this.apiBaseUrl}/api/orders/${orderId}/status`, null, {
      params: { status }
    });
  }

  cancelOrder(orderId: number) {
    return this.http.post<Order>(`${this.apiBaseUrl}/api/orders/${orderId}/cancel`, {});
  }
}
