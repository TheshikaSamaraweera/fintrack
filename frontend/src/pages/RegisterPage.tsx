import { Link, Navigate, useNavigate } from 'react-router-dom';
import { AuthForm } from '../components/AuthForm';
import { AuthLayout } from '../components/AuthLayout';
import { useAuth } from '../auth/useAuth';

export function RegisterPage() {
  const { status, register } = useAuth();
  const navigate = useNavigate();
  if (status === 'authenticated') return <Navigate to="/" replace />;

  return (
    <AuthLayout title="Create your account" subtitle="Budget by envelope, spend by daily limit, save toward goals.">
      <AuthForm
        submitLabel="Create account"
        passwordAutoComplete="new-password"
        onSubmit={async (c) => {
          await register(c);
          navigate('/onboarding', { replace: true });
        }}
      />
      <p className="mt-6 text-center text-sm text-muted">
        Already have an account?{' '}
        <Link to="/login" className="font-semibold text-brand">
          Log in
        </Link>
      </p>
    </AuthLayout>
  );
}
