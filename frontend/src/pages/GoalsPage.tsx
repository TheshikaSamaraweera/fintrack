import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { goalsApi, queryKeys } from '../api/endpoints';
import type { Goal } from '../api/types';
import { ErrorText } from '../components/ErrorText';
import { GoalCard } from '../components/GoalCard';
import { Icon } from '../components/Icon';
import { useGoals } from '../hooks/useMoneyData';

export function GoalsPage() {
  const goals = useGoals();
  const qc = useQueryClient();
  const reorder = useMutation({
    mutationFn: goalsApi.reorder,
    onSuccess: (list) => qc.setQueryData(queryKeys.goals, list),
  });
  const list = goals.data ?? [];

  const move = (index: number, by: -1 | 1) => {
    const ids = list.map((g) => g.id);
    const [id] = ids.splice(index, 1);
    if (!id) return;
    ids.splice(index + by, 0, id);
    reorder.mutate(ids);
  };

  return (
    <div className="flex flex-col gap-4">
      <header className="flex items-center justify-between">
        <h1 className="text-2xl font-bold">Goals</h1>
        <Link to="/goals/new" className="btn-primary min-h-11 px-4">
          <Icon name="plus" className="mr-1 size-5" /> New goal
        </Link>
      </header>
      {goals.isPending && <div className="card h-32 animate-pulse" aria-label="Loading" />}
      {list.length === 0 && goals.isSuccess && (
        <div className="card text-sm">
          <p className="font-medium">No goals yet</p>
          <p className="mt-1 text-muted">
            Save toward a bike, a laptop or an emergency fund. Days you stay under your limit can top it up.
          </p>
        </div>
      )}
      {list.length > 1 && <p className="text-sm text-muted">The top goal gets your saved-money suggestions.</p>}
      <ErrorText error={reorder.error} />
      <ol className="flex flex-col gap-3">
        {list.map((g: Goal, i) => (
          <li key={g.id} className="flex flex-col gap-1">
            <GoalCard goal={g} />
            {list.length > 1 && (
              <div className="flex justify-end gap-1">
                <button
                  type="button"
                  className="btn-icon"
                  aria-label={`Move ${g.name} up`}
                  disabled={i === 0 || reorder.isPending}
                  onClick={() => move(i, -1)}
                >
                  <Icon name="up" className="size-5" />
                </button>
                <button
                  type="button"
                  className="btn-icon"
                  aria-label={`Move ${g.name} down`}
                  disabled={i === list.length - 1 || reorder.isPending}
                  onClick={() => move(i, 1)}
                >
                  <Icon name="down" className="size-5" />
                </button>
              </div>
            )}
          </li>
        ))}
      </ol>
    </div>
  );
}
