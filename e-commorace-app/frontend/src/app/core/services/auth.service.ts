import { Injectable, computed, inject, signal } from '@angular/core';

import { HttpClient, HttpHeaders, HttpParams } from '@angular/common/http';

import { Router } from '@angular/router';

import { catchError, Observable, switchMap, tap, throwError } from 'rxjs';

import { environment } from '@env/environment';

import { JwtClaims, OAuthTokenResponse, User, UserRegistration } from '../models';

import { API_BASE_URL, OAUTH_CONFIG } from '../tokens/api.tokens';



interface StoredAuth {

  accessToken: string;

  refreshToken?: string;

  expiresAt: number;

  username: string;

}



@Injectable({ providedIn: 'root' })

export class AuthService {

  private readonly http = inject(HttpClient);

  private readonly router = inject(Router);

  private readonly apiBaseUrl = inject(API_BASE_URL);

  private readonly oauth = inject(OAUTH_CONFIG);



  private readonly authState = signal<StoredAuth | null>(this.readStoredAuth());

  private readonly userProfile = signal<User | null>(null);

  private refreshInFlight: Observable<OAuthTokenResponse> | null = null;



  readonly isAuthenticated = computed(() => {

    const auth = this.authState();

    return !!auth && auth.expiresAt > Date.now();

  });



  readonly currentUser = computed(() => this.userProfile());

  readonly isAdmin = computed(() => {
    const roles = this.userProfile()?.roles ?? '';
    return roles.includes('ROLE_ADMIN');
  });

  readonly accessToken = computed(() => this.authState()?.accessToken ?? null);

  readonly username = computed(() => this.authState()?.username ?? null);



  register(payload: UserRegistration) {

    return this.http.post<User>(`${this.apiBaseUrl}/api/users`, payload);

  }



  login(username: string, password: string) {

    const headers = this.oauthHeaders();

    const body = new HttpParams()

      .set('grant_type', 'password')

      .set('username', username)

      .set('password', password)

      .set('scope', this.oauth.scope);



    return this.http.post<OAuthTokenResponse>(this.oauth.tokenUrl, body.toString(), { headers }).pipe(

      tap((token) => this.persistToken(username, token)),

      switchMap(() => this.loadProfile(username))

    );

  }



  refreshAccessToken(): Observable<OAuthTokenResponse> {

    const auth = this.authState();

    if (!auth?.refreshToken) {

      return throwError(() => new Error('No refresh token available'));

    }



    if (this.refreshInFlight) {

      return this.refreshInFlight;

    }



    const headers = this.oauthHeaders();

    const body = new HttpParams()

      .set('grant_type', 'refresh_token')

      .set('refresh_token', auth.refreshToken);



    this.refreshInFlight = this.http

      .post<OAuthTokenResponse>(this.oauth.tokenUrl, body.toString(), { headers })

      .pipe(

        tap((token) => this.persistToken(auth.username, token)),

        catchError((error) => {

          this.clearSession();

          return throwError(() => error);

        }),

        tap(() => {

          this.refreshInFlight = null;

        })

      );



    return this.refreshInFlight;

  }



  loadProfile(username: string) {

    return this.http.get<User>(`${this.apiBaseUrl}/api/users/username/${username}`).pipe(

      tap((user) => this.userProfile.set(user))

    );

  }



  restoreSession() {

    const auth = this.authState();

    if (!auth) {

      return throwError(() => new Error('No session'));

    }



    if (auth.expiresAt <= Date.now()) {

      return this.refreshAccessToken().pipe(switchMap(() => this.loadProfile(auth.username)));

    }



    return this.loadProfile(auth.username);

  }



  updateProfile(userId: number, payload: Partial<User>) {

    return this.http.put<User>(`${this.apiBaseUrl}/api/users/${userId}`, payload).pipe(

      tap((user) => this.userProfile.set(user))

    );

  }



  logout(): void {

    const token = this.accessToken();

    if (token) {

      this.http.post(`${this.apiBaseUrl}/api/auth/logout`, null).subscribe({

        error: () => this.clearSession(),

        complete: () => this.clearSession()

      });

    } else {

      this.clearSession();

    }

    this.router.navigate(['/auth/login']);

  }



  decodeClaims(token: string): JwtClaims | null {

    try {

      const payload = token.split('.')[1];

      return JSON.parse(atob(payload)) as JwtClaims;

    } catch {

      return null;

    }

  }



  private oauthHeaders(): HttpHeaders {

    return new HttpHeaders({

      Authorization: `Basic ${btoa(`${this.oauth.clientId}:${this.oauth.clientSecret}`)}`,

      'Content-Type': 'application/x-www-form-urlencoded'

    });

  }



  private persistToken(username: string, token: OAuthTokenResponse): void {

    const stored: StoredAuth = {

      accessToken: token.access_token,

      refreshToken: token.refresh_token ?? this.authState()?.refreshToken,

      expiresAt: Date.now() + token.expires_in * 1000 - 30_000,

      username

    };



    this.authState.set(stored);

    localStorage.setItem(environment.authStorageKey, JSON.stringify(stored));

  }



  private readStoredAuth(): StoredAuth | null {

    const raw = localStorage.getItem(environment.authStorageKey);

    if (!raw) {

      return null;

    }



    try {

      return JSON.parse(raw) as StoredAuth;

    } catch {

      return null;

    }

  }



  clearSession(): void {

    this.authState.set(null);

    this.userProfile.set(null);

    localStorage.removeItem(environment.authStorageKey);

  }

}


