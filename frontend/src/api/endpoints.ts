import { request } from './client';
import type { AuthResponse, ProfileRequest, ProfileResponse } from './types';

export interface Credentials {
  email: string;
  password: string;
}

export const authApi = {
  register: (body: Credentials) => request<AuthResponse>('/auth/register', { method: 'POST', body, auth: false }),
  login: (body: Credentials) => request<AuthResponse>('/auth/login', { method: 'POST', body, auth: false }),
  refresh: () => request<AuthResponse>('/auth/refresh', { method: 'POST', auth: false }),
  logout: () => request<undefined>('/auth/logout', { method: 'POST', auth: false }),
};

export const profileApi = {
  get: () => request<ProfileResponse>('/profile'),
  onboard: (body: ProfileRequest) => request<ProfileResponse>('/profile/onboarding', { method: 'POST', body }),
  update: (body: ProfileRequest) => request<ProfileResponse>('/profile', { method: 'PUT', body }),
};

export const queryKeys = {
  profile: ['profile'] as const,
};
