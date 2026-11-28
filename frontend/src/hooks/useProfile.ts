import { useQuery } from '@tanstack/react-query';
import { profileApi, queryKeys } from '../api/endpoints';

export function useProfile() {
  return useQuery({ queryKey: queryKeys.profile, queryFn: profileApi.get });
}
