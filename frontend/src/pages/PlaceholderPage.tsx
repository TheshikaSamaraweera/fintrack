export function PlaceholderPage({ title, body }: { title: string; body: string }) {
  return (
    <div className="flex flex-col gap-4">
      <h1 className="text-2xl font-bold">{title}</h1>
      <div className="card text-sm text-muted">{body}</div>
    </div>
  );
}
