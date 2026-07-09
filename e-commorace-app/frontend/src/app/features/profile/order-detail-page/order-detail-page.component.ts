import { Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { EMPTY, switchMap, tap } from 'rxjs';
import { OrderService } from '@core/services/order.service';
import { NotificationService } from '@core/services/notification.service';
import { OrderTrackingView } from '@core/models';
import { CurrencyFormatPipe, OrderStatusPipe } from '@shared/pipes';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

export interface OrderDetailLine {
  key: string;
  text: string;
  value?: string;
}

export interface OrderDetailDisplay {
  orderId: number;
  orderNumber: string;
  statusLabel: string;
  showCancel: boolean;
  items: OrderDetailLine[];
  total: string;
  shippingLines: string[];
  paymentLines: string[];
  deliveryLines: string[];
  trackingUrl: string | null;
}

@Component({
  selector: 'app-order-detail-page',
  standalone: true,
  imports: [
    RouterLink,
    UiIconComponent
  ],
  templateUrl: './order-detail-page.component.html',
  styleUrl: './order-detail-page.component.scss'
})
export class OrderDetailPageComponent {
  private readonly route = inject(ActivatedRoute);
  private readonly orders = inject(OrderService);
  private readonly notification = inject(NotificationService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly currency = new CurrencyFormatPipe();
  private readonly statusPipe = new OrderStatusPipe();

  readonly loading = signal(true);
  readonly display = signal<OrderDetailDisplay | null>(null);
  private showPlacedToast = false;

  constructor() {
    if (this.route.snapshot.queryParamMap.get('placed') === '1') {
      this.showPlacedToast = true;
    }

    this.route.paramMap
      .pipe(
        tap(() => {
          this.loading.set(true);
          this.display.set(null);
        }),
        switchMap((params) => {
          const orderId = Number(params.get('id'));
          if (!Number.isFinite(orderId) || orderId <= 0) {
            this.loading.set(false);
            return EMPTY;
          }
          return this.orders.getOrderTracking(orderId);
        }),
        takeUntilDestroyed(this.destroyRef)
      )
      .subscribe({
        next: (view) => this.applyView(view),
        error: () => {
          this.loading.set(false);
          this.display.set(null);
          this.notification.error('Unable to load order details. Please refresh.');
        }
      });

  }

  cancelOrder(): void {
    const current = this.display();
    if (!current) {
      return;
    }

    this.orders.cancelOrder(current.orderId).subscribe({
      next: () => {
        this.orders.getOrderTracking(current.orderId).subscribe({
          next: (view) => this.applyView(view)
        });
      }
    });
  }

  private applyView(view: OrderTrackingView): void {
    const order = view.order;
    if (!order?.id) {
      this.loading.set(false);
      this.display.set(null);
      return;
    }

    const items = order.items ?? [];
    const itemLines: OrderDetailLine[] = items.length
      ? items.map((item) => ({
          key: String(item.id ?? item.productId),
          text: `${item.productName} × ${item.quantity}`,
          value: this.currency.transform(item.totalPrice ?? item.price * item.quantity) ?? ''
        }))
      : [{ key: 'empty', text: 'No line items on this order.' }];

    const shippingLines = order.shippingAddress
      ? [
          order.shippingAddress,
          `${order.shippingCity}, ${order.shippingState} ${order.shippingPostalCode}`,
          order.shippingCountry
        ]
      : ['Shipping address not available.'];

    const paymentLines = view.payment
      ? [
          `Transaction: ${view.payment.transactionId}`,
          `Method: ${view.payment.paymentMethod}`,
          `Status: ${view.payment.status}`,
          `Amount: ${this.currency.transform(view.payment.amount)}`
        ]
      : ['Payment details pending.'];

    const deliveryLines = view.delivery
      ? [
          `Tracking #: ${view.delivery.trackingNumber}`,
          `Carrier: ${view.delivery.carrier || 'Standard'}`,
          `Status: ${view.delivery.status}`
        ]
      : ['Shipment not yet created.'];

    this.display.set({
      orderId: order.id,
      orderNumber: order.orderNumber,
      statusLabel: this.statusPipe.transform(order.status) ?? order.status,
      showCancel: order.status !== 'CANCELLED' && order.status !== 'DELIVERED',
      items: itemLines,
      total: this.currency.transform(order.totalAmount) ?? '',
      shippingLines,
      paymentLines,
      deliveryLines,
      trackingUrl: view.delivery?.trackingUrl ?? null
    });
    this.loading.set(false);

    if (this.showPlacedToast) {
      this.notification.success(`Order ${order.orderNumber} placed successfully`);
      this.showPlacedToast = false;
    }
  }
}
