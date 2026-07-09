import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { ApiErrorResponse } from '../models';
import { AuthService } from '../services/auth.service';
import { NotificationService } from '../services/notification.service';

function isAuthEndpoint(url: string): boolean {
  return url.includes('/oauth2/token') || url.includes('/api/auth/logout');
}

function oauthErrorMessage(error: HttpErrorResponse): string {
  const body = error.error as { error?: string; error_description?: string } | undefined;
  if (body?.error === 'invalid_client') {
    return 'Authentication service misconfigured. Contact support.';
  }
  if (body?.error === 'invalid_grant') {
    return 'Invalid username or password.';
  }
  return body?.error_description ?? 'Sign in failed. Check your credentials.';
}

export const errorInterceptor: HttpInterceptorFn = (req, next) => {
  const notification = inject(NotificationService);
  const auth = inject(AuthService);
  const router = inject(Router);

  return next(req).pipe(
    catchError((error: HttpErrorResponse) => {
      if (error.status === 401 && isAuthEndpoint(req.url)) {
        notification.error(oauthErrorMessage(error));
        return throwError(() => error);
      }

      if (
        error.status === 401 &&
        !req.headers.has('X-Retry-After-Refresh')
      ) {
        return auth.refreshAccessToken().pipe(
          switchMap(() =>
            next(
              req.clone({
                setHeaders: {
                  Authorization: `Bearer ${auth.accessToken() ?? ''}`,
                  'X-Retry-After-Refresh': 'true'
                }
              })
            )
          ),
          catchError(() => {
            auth.clearSession();
            notification.error('Session expired. Please sign in again.');
            router.navigate(['/auth/login']);
            return throwError(() => error);
          })
        );
      }

      if (error.status === 401) {
        auth.clearSession();
        notification.error('Session expired. Please sign in again.');
        router.navigate(['/auth/login']);
      } else if (error.status === 503) {
        notification.error('Service temporarily unavailable. Please retry shortly.');
      } else if (error.status === 429) {
        notification.error('Too many requests. Please wait and try again.');
      } else {
        const body = error.error as ApiErrorResponse | undefined;
        const validationMessage = body?.validationErrors
          ? Object.values(body.validationErrors).join(', ')
          : null;
        notification.error(validationMessage ?? body?.message ?? 'An unexpected error occurred.');
      }

      return throwError(() => error);
    })
  );
};
