import { createContext, useContext } from 'react';

export interface QuickAddApi {
  /** Opens the quick-add sheet, optionally preselecting an account. */
  open: (opts?: { accountId?: string }) => void;
}

export const QuickAddContext = createContext<QuickAddApi>({ open: () => {} });

export function useQuickAdd(): QuickAddApi {
  return useContext(QuickAddContext);
}
