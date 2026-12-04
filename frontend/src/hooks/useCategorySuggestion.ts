import { useEffect, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { categoriesApi, queryKeys } from '../api/endpoints';

const DEBOUNCE_MS = 350;

/**
 * The category the server suggests for a note (SPEC §11 Phase 4), while no category is picked yet.
 * Only model and keyword answers count: "most used" is already the first chip.
 */
export function useCategorySuggestion(note: string, enabled: boolean): string | null {
  const trimmed = note.trim();
  const [debounced, setDebounced] = useState(trimmed);
  useEffect(() => {
    const t = setTimeout(() => setDebounced(trimmed), DEBOUNCE_MS);
    return () => clearTimeout(t);
  }, [trimmed]);

  const { data } = useQuery({
    queryKey: queryKeys.categorySuggestion(debounced),
    queryFn: ({ signal }) => categoriesApi.suggest(debounced, signal),
    enabled: enabled && debounced.length >= 2,
    staleTime: 5 * 60_000,
    retry: false,
  });
  if (!enabled || debounced.length < 2 || !data) return null;
  return data.source === 'MODEL' || data.source === 'KEYWORD' ? data.categoryId : null;
}
