import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { catchError, forkJoin, map, Observable, of, switchMap } from 'rxjs';
import {
  CreateOrder,
  CreatePayment,
  Delivery,
  Invoice,
  Order,
  OrderTrackingView,
  Payment
} from '../models';
import { API_BASE_URL } from '../tokens/api.tokens';

function asList<T>(value: T | T[] | null | undefined): T[] {
  if (value == null) {
    return [];
  }
  return Array.isArray(value) ? value : [value];
}

function normalizeOrder(order: Order): Order {
  return {
    ...order,
    items: asList(order.items)
  };
}

@Injectable({ providedIn: 'root' })
export class OrderService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  createOrder(payload: CreateOrder) {
    return this.http.post<Order>(`${this.apiBaseUrl}/api/orders`, payload);
  }

  getOrderById(id: number) {
    return this.http
      .get<Order>(`${this.apiBaseUrl}/api/orders/${id}`)
      .pipe(map(normalizeOrder));
  }

  getOrdersByUser(userId: number) {
    return this.http
      .get<Order[]>(`${this.apiBaseUrl}/api/orders/user/${userId}`)
      .pipe(map((orders) => orders.map(normalizeOrder)));
  }

  cancelOrder(orderId: number) {
    return this.http.post<Order>(`${this.apiBaseUrl}/api/orders/${orderId}/cancel`, {});
  }

  getOrderRelated(orderId: number): Observable<Pick<OrderTrackingView, 'payment' | 'delivery' | 'invoice'>> {
    return forkJoin({
      payments: this.http
        .get<Payment | Payment[]>(`${this.apiBaseUrl}/api/payments/order/${orderId}`)
        .pipe(map(asList), catchError(() => of([] as Payment[]))),
      deliveries: this.http
        .get<Delivery | Delivery[]>(`${this.apiBaseUrl}/api/delivery/order/${orderId}`)
        .pipe(map(asList), catchError(() => of([] as Delivery[]))),
      invoices: this.http
        .get<Invoice | Invoice[]>(`${this.apiBaseUrl}/api/invoices/order/${orderId}`)
        .pipe(map(asList), catchError(() => of([] as Invoice[])))
    }).pipe(
      map(({ payments, deliveries, invoices }) => ({
        payment: payments[0],
        delivery: deliveries[0],
        invoice: invoices[0]
      }))
    );
  }

  getOrderTracking(orderId: number): Observable<OrderTrackingView> {
    return this.getOrderById(orderId).pipe(
      switchMap((order) =>
        this.getOrderRelated(orderId).pipe(
          map((related) => ({
            order,
            ...related
          }))
        )
      )
    );
  }
}

@Injectable({ providedIn: 'root' })
export class PaymentService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  createPayment(payload: CreatePayment) {
    return this.http.post<Payment>(`${this.apiBaseUrl}/api/payments`, payload);
  }

  getPaymentsByUser(userId: number) {
    return this.http.get<Payment[]>(`${this.apiBaseUrl}/api/payments/user/${userId}`);
  }
}

@Injectable({ providedIn: 'root' })
export class DeliveryService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  getDeliveriesByUser(userId: number) {
    return this.http.get<Delivery[]>(`${this.apiBaseUrl}/api/delivery/user/${userId}`);
  }

  getByTrackingNumber(trackingNumber: string) {
    return this.http.get<Delivery>(`${this.apiBaseUrl}/api/delivery/tracking/${trackingNumber}`);
  }
}

@Injectable({ providedIn: 'root' })
export class UserService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  getUser(id: number) {
    return this.http.get(`${this.apiBaseUrl}/api/users/${id}`);
  }
}
