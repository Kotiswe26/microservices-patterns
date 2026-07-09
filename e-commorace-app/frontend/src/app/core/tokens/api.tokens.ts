import { InjectionToken } from '@angular/core';
import { environment } from '@env/environment';

export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', {
  providedIn: 'root',
  factory: () => environment.apiBaseUrl
});

export const OAUTH_CONFIG = new InjectionToken('OAUTH_CONFIG', {
  providedIn: 'root',
  factory: () => ({
    tokenUrl: environment.oauthTokenUrl,
    clientId: environment.oauthClientId,
    clientSecret: environment.oauthClientSecret,
    scope: environment.oauthScope
  })
});

export const PUBLIC_API_PATHS = [
  '/api/users',
  '/api/inventory/products'
];
