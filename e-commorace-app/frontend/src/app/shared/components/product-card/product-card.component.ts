import { Component, Input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Product } from '@core/models';
import { CurrencyFormatPipe } from '../../pipes';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-product-card',
  standalone: true,
  imports: [
    RouterLink,
    CurrencyFormatPipe,
    UiIconComponent
  ],
  templateUrl: './product-card.component.html',
  styleUrl: './product-card.component.scss'
})
export class ProductCardComponent {
  @Input({ required: true }) product!: Product;
  @Input() adding = false;

  categoryIcon(category?: string): string {
    const map: Record<string, string> = {
      Electronics: 'laptop',
      Clothing: 'shirt',
      Books: 'inventory_2',
      Home: 'inventory_2',
      Sports: 'inventory_2',
      Accessories: 'inventory_2'
    };
    return map[category ?? ''] ?? 'inventory_2';
  }
}
