interface Props {
  title: string;
  body?: string;
  action?: { label: string; onClick: () => void };
}

export function FullScreenMessage({ title, body, action }: Props) {
  return (
    <main className="mx-auto flex min-h-dvh max-w-md flex-col items-center justify-center gap-3 px-6 text-center">
      <h1 className="text-lg font-semibold">{title}</h1>
      {body && <p className="text-sm text-muted">{body}</p>}
      {action && (
        <button type="button" className="btn-primary mt-2" onClick={action.onClick}>
          {action.label}
        </button>
      )}
    </main>
  );
}
