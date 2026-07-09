import { Routes } from '@angular/router';
import { authGuard, adminGuard, guestGuard } from '@core/guards/auth.guard';
import { ShellComponent } from '@shared/layout/shell/shell.component';

export const routes: Routes = [
  {
    path: '',
    component: ShellComponent,
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'catalog' },
      {
        path: 'catalog',
        loadComponent: () =>
          import('@features/catalog/catalog-list/catalog-list.component').then((m) => m.CatalogListComponent)
      },
      {
        path: 'catalog/:id',
        loadComponent: () =>
          import('@features/catalog/product-detail/product-detail.component').then((m) => m.ProductDetailComponent)
      },
      {
        path: 'cart',
        canActivate: [authGuard],
        loadComponent: () =>
          import('@features/cart/cart-page/cart-page.component').then((m) => m.CartPageComponent)
      },
      {
        path: 'checkout',
        canActivate: [authGuard],
        loadComponent: () =>
          import('@features/checkout/checkout-page/checkout-page.component').then((m) => m.CheckoutPageComponent)
      },
      {
        path: 'profile',
        canActivate: [authGuard],
        loadComponent: () =>
          import('@features/profile/profile-page/profile-page.component').then((m) => m.ProfilePageComponent)
      },
      {
        path: 'profile/orders',
        canActivate: [authGuard],
        loadComponent: () =>
          import('@features/profile/orders-page/orders-page.component').then((m) => m.OrdersPageComponent)
      },
      {
        path: 'profile/orders/:id',
        canActivate: [authGuard],
        runGuardsAndResolvers: 'paramsChange',
        loadComponent: () =>
          import('@features/profile/order-detail-page/order-detail-page.component').then(
            (m) => m.OrderDetailPageComponent
          )
      },
      {
        path: 'admin',
        canActivate: [adminGuard],
        loadComponent: () =>
          import('@features/admin/admin-dashboard/admin-dashboard.component').then((m) => m.AdminDashboardComponent)
      },
      {
        path: 'admin/products',
        canActivate: [adminGuard],
        loadComponent: () =>
          import('@features/admin/admin-products/admin-products.component').then((m) => m.AdminProductsComponent)
      },
      {
        path: 'admin/orders',
        canActivate: [adminGuard],
        loadComponent: () =>
          import('@features/admin/admin-orders/admin-orders.component').then((m) => m.AdminOrdersComponent)
      }
    ]
  },
  {
    path: 'auth',
    canActivate: [guestGuard],
    loadComponent: () =>
      import('@features/auth/auth-layout/auth-layout.component').then((m) => m.AuthLayoutComponent),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'login' },
      {
        path: 'login',
        loadComponent: () =>
          import('@features/auth/login/login.component').then((m) => m.LoginComponent)
      },
      {
        path: 'register',
        loadComponent: () =>
          import('@features/auth/register/register.component').then((m) => m.RegisterComponent)
      }
    ]
  },
  { path: '**', redirectTo: 'catalog' }
];
