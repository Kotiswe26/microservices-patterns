import { Component, inject, OnInit, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AdminService } from '@core/services/admin.service';
import { NotificationService } from '@core/services/notification.service';
import { Order, OrderStatus } from '@core/models';
import { CurrencyFormatPipe, OrderStatusPipe } from '@shared/pipes';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-admin-orders',
  standalone: true,
  imports: [
    RouterLink,
    CurrencyFormatPipe,
    OrderStatusPipe,
    UiIconComponent
  ],
  templateUrl: './admin-orders.component.html',
  styleUrl: './admin-orders.component.scss'
})
export class AdminOrdersComponent implements OnInit {
  private readonly admin = inject(AdminService);
  private readonly notify = inject(NotificationService);

  readonly orders = signal<Order[]>([]);
  readonly loading = signal(true);
  readonly statuses: OrderStatus[] = ['PENDING', 'CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED', 'CANCELLED'];

  ngOnInit(): void {
    this.loadOrders();
  }

  loadOrders(): void {
    this.loading.set(true);
    this.admin.getAllOrders().subscribe({
      next: (orders) => {
        this.orders.set(orders.sort((a, b) => b.id - a.id));
        this.loading.set(false);
      },
      error: () => {
        this.notify.error('Failed to load orders');
        this.loading.set(false);
      }
    });
  }

  updateStatus(order: Order, status: OrderStatus): void {
    this.admin.updateOrderStatus(order.id, status).subscribe({
      next: () => {
        this.notify.success(`Order ${order.orderNumber} updated`);
        this.loadOrders();
      },
      error: () => this.notify.error('Failed to update order')
    });
  }

  cancel(order: Order): void {
    if (!confirm(`Cancel order ${order.orderNumber}?`)) return;
    this.admin.cancelOrder(order.id).subscribe({
      next: () => {
        this.notify.success('Order cancelled');
        this.loadOrders();
      },
      error: () => this.notify.error('Failed to cancel order')
    });
  }
}
