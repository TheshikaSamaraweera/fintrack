import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Navigate, useNavigate } from 'react-router-dom';
import { profileApi, queryKeys } from '../api/endpoints';
import { AuthLayout } from '../components/AuthLayout';
import { useProfile } from '../hooks/useProfile';
import { ProfileForm } from '../components/ProfileForm';

/**
 * Onboarding wizard (SPEC §4.2). Phase 0 has the profile step; income, accounts and the
 * daily limit steps are added in Phase 1 once those modules exist.
 */
export function OnboardingPage() {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const profile = useProfile();
  const onboard = useMutation({
    mutationFn: profileApi.onboard,
    onSuccess: (data) => {
      queryClient.setQueryData(queryKeys.profile, data);
      navigate('/', { replace: true });
    },
  });

  if (profile.data?.onboarded) return <Navigate to="/" replace />;

  return (
    <AuthLayout title="Set up your profile" subtitle="Step 1 of 1 · You can change these later in Settings.">
      <ProfileForm submitLabel="Continue" onSubmit={async (values) => void (await onboard.mutateAsync(values))} />
    </AuthLayout>
  );
}
