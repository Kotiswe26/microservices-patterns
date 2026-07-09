import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-admin-dashboard',
  standalone: true,
  imports: [RouterLink, UiIconComponent],
  template: `
    <section>
      <header class="page-header">
        <div>
          <h1>Admin Console</h1>
          <p>Manage inventory, orders, and store operations</p>
        </div>
      </header>

      <div class="admin-grid">
        <article class="card admin-tile">
          <ui-icon name="inventory_2" size="lg" />
          <h2>Products</h2>
          <p>Add products, update stock levels, and monitor availability.</p>
          <a class="btn btn--primary" routerLink="/admin/products">Manage products</a>
        </article>

        <article class="card admin-tile">
          <ui-icon name="receipt_long" size="lg" />
          <h2>Orders</h2>
          <p>View all customer orders, update status, or cancel when needed.</p>
          <a class="btn btn--primary" routerLink="/admin/orders">Manage orders</a>
        </article>
      </div>
    </section>
  `,
  styles: `
    .admin-grid {
      display: grid;
      gap: 1rem;
      margin-top: 1.5rem;

      @media (min-width: 640px) {
        grid-template-columns: repeat(2, 1fr);
      }
    }

    .admin-tile {
      padding: 1.25rem;
      display: grid;
      gap: 0.75rem;

      ui-icon {
        color: var(--color-primary);
      }

      h2 {
        margin: 0;
        font-size: 1.125rem;
        font-weight: 600;
        color: var(--color-text);
      }

      p {
        margin: 0;
        font-size: 0.875rem;
        color: var(--color-text-muted);
        line-height: 1.5;
      }
    }
  `
})
export class AdminDashboardComponent {}
