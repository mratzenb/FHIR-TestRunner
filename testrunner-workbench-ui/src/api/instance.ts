import { ApiClient } from './client';

/** The one client the views use; same origin, with the cookie of the printed link. */
export const api = new ApiClient();
