import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../auth/useAuth';
import { useProfile } from '../hooks/useProfile';
import { FullScreenMessage } from './FullScreenMessage';
import { WakingBanner } from './WakingBanner';

export function RequireAuth() {
  const { status } = useAuth();
  const location = useLocation();
  if (status === 'restoring') {
    return (
      <>
        <WakingBanner />
        <FullScreenMessage title="Loading…" />
      </>
    );
  }
  if (status === 'anonymous') {
    return <Navigate to="/login" replace state={{ from: location.pathname }} />;
  }
  return <Outlet />;
}

export function RequireOnboarded() {
  const profile = useProfile();
  if (profile.data) {
    return profile.data.onboarded ? <Outlet /> : <Navigate to="/onboarding" replace />;
  }
  if (profile.isError) {
    return (
      <FullScreenMessage
        title="Couldn't load your profile"
        body="Check your connection and try again."
        action={{ label: 'Retry', onClick: () => void profile.refetch() }}
      />
    );
  }
  return (
    <>
      <WakingBanner />
      <FullScreenMessage title="Loading…" />
    </>
  );
}
