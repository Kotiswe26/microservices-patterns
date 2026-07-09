import { Component, EventEmitter, Input, Output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ProductFilterState } from '@core/models';
import { FieldHintComponent } from '@shared/components/field-hint/field-hint.component';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-catalog-filters',
  standalone: true,
  imports: [
    FormsModule,
    FieldHintComponent,
    UiIconComponent
  ],
  templateUrl: './catalog-filters.component.html',
  styleUrl: './catalog-filters.component.scss'
})
export class CatalogFiltersComponent {
  @Input({ required: true }) filters!: ProductFilterState;
  @Input({ required: true }) categories!: string[];

  @Output() filtersChange = new EventEmitter<Partial<ProductFilterState>>();
  @Output() reset = new EventEmitter<void>();

  sortOptions = [
    { value: 'name', label: 'Name (A–Z)' },
    { value: 'price-asc', label: 'Price: Low to High' },
    { value: 'price-desc', label: 'Price: High to Low' },
    { value: 'stock', label: 'Stock Level' }
  ] as const;

  patch(partial: Partial<ProductFilterState>): void {
    this.filtersChange.emit(partial);
  }
}
