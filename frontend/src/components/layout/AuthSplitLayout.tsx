import type { ReactNode } from 'react';
import { Receipt, ShieldCheck, Zap } from 'lucide-react';

interface AuthSplitLayoutProps {
  children: ReactNode;
}

const HIGHLIGHTS = [
  {
    icon: Zap,
    text: 'Pay electricity, water, and mobile bills in seconds.',
  },
  {
    icon: ShieldCheck,
    text: 'See your exact bill and fee before you confirm.',
  },
  {
    icon: Receipt,
    text: 'Keep every receipt and payment organized in one place.',
  },
];

export function AuthSplitLayout({ children }: AuthSplitLayoutProps) {
  return (
    <div className="min-h-screen w-full flex flex-col lg:flex-row bg-[var(--color-bg-canvas)]">
      {/* Left Calm Brand Panel (Desktop) */}
      <aside className="hidden lg:flex lg:w-[440px] xl:w-[480px] shrink-0 flex-col justify-between bg-[var(--color-brand-primary)] text-white px-10 py-11 border-r border-[#1E293B]">
        <div className="space-y-10">
          {/* Brand Wordmark */}
          <div className="flex items-center gap-3">
            <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-[var(--color-brand-accent)] text-base font-bold text-white shadow-[0_8px_24px_rgb(53_103_232/32%)]">
              P
            </div>
            <span className="text-xl font-semibold tracking-[-0.02em]">PayLink</span>
          </div>

          {/* Headline */}
          <div className="space-y-3">
            <h1 className="text-[28px] font-semibold leading-[1.25] tracking-[-0.02em] text-white">
              Simple, fast bill payments.
            </h1>
            <p className="text-sm leading-relaxed text-[#94A3B8]">
              One clean wallet for all your utility bills and mobile recharges.
            </p>
          </div>

          {/* Minimal Benefits List */}
          <ul className="space-y-4 pt-2">
            {HIGHLIGHTS.map(({ icon: Icon, text }) => (
              <li key={text} className="flex items-center gap-3">
                <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-white/8 text-[#93C5FD]">
                  <Icon className="h-4 w-4" aria-hidden="true" />
                </span>
                <span className="text-[13px] text-[#E2E8F0] leading-snug">{text}</span>
              </li>
            ))}
          </ul>
        </div>

        <div className="pt-6 border-t border-white/10 text-xs text-[#94A3B8]">
          PayLink • Egypt (EGP)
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
      </header>

      {/* Right Centered Auth Form Area */}
      <main className="flex-1 flex items-center justify-center px-4 py-8 sm:px-8 lg:px-12">
        <div className="w-full max-w-[440px]">{children}</div>
      </main>
    </div>
  );
}
