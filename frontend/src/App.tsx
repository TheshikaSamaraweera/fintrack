import { Navigate, Route, Routes } from 'react-router-dom';
import { AppShell } from './components/AppShell';
import { RequireAuth, RequireOnboarded } from './components/Guards';
import { HomePage } from './pages/HomePage';
import { LoginPage } from './pages/LoginPage';
import { RegisterPage } from './pages/RegisterPage';
import { OnboardingPage } from './pages/OnboardingPage';
import { PlaceholderPage } from './pages/PlaceholderPage';
import { SettingsPage } from './pages/SettingsPage';

export function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route path="/register" element={<RegisterPage />} />
      <Route element={<RequireAuth />}>
        <Route path="/onboarding" element={<OnboardingPage />} />
        <Route element={<RequireOnboarded />}>
          <Route element={<AppShell />}>
            <Route index element={<HomePage />} />
            <Route
              path="accounts"
              element={<PlaceholderPage title="Accounts" body="Create envelopes like Personal, Family and Fixed Deposit, then set daily limits. Coming in Phase 1." />}
            />
            <Route
              path="goals"
              element={<PlaceholderPage title="Goals" body="Save toward a bike, a laptop or an emergency fund. Coming in Phase 2." />}
            />
            <Route
              path="insights"
              element={<PlaceholderPage title="Insights" body="Weekly and monthly summaries, heatmaps and overspend alerts. Coming in Phase 2." />}
            />
            <Route path="settings" element={<SettingsPage />} />
          </Route>
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
