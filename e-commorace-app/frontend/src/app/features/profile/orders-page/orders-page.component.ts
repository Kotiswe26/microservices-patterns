import { Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthService } from '@core/services/auth.service';
import { OrderService } from '@core/services/order.service';
import { Order } from '@core/models';
import { CurrencyFormatPipe, OrderStatusPipe } from '@shared/pipes';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-orders-page',
  standalone: true,
  imports: [
    RouterLink,
    CurrencyFormatPipe,
    OrderStatusPipe,
    UiIconComponent
  ],
  templateUrl: './orders-page.component.html',
  styleUrl: './orders-page.component.scss'
})
export class OrdersPageComponent implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly orders = inject(OrderService);

  readonly loading = signal(true);
  readonly orderList = signal<Order[]>([]);

  ngOnInit(): void {
    const user = this.auth.currentUser();
    if (!user) {
      this.loading.set(false);
      return;
    }

    this.orders.getOrdersByUser(user.id).subscribe({
      next: (orders) => {
        this.orderList.set(orders);
        this.loading.set(false);
      },
      error: () => this.loading.set(false)
    });
  }

  statusClass(status: string): string {
    const map: Record<string, string> = {
      PENDING: 'status-pending',
      CONFIRMED: 'status-confirmed',
      PROCESSING: 'status-processing',
      SHIPPED: 'status-shipped',
      DELIVERED: 'status-delivered',
      CANCELLED: 'status-cancelled'
    };
    return map[status] ?? 'status-pending';
  }
}
