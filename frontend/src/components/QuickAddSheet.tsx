import { useEffect, useRef } from 'react';
import { Icon } from './Icon';

/** Bottom sheet for quick-add. Phase 0 ships the shell; the keypad and form arrive in Phase 1. */
export function QuickAddSheet({ open, onClose }: { open: boolean; onClose: () => void }) {
  const dialogRef = useRef<HTMLDialogElement>(null);

  useEffect(() => {
    const dialog = dialogRef.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal?.();
    if (!open && dialog.open) dialog.close?.();
  }, [open]);

  return (
    <dialog
      ref={dialogRef}
      onClose={onClose}
      onClick={(e) => {
        if (e.target === dialogRef.current) onClose();
      }}
      aria-labelledby="quick-add-title"
      className="sheet"
    >
      <div className="mx-auto max-w-md rounded-t-3xl bg-surface p-5 pb-[max(1.25rem,env(safe-area-inset-bottom))]">
        <div className="mx-auto mb-4 h-1.5 w-10 rounded-full bg-line" aria-hidden />
        <div className="flex items-center justify-between">
          <h2 id="quick-add-title" className="text-lg font-semibold">
            Add expense
          </h2>
          <button type="button" onClick={onClose} aria-label="Close" className="btn-icon">
            <Icon name="close" className="size-5" />
          </button>
        </div>
        <p className="mt-3 text-sm text-muted">
          Quick-add (amount → category → save, in under 3 seconds) arrives in Phase 1, once accounts and the ledger exist.
        </p>
        <button type="button" onClick={onClose} className="btn-primary mt-6 w-full">
          Got it
        </button>
      </div>
    </dialog>
  );
}
