import type { ReactNode } from 'react';
import { WakingBanner } from './WakingBanner';

export function AuthLayout({ title, subtitle, children }: { title: string; subtitle: string; children: ReactNode }) {
  return (
    <div className="mx-auto flex min-h-dvh max-w-md flex-col px-6 pb-8 pt-[max(3rem,env(safe-area-inset-top))]">
      <WakingBanner />
      <div className="mb-8">
        <div className="mb-6 flex size-12 items-center justify-center rounded-2xl bg-brand text-xl font-bold text-white dark:text-bg" aria-hidden>
          F
        </div>
        <h1 className="text-2xl font-bold">{title}</h1>
        <p className="mt-1 text-muted">{subtitle}</p>
      </div>
      {children}
    </div>
  );
}
