import { useMemo, useState } from 'react';
import { Outlet } from 'react-router-dom';
import { BottomNav } from './BottomNav';
import { OfflineSync } from './OfflineSync';
import { QuickAddContext, type QuickAddApi } from './quickAddContext';
import { QuickAddSheet } from './QuickAddSheet';
import { WakingBanner } from './WakingBanner';

/** Mobile-first frame: centered column, content scrolls above a fixed bottom nav. */
export function AppShell() {
  const [quickAdd, setQuickAdd] = useState<{ open: boolean; accountId?: string }>({ open: false });
  const api = useMemo<QuickAddApi>(() => ({ open: (opts) => setQuickAdd({ open: true, accountId: opts?.accountId }) }), []);
  return (
    <QuickAddContext.Provider value={api}>
      <div className="mx-auto flex min-h-dvh max-w-md flex-col">
        <WakingBanner />
        <OfflineSync />
        <main className="flex-1 px-4 pb-28 pt-[max(1rem,env(safe-area-inset-top))]">
          <Outlet />
        </main>
        <BottomNav onAdd={() => api.open()} />
        <QuickAddSheet
          open={quickAdd.open}
          preselectAccountId={quickAdd.accountId}
          onOpenChange={(open) => setQuickAdd((q) => ({ ...q, open }))}
        />
      </div>
    </QuickAddContext.Provider>
  );
}
