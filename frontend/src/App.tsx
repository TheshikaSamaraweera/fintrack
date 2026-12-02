import { Navigate, Route, Routes } from 'react-router-dom';
import { AppShell } from './components/AppShell';
import { RequireAuth, RequireOnboarded } from './components/Guards';
import { AccountDetailPage } from './pages/AccountDetailPage';
import { AccountFormPage } from './pages/AccountFormPage';
import { AccountsPage } from './pages/AccountsPage';
import { CategoriesPage } from './pages/CategoriesPage';
import { ExpenseEditPage } from './pages/ExpenseEditPage';
import { HomePage } from './pages/HomePage';
import { LoginPage } from './pages/LoginPage';
import { RegisterPage } from './pages/RegisterPage';
import { OnboardingPage } from './pages/OnboardingPage';
import { GoalDetailPage } from './pages/GoalDetailPage';
import { GoalFormPage } from './pages/GoalFormPage';
import { GoalsPage } from './pages/GoalsPage';
import { InsightsPage } from './pages/InsightsPage';
import { MonthlySummaryPage } from './pages/MonthlySummaryPage';
import { NotificationsPage } from './pages/NotificationsPage';
import { WeeklySummaryPage } from './pages/WeeklySummaryPage';
import { SettingsPage } from './pages/SettingsPage';
import { BillsPage } from './pages/BillsPage';
import { MonthlyReportPage } from './pages/MonthlyReportPage';
import { TemplatesPage } from './pages/TemplatesPage';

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
            <Route path="accounts" element={<AccountsPage />} />
            <Route path="accounts/new" element={<AccountFormPage />} />
            <Route path="accounts/:id" element={<AccountDetailPage />} />
            <Route path="accounts/:id/edit" element={<AccountFormPage />} />
            <Route path="expenses/:id" element={<ExpenseEditPage />} />
            <Route path="goals" element={<GoalsPage />} />
            <Route path="goals/new" element={<GoalFormPage />} />
            <Route path="goals/:id" element={<GoalDetailPage />} />
            <Route path="goals/:id/edit" element={<GoalFormPage />} />
            <Route path="insights" element={<InsightsPage />} />
            <Route path="insights/weekly" element={<WeeklySummaryPage />} />
            <Route path="insights/monthly" element={<MonthlySummaryPage />} />
            <Route path="notifications" element={<NotificationsPage />} />
            <Route path="settings" element={<SettingsPage />} />
            <Route path="settings/categories" element={<CategoriesPage />} />
            <Route path="settings/bills" element={<BillsPage />} />
            <Route path="settings/templates" element={<TemplatesPage />} />
          </Route>
          {/* Outside the app shell: a clean page to print or save as PDF. */}
          <Route path="reports/:month" element={<MonthlyReportPage />} />
        </Route>
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
