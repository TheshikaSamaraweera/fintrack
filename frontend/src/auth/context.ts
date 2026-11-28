import { createContext } from 'react';
import type { Credentials } from '../api/endpoints';

export type Status = 'restoring' | 'authenticated' | 'anonymous';

export interface AuthState {
  status: Status;
  login: (c: Credentials) => Promise<void>;
  register: (c: Credentials) => Promise<void>;
  logout: () => Promise<void>;
}

export const AuthContext = createContext<AuthState | null>(null);
