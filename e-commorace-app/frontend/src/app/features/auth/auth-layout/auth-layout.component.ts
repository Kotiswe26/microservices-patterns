import { Component } from '@angular/core';
import { RouterLink, RouterOutlet } from '@angular/router';
import { UiIconComponent } from '@shared/ui/ui-icon.component';

@Component({
  selector: 'app-auth-layout',
  standalone: true,
  imports: [RouterOutlet, RouterLink, UiIconComponent],
  templateUrl: './auth-layout.component.html',
  styleUrl: './auth-layout.component.scss'
})
export class AuthLayoutComponent {}
