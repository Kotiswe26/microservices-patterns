import { Injectable, inject, signal } from '@angular/core';
import { CreateOrder, Order, PaymentMethod, ShippingAddress } from '../models';
import { AuthService } from './auth.service';
import { CartService } from './cart.service';
import { OrderService } from './order.service';
import { firstValueFrom } from 'rxjs';

export interface CheckoutResult {
  order: Order;
}

@Injectable({ providedIn: 'root' })
export class CheckoutService {
  private readonly auth = inject(AuthService);
  private readonly cart = inject(CartService);
  private readonly orders = inject(OrderService);

  readonly processing = signal(false);
  readonly shipping = signal<ShippingAddress | null>(null);
  readonly paymentMethod = signal<PaymentMethod>('CREDIT_CARD');

  setShipping(address: ShippingAddress): void {
    this.shipping.set(address);
  }

  setPaymentMethod(method: PaymentMethod): void {
    this.paymentMethod.set(method);
  }

  async submitCheckout(): Promise<CheckoutResult> {
    const user = this.auth.currentUser();
    const cart = this.cart.cart();
    const shipping = this.shipping();

    if (!user || !cart?.items.length || !shipping) {
      throw new Error('Checkout data incomplete');
    }

    this.processing.set(true);

    try {
      const createOrder: CreateOrder = {
        userId: user.id,
        ...shipping,
        items: cart.items.map((item) => ({
          productId: item.productId,
          productName: item.productName,
          price: item.price,
          quantity: item.quantity
        }))
      };

      const order = await firstValueFrom(this.orders.createOrder(createOrder));

      // Saga choreography: ORDER_CREATED → payment-service → PAYMENT_COMPLETED → invoice + delivery
      const confirmed = await this.waitForOrderStatus(order.id, ['CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED']);
      await this.cart.clearCart();

      return { order: confirmed };
    } finally {
      this.processing.set(false);
    }
  }

  private async waitForOrderStatus(orderId: number, statuses: string[], attempts = 15): Promise<Order> {
    for (let i = 0; i < attempts; i++) {
      const order = await firstValueFrom(this.orders.getOrderById(orderId));
      if (order.status === 'CANCELLED') {
        throw new Error('Payment failed — order was cancelled and stock restored.');
      }
      if (statuses.includes(order.status)) {
        return order;
      }
      await new Promise((resolve) => setTimeout(resolve, 2000));
    }
    return firstValueFrom(this.orders.getOrderById(orderId));
  }

  reset(): void {
    this.shipping.set(null);
    this.paymentMethod.set('CREDIT_CARD');
  }
}
