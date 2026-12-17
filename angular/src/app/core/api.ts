import { InjectionToken } from '@angular/core';

/** Base URL of the bank API (the mock API in the labs, a real gateway in LedgerFlow). Provided. */
export const API_BASE_URL = new InjectionToken<string>('API_BASE_URL', { factory: () => 'http://localhost:3000' });

/** A public third-party API on another origin (FX rates). It must never receive the user's token. Provided. */
export const RATES_URL = new InjectionToken<string>('RATES_URL', { factory: () => 'http://localhost:3001' });
