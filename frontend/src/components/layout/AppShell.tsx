import { useState, type ComponentType } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  Banknote,
  Building2,
  Clock,
  FileSpreadsheet,
  LogOut,
  Menu,
  Percent,
  Receipt,
  Search,
  SlidersHorizontal,
  UserCheck,
  Wallet,
  X,
} from 'lucide-react';
import type { UserRole } from '@/types/api';
import { useAuth } from '@/context/AuthContext';
import { healthApi } from '@/lib/api';
import { cn } from '@/lib/cn';
import { getRoleDisplayName, getUserInitials } from '@/lib/format';

interface NavItem {
  to: string;
  label: string;
  mobileLabel: string;
  icon: ComponentType<{ className?: string }>;
}

const ROLE_NAV_ITEMS: Record<UserRole, NavItem[]> = {
  CUSTOMER: [
    { to: '/dashboard', label: 'Wallet & Ledger', mobileLabel: 'Wallet', icon: Wallet },
    { to: '/pay', label: 'Pay Bills', mobileLabel: 'Pay Bills', icon: Receipt },
    { to: '/payments', label: 'Payments', mobileLabel: 'Payments', icon: Clock },
  ],
  AGENT: [
    { to: '/dashboard', label: 'Wallet & Ledger', mobileLabel: 'Wallet', icon: Wallet },
    { to: '/pay', label: 'Pay Bills', mobileLabel: 'Pay Bills', icon: Receipt },
    { to: '/payments', label: 'Payments', mobileLabel: 'Payments', icon: Clock },
    { to: '/agent/top-up', label: 'Agent Cash Top-Up', mobileLabel: 'Cash Desk', icon: Banknote },
  ],
  SUPPORT: [
    { to: '/support/payments', label: 'Payment Lookup', mobileLabel: 'Lookup', icon: Search },
    { to: '/support/users', label: 'User Controls', mobileLabel: 'Users', icon: UserCheck },
    { to: '/reconciliation', label: 'Reconciliation', mobileLabel: 'Reconcile', icon: FileSpreadsheet },
  ],
  ADMIN: [
    { to: '/admin/billers', label: 'Billers & Services', mobileLabel: 'Billers', icon: Building2 },
    { to: '/admin/fees', label: 'Fees & Promotions', mobileLabel: 'Fees', icon: Percent },
    { to: '/admin/config', label: 'System Config', mobileLabel: 'Config', icon: SlidersHorizontal },
    { to: '/reconciliation', label: 'Reconciliation', mobileLabel: 'Reconcile', icon: FileSpreadsheet },
    { to: '/support/payments', label: 'Payment Lookup', mobileLabel: 'Lookup', icon: Search },
    { to: '/support/users', label: 'User Controls', mobileLabel: 'Users', icon: UserCheck },
  ],
};

function ServiceHealthPill({
  isHealthy,
  isLoading,
}: {
  isHealthy: boolean;
  isLoading: boolean;
}) {
  return (
    <div
      className={cn(
        'flex items-center gap-2 rounded-lg border px-3 py-2 text-xs font-medium',
        isHealthy
          ? 'bg-[var(--color-status-completed-bg)] border-[var(--color-status-completed-bdr)] text-[var(--color-status-completed-fg)]'
          : isLoading
            ? 'bg-[var(--color-bg-subtle)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)]'
            : 'bg-[var(--color-status-unknown-bg)] border-[var(--color-status-unknown-bdr)] text-[var(--color-status-unknown-fg)]',
      )}
    >
      <span
        className={cn(
          'h-1.5 w-1.5 rounded-full shrink-0',
          isHealthy
            ? 'bg-[var(--color-status-completed-fg)]'
            : isLoading
              ? 'bg-[var(--color-ink-muted)]'
              : 'bg-[var(--color-status-unknown-fg)]',
        )}
        aria-hidden="true"
      />
      <span className="truncate">
        {isHealthy
          ? 'System Operational'
          : isLoading
            ? 'Checking status…'
            : 'Service Unavailable'}
      </span>
    </div>
  );
}

