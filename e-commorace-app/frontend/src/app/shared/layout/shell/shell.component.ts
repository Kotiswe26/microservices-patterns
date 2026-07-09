import { Component, computed, inject, OnInit, signal } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from '@core/services/auth.service';
import { CartService } from '@core/services/cart.service';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-shell',
  standalone: true,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, UiIconComponent],
  templateUrl: './shell.component.html',
  styleUrl: './shell.component.scss'
})
export class ShellComponent implements OnInit {
  private readonly auth = inject(AuthService);
  private readonly cart = inject(CartService);

  readonly drawerOpen = signal(false);
  readonly isMobile = signal(false);

  readonly isAuthenticated = this.auth.isAuthenticated;
  readonly currentUser = this.auth.currentUser;
  readonly isAdmin = this.auth.isAdmin;
  readonly cartCount = this.cart.itemCount;

  readonly navLinks = computed(() => {
    const links = [{ label: 'Shop', path: '/catalog', icon: 'storefront' }];

    if (this.isAuthenticated()) {
      links.push(
        { label: 'Cart', path: '/cart', icon: 'shopping_cart' },
        { label: 'Orders', path: '/profile/orders', icon: 'receipt_long' },
        { label: 'Profile', path: '/profile', icon: 'person' }
      );
    }

    return links;
  });

  ngOnInit(): void {
    const mq = window.matchMedia('(max-width: 768px)');
    const update = () => this.isMobile.set(mq.matches);
    update();
    mq.addEventListener('change', update);
  }

  toggleDrawer(): void {
    this.drawerOpen.update((v) => !v);
  }

  closeDrawer(): void {
    this.drawerOpen.set(false);
  }

  logout(): void {
    this.auth.logout();
    this.cart.clearLocal();
  }
}
