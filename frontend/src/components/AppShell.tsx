import { useState } from 'react';
import { Outlet } from 'react-router-dom';
import { BottomNav } from './BottomNav';
import { QuickAddSheet } from './QuickAddSheet';
import { WakingBanner } from './WakingBanner';

/** Mobile-first frame: centered column, content scrolls above a fixed bottom nav. */
export function AppShell() {
  const [quickAddOpen, setQuickAddOpen] = useState(false);
  return (
    <div className="mx-auto flex min-h-dvh max-w-md flex-col">
      <WakingBanner />
      <main className="flex-1 px-4 pb-28 pt-[max(1rem,env(safe-area-inset-top))]">
        <Outlet />
      </main>
      <BottomNav onAdd={() => setQuickAddOpen(true)} />
      <QuickAddSheet open={quickAddOpen} onClose={() => setQuickAddOpen(false)} />
    </div>
  );
}
