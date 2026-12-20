import type { ReactNode } from 'react';
import { useQuery } from '@tanstack/react-query';
import { ShieldCheck, Wallet, Zap } from 'lucide-react';
import { healthApi } from '@/lib/api';

interface AuthSplitLayoutProps {
  children: ReactNode;
}

const TRUST_PILLARS = [
  {
    icon: Zap,
    title: 'Instant utility & telecom settlement',
    description:
      'Settle electricity, water, and mobile top-ups with transparent fee previews before you pay.',
  },
  {
    icon: Wallet,
    title: 'Protected available & held balances',
    description:
      'In-flight payments are safely isolated in your held balance until confirmed by the biller.',
  },
  {
    icon: ShieldCheck,
    title: 'Verified security & fraud protection',
    description:
      'Every transaction is safeguarded with duplicate-charge protection and real-time spending limits.',
  },
];

export function AuthSplitLayout({ children }: AuthSplitLayoutProps) {
  const { isSuccess, isLoading } = useQuery({
    queryKey: ['system-health'],
    queryFn: ({ signal }) => healthApi.check(signal),
    retry: 0,
    refetchInterval: 30_000,
  });

  return (
    <div className="min-h-screen w-full flex flex-col lg:flex-row bg-[var(--color-bg-canvas)]">
      {/* Left Institutional Trust Panel (Desktop) */}
      <aside className="hidden lg:flex lg:w-[460px] xl:w-[500px] shrink-0 flex-col justify-between bg-[var(--color-brand-primary)] text-white px-10 py-11 border-r border-[#1E293B] relative overflow-hidden">
        <div className="space-y-9">
          {/* Brand Wordmark */}
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-[var(--color-brand-accent)] text-base font-bold text-white shadow-[0_8px_24px_rgb(53_103_232/32%)]">
              P
            </div>
            <span className="text-xl font-semibold tracking-[-0.02em]">PayLink</span>
          </div>

          {/* Institutional Headline */}
          <div className="space-y-3">
            <p className="text-[11px] font-semibold uppercase tracking-[0.08em] text-[#94A3B8]">
              Digital Wallet &amp; Bill Payments
            </p>
            <h1 className="text-[26px] font-semibold leading-[1.28] tracking-[-0.02em] text-white">
              Modern bill payments built on transparent wallet accounting.
            </h1>
            <p className="text-sm leading-relaxed text-[#94A3B8]">
              Manage your EGP balance, pay electricity, water, and mobile services in seconds, and track every movement in real time.
            </p>
          </div>

          {/* Calm Architecture Trust Box */}
          <div className="rounded-2xl border border-white/10 bg-white/[0.045] p-5 space-y-4 shadow-[0_16px_40px_rgb(0_0_0/12%)]">
            <p className="text-[11px] font-semibold uppercase tracking-[0.08em] text-[#94A3B8]">
              Built for reliability
            </p>
            <ul className="space-y-4">
              {TRUST_PILLARS.map(({ icon: Icon, title, description }) => (
                <li key={title} className="flex items-start gap-3">
                  <span className="mt-0.5 flex h-7 w-7 shrink-0 items-center justify-center rounded-md bg-white/8 text-[#93C5FD]">
                    <Icon className="h-3.5 w-3.5" aria-hidden="true" />
                  </span>
                  <div className="space-y-0.5">
                    <p className="text-[13px] font-medium text-white leading-snug">{title}</p>
                    <p className="text-xs leading-relaxed text-[#94A3B8]">{description}</p>
                  </div>
                </li>
              ))}
            </ul>
          </div>
        </div>

        {/* Service Status Footer */}
        <div className="flex items-center justify-between pt-6 border-t border-white/10 text-xs">
          <div className="flex items-center gap-2">
            <span
              className={
                isSuccess
                  ? 'h-2 w-2 rounded-full bg-[var(--color-status-completed-fg)]'
                  : isLoading
                    ? 'h-2 w-2 rounded-full bg-[#94A3B8]'
                    : 'h-2 w-2 rounded-full bg-[#F59E0B]'
              }
              aria-hidden="true"
            />
            <span className="text-[#CBD5E1]">
              {isSuccess
                ? 'All services operational'
                : isLoading
                  ? 'Checking service status…'
                  : 'Services currently offline'}
            </span>
          </div>
          <span className="text-[#94A3B8]">EGP • Egypt</span>
        </div>
      </aside>

      {/* Mobile Compact Header */}
      <header className="flex lg:hidden items-center justify-between bg-[var(--color-bg-surface)] border-b border-[var(--color-border-hairline)] px-4 h-14">
        <div className="flex items-center gap-2.5">
          <div className="flex h-7 w-7 items-center justify-center rounded-md bg-[var(--color-brand-primary)] text-xs font-bold text-white">
            P
          </div>
          <span className="text-base font-semibold tracking-[-0.01em] text-[var(--color-ink-primary)]">
            PayLink
          </span>
        </div>
        <div className="flex items-center gap-1.5 text-xs text-[var(--color-ink-secondary)]">
          <span
            className={
              isSuccess
                ? 'h-1.5 w-1.5 rounded-full bg-[var(--color-status-completed-fg)]'
                : 'h-1.5 w-1.5 rounded-full bg-[#94A3B8]'
            }
            aria-hidden="true"
          />
          <span>{isSuccess ? 'Operational' : 'Connecting'}</span>
        </div>
      </header>

      {/* Right Centered Auth Form Area */}
      <main className="flex-1 flex items-center justify-center px-4 py-8 sm:px-8 lg:px-12">
        <div className="w-full max-w-[450px]">{children}</div>
      </main>
    </div>
  );
}