export function AppShell() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);

  const { isSuccess: isHealthy, isLoading: isHealthLoading } = useQuery({
    queryKey: ['system-health'],
    queryFn: ({ signal }) => healthApi.check(signal),
    retry: 1,
    refetchInterval: 30_000,
  });

  if (!user) return null;

  const navItems = ROLE_NAV_ITEMS[user.role];
  const mobileBottomItems = navItems.slice(0, 4);
  const roleLabel = getRoleDisplayName(user.role);
  const initials = getUserInitials(user.fullName);

  const handleSignOut = () => {
    setMobileMenuOpen(false);
    logout();
    navigate('/login', { replace: true });
  };

  const renderNavLinks = (onItemClick?: () => void) => (
    <nav aria-label="Workspace navigation" className="space-y-1">
      {navItems.map((item) => {
        const Icon = item.icon;
        return (
          <NavLink
            key={item.to}
            to={item.to}
            onClick={onItemClick}
            className={({ isActive }) =>
              cn(
                'group relative flex items-center gap-2.5 rounded-lg px-3 py-2 text-[13px] font-medium transition-colors duration-150',
                isActive
                  ? 'bg-[var(--color-bg-sidebar-active)] text-[var(--color-ink-primary)]'
                  : 'text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-canvas)] hover:text-[var(--color-ink-primary)]',
              )
            }
          >
            {({ isActive }) => (
              <>
                {isActive && (
                  <span
                    className="absolute left-0 top-1/2 h-5 w-[3px] -translate-y-1/2 rounded-r bg-[var(--color-brand-accent)]"
                    aria-hidden="true"
                  />
                )}
                <Icon
                  className={cn(
                    'h-4 w-4 shrink-0 transition-colors',
                    isActive
                      ? 'text-[var(--color-brand-accent)]'
                      : 'text-[var(--color-ink-muted)] group-hover:text-[var(--color-ink-secondary)]',
                  )}
                  aria-hidden="true"
                />
                <span className="truncate">{item.label}</span>
              </>
            )}
          </NavLink>
        );
      })}
    </nav>
  );

  return (
    <div className="min-h-screen w-full bg-[var(--color-bg-canvas)] flex flex-col lg:flex-row">
      {/* Desktop Left Sidebar (248px, Crisp White + Hairline Border) */}
      <aside className="hidden lg:flex lg:w-[248px] lg:shrink-0 lg:flex-col lg:justify-between lg:sticky lg:top-0 lg:h-screen bg-[var(--color-bg-surface)] border-r border-[var(--color-border-hairline)] px-4 py-5">
        <div className="space-y-6">
          {/* Brand Header */}
          <div className="flex items-center justify-between px-1">
            <div className="flex items-center gap-2.5 min-w-0">
              <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-[var(--color-brand-primary)] text-sm font-bold text-white">
                P
              </div>
              <span className="text-[17px] font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)] truncate">
                PayLink
              </span>
            </div>
            <span className="rounded-md border border-[var(--color-border-hairline)] bg-[var(--color-bg-subtle)] px-2 py-0.5 text-[11px] font-medium text-[var(--color-ink-secondary)] shrink-0">
              {roleLabel}
            </span>
          </div>

          {/* Authorized Role Navigation */}
          <div className="space-y-2">
            <p className="px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
              Workspace
            </p>
            {renderNavLinks()}
          </div>
        </div>

        {/* Footer: Health Indicator + Signed-in Profile & Sign Out */}
        <div className="space-y-3 pt-4 border-t border-[var(--color-border-hairline)]">
          <ServiceHealthPill isHealthy={isHealthy} isLoading={isHealthLoading} />

          <div className="rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-2.5 space-y-2.5">
            <div className="flex items-center gap-2.5 min-w-0">
              <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[var(--color-brand-primary)] text-xs font-semibold text-white">
                {initials}
              </div>
              <div className="min-w-0 flex-1">
                <p className="truncate text-[13px] font-medium text-[var(--color-ink-primary)] leading-tight">
                  {user.fullName}
                </p>
                <p className="truncate text-[11px] text-[var(--color-ink-muted)] leading-tight mt-0.5">
                  {user.email}
                </p>
              </div>
            </div>

            <button
              type="button"
              onClick={handleSignOut}
              className="w-full flex items-center justify-center gap-1.5 rounded-md border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-2.5 py-1.5 text-xs font-medium text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] hover:text-[var(--color-ink-primary)] transition-colors cursor-pointer"
            >
              <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
              <span>Sign out</span>
            </button>
          </div>
        </div>
      </aside>

      {/* Mobile Sticky Top Header (Clean at 390px) */}
      <header className="lg:hidden sticky top-0 z-30 flex h-14 items-center justify-between bg-[var(--color-bg-surface)] border-b border-[var(--color-border-hairline)] px-4">
        <div className="flex items-center gap-2.5 min-w-0">
          <button
            type="button"
            onClick={() => setMobileMenuOpen(true)}
            aria-label="Open navigation menu"
            className="flex h-9 w-9 -ml-1.5 items-center justify-center rounded-lg text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] hover:text-[var(--color-ink-primary)] cursor-pointer"
          >
            <Menu className="h-5 w-5" aria-hidden="true" />
          </button>
          <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-md bg-[var(--color-brand-primary)] text-xs font-bold text-white">
            P
          </div>
          <span className="text-base font-semibold tracking-[-0.01em] text-[var(--color-ink-primary)]">
            PayLink
          </span>
        </div>

        <div className="flex items-center gap-2 shrink-0">
          <span
            title={isHealthy ? 'System Operational' : 'Service Unavailable'}
            className={cn(
              'h-2 w-2 rounded-full',
              isHealthy ? 'bg-[var(--color-status-completed-fg)]' : 'bg-[var(--color-ink-muted)]',
            )}
            aria-hidden="true"
          />
          <span className="rounded-full border border-[var(--color-border-hairline)] bg-[var(--color-bg-subtle)] px-2.5 py-0.5 text-[11px] font-medium text-[var(--color-ink-secondary)]">
            {roleLabel}
          </span>
        </div>
      </header>

      {/* Mobile Slide-Out Navigation Drawer */}
      {mobileMenuOpen && (
        <div className="lg:hidden fixed inset-0 z-50 flex" role="dialog" aria-modal="true" aria-label="Navigation menu">
          <div
            className="fixed inset-0 bg-[#0F172A]/40 backdrop-blur-[1px]"
            onClick={() => setMobileMenuOpen(false)}
          />
          <div className="relative z-10 flex w-[280px] max-w-[82vw] flex-col justify-between bg-[var(--color-bg-surface)] px-4 py-5 shadow-[var(--shadow-float)]">
            <div className="space-y-6">
              <div className="flex items-center justify-between px-1">
                <div className="flex items-center gap-2.5">
                  <div className="flex h-8 w-8 items-center justify-center rounded-lg bg-[var(--color-brand-primary)] text-sm font-bold text-white">
                    P
                  </div>
                  <span className="text-base font-semibold text-[var(--color-ink-primary)]">
                    PayLink
                  </span>
                </div>
                <button
                  type="button"
                  onClick={() => setMobileMenuOpen(false)}
                  aria-label="Close navigation menu"
                  className="flex h-8 w-8 items-center justify-center rounded-lg text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] cursor-pointer"
                >
                  <X className="h-4 w-4" aria-hidden="true" />
                </button>
              </div>

              <div className="space-y-2">
                <p className="px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                  {roleLabel} Workspace
                </p>
                {renderNavLinks(() => setMobileMenuOpen(false))}
              </div>
            </div>

            <div className="space-y-3 pt-4 border-t border-[var(--color-border-hairline)]">
              <ServiceHealthPill isHealthy={isHealthy} isLoading={isHealthLoading} />
              <div className="rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-3 space-y-2.5">
                <div className="flex items-center gap-2.5 min-w-0">
                  <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-[var(--color-brand-primary)] text-xs font-semibold text-white">
                    {initials}
                  </div>
                  <div className="min-w-0 flex-1">
                    <p className="truncate text-[13px] font-medium text-[var(--color-ink-primary)]">
                      {user.fullName}
                    </p>
                    <p className="truncate text-[11px] text-[var(--color-ink-muted)]">
                      {user.email}
                    </p>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={handleSignOut}
                  className="w-full flex items-center justify-center gap-1.5 rounded-md border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-2.5 py-1.5 text-xs font-medium text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] cursor-pointer"
                >
                  <LogOut className="h-3.5 w-3.5" aria-hidden="true" />
                  <span>Sign out</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      )}

      {/* Main Content Area */}
      <main className="flex-1 min-w-0 px-4 py-6 pb-24 sm:px-6 lg:px-8 lg:py-8 lg:pb-10">
        <div className="mx-auto w-full max-w-[1160px]">
          <Outlet />
        </div>
      </main>

      {/* Mobile Sticky Bottom Navigation (Fits cleanly at 390px without clipping) */}
      <nav
        aria-label="Primary mobile navigation"
        className="lg:hidden fixed bottom-0 inset-x-0 z-30 h-16 bg-[var(--color-bg-surface)] border-t border-[var(--color-border-hairline)] grid"
        style={{ gridTemplateColumns: `repeat(${mobileBottomItems.length}, minmax(0, 1fr))` }}
      >
        {mobileBottomItems.map((item) => {
          const Icon = item.icon;
          return (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                cn(
                  'relative flex flex-col items-center justify-center gap-1 px-1 text-[11px] font-medium transition-colors',
                  isActive
                    ? 'text-[var(--color-brand-accent)]'
                    : 'text-[var(--color-ink-muted)]',
                )
              }
            >
              {({ isActive }) => (
                <>
                  {isActive && (
                    <span
                      className="absolute top-0 left-1/2 h-[2.5px] w-7 -translate-x-1/2 rounded-b bg-[var(--color-brand-accent)]"
                      aria-hidden="true"
                    />
                  )}
                  <Icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                  <span className="truncate max-w-full leading-none">{item.mobileLabel}</span>
                </>
              )}
            </NavLink>
          );
        })}
      </nav>
    </div>
  );
}
