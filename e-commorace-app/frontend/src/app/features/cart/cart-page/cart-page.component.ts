import { Component, OnInit, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CartService } from '@core/services/cart.service';
import { CurrencyFormatPipe } from '@shared/pipes';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-cart-page',
  standalone: true,
  imports: [
    RouterLink,
    CurrencyFormatPipe,
    UiIconComponent
  ],
  templateUrl: './cart-page.component.html',
  styleUrl: './cart-page.component.scss'
})
export class CartPageComponent implements OnInit {
  readonly cartService = inject(CartService);

  readonly cart = this.cartService.cart;
  readonly loading = this.cartService.loading;
  readonly isEmpty = this.cartService.isEmpty;
  readonly totalPrice = this.cartService.totalPrice;

  ngOnInit(): void {
    void this.cartService.loadCart();
  }

  updateQuantity(productId: number, quantity: number): void {
    void this.cartService.updateQuantity(productId, quantity);
  }

  removeItem(productId: number): void {
    void this.cartService.removeItem(productId);
  }
}
