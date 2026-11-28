import { useState, type FormEvent } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { categoriesApi, queryKeys } from '../api/endpoints';
import type { Category } from '../api/types';
import { ErrorText } from '../components/ErrorText';
import { Icon } from '../components/Icon';
import { PICKABLE_ICONS } from '../lib/icons';
import { useCategories } from '../hooks/useMoneyData';
import { fieldErrors } from '../lib/errors';

/** Category CRUD (SPEC §4.17). Used categories are archived instead of deleted. */
export function CategoriesPage() {
  const { data: categories = [] } = useCategories();
  const [editing, setEditing] = useState<Category | 'new' | null>(null);

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center gap-2">
        <Link to="/settings" aria-label="Back" className="btn-icon -ml-2">
          <Icon name="back" className="size-6" />
        </Link>
        <h1 className="flex-1 text-2xl font-bold">Categories</h1>
        <button type="button" onClick={() => setEditing('new')} className="btn-icon border border-line bg-surface" aria-label="New category">
          <Icon name="plus" className="size-5" />
        </button>
      </header>
      {editing && (
        <CategoryEditor key={editing === 'new' ? 'new' : editing.id} category={editing === 'new' ? undefined : editing} onDone={() => setEditing(null)} />
      )}
      <ul className="card divide-y divide-line p-0">
        {categories.map((c) => (
          <li key={c.id}>
            <button type="button" onClick={() => setEditing(c)} className="flex min-h-14 w-full items-center gap-3 px-4 text-left">
              <Icon name={c.icon} className="size-5 text-muted" />
              <span className="flex-1">{c.name}</span>
              <span className="text-xs text-muted">{c.recentUses ? `${c.recentUses} in 90 days` : ''}</span>
              <Icon name="edit" className="size-4 text-muted" />
            </button>
          </li>
        ))}
      </ul>
    </div>
  );
}

function CategoryEditor({ category, onDone }: { category?: Category; onDone: () => void }) {
  const qc = useQueryClient();
  const [name, setName] = useState(category?.name ?? '');
  const [icon, setIcon] = useState(category?.icon ?? 'tag');
  const done = async () => {
    await qc.invalidateQueries({ queryKey: queryKeys.categories });
    onDone();
  };
  const save = useMutation({
    mutationFn: () => (category ? categoriesApi.update(category.id, { name, icon }) : categoriesApi.create({ name, icon })),
    onSuccess: done,
  });
  const remove = useMutation({ mutationFn: () => categoriesApi.remove(category?.id ?? ''), onSuccess: done });
  const server = fieldErrors(save.error);

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (name.trim()) save.mutate();
  };

  return (
    <form onSubmit={submit} className="card flex flex-col gap-3" aria-label={category ? 'Edit category' : 'New category'}>
      <div>
        <label htmlFor="cat-name" className="field-label">
          Name
        </label>
        <input id="cat-name" maxLength={30} value={name} onChange={(e) => setName(e.target.value)} className="field-input" />
        {server.name && <p className="field-error">{server.name}</p>}
      </div>
      <fieldset>
        <legend className="field-label">Icon</legend>
        <div className="flex flex-wrap gap-2">
          {PICKABLE_ICONS.map((i) => (
            <button
              key={i}
              type="button"
              aria-label={`Icon ${i}`}
              aria-pressed={icon === i}
              onClick={() => setIcon(i)}
              className={`flex size-11 items-center justify-center rounded-xl border ${icon === i ? 'border-brand bg-brand/10 text-brand' : 'border-line'}`}
            >
              <Icon name={i} className="size-5" />
            </button>
          ))}
        </div>
      </fieldset>
      <ErrorText error={Object.keys(server).length ? null : save.error ?? remove.error} />
      <div className="grid grid-cols-2 gap-2">
        <button type="button" className="btn-secondary" onClick={onDone}>
          Cancel
        </button>
        <button type="submit" className="btn-primary" disabled={save.isPending || !name.trim()}>
          Save
        </button>
      </div>
      {category && (
        <button type="button" className="text-sm font-medium text-exceeded" onClick={() => remove.mutate()}>
          Remove category (archived if it has expenses)
        </button>
      )}
    </form>
  );
}
