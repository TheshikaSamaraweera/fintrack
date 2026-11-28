import { Link, Navigate, useNavigate } from 'react-router-dom';
import { AuthForm } from '../components/AuthForm';
import { AuthLayout } from '../components/AuthLayout';
import { useAuth } from '../auth/useAuth';

export function LoginPage() {
  const { status, login } = useAuth();
  const navigate = useNavigate();
  if (status === 'authenticated') return <Navigate to="/" replace />;

  return (
    <AuthLayout title="Welcome back" subtitle="Log in to see your budgets.">
      <AuthForm
        submitLabel="Log in"
        passwordAutoComplete="current-password"
        onSubmit={async (c) => {
          await login(c);
          navigate('/', { replace: true });
        }}
      />
      <p className="mt-6 text-center text-sm text-muted">
        New here?{' '}
        <Link to="/register" className="font-semibold text-brand">
          Create an account
        </Link>
      </p>
    </AuthLayout>
  );
}
