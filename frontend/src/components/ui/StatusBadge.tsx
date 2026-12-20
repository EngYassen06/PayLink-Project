import type { PaymentStatus } from '@/types/api';
import { cn } from '@/lib/cn';

interface StatusStyleConfig {
  label: string;
  containerClass: string;
  dotClass: string;
  pulse?: boolean;
  hollow?: boolean;
}

const STATUS_MAP: Record<PaymentStatus, StatusStyleConfig> = {
  Completed: {
    label: 'Completed',
    containerClass:
      'bg-[var(--color-status-completed-bg)] text-[var(--color-status-completed-fg)] border-[var(--color-status-completed-bdr)]',
    dotClass: 'bg-[var(--color-status-completed-fg)]',
  },
  SentToBiller: {
    label: 'Sent to Biller',
    containerClass:
      'bg-[var(--color-status-sent-bg)] text-[var(--color-status-sent-fg)] border-[var(--color-status-sent-bdr)]',
    dotClass: 'bg-[var(--color-status-sent-fg)]',
    pulse: true,
  },
  FundsHeld: {
    label: 'Funds Held',
    containerClass:
      'bg-[var(--color-status-held-bg)] text-[var(--color-status-held-fg)] border-[var(--color-status-held-bdr)]',
    dotClass: 'bg-[var(--color-status-held-fg)]',
  },
  Initiated: {
    label: 'Initiated',
    containerClass:
      'bg-[var(--color-status-held-bg)] text-[var(--color-status-held-fg)] border-[var(--color-status-held-bdr)]',
    dotClass: 'border-[var(--color-status-held-fg)]',
    hollow: true,
  },
  Unknown: {
    label: 'Pending Review',
    containerClass:
      'bg-[var(--color-status-unknown-bg)] text-[var(--color-status-unknown-fg)] border-[var(--color-status-unknown-bdr)]',
    dotClass: 'bg-[var(--color-status-unknown-fg)]',
  },
  Refunded: {
    label: 'Refunded',
    containerClass:
      'bg-[var(--color-status-refunded-bg)] text-[var(--color-status-refunded-fg)] border-[var(--color-status-refunded-bdr)]',
    dotClass: 'bg-[var(--color-status-refunded-fg)]',
  },
  Failed: {
    label: 'Failed',
    containerClass:
      'bg-[var(--color-status-danger-bg)] text-[var(--color-status-danger-fg)] border-[var(--color-status-danger-bdr)]',
    dotClass: 'bg-[var(--color-status-danger-fg)]',
  },
  Rejected: {
    label: 'Rejected',
    containerClass:
      'bg-[var(--color-status-danger-bg)] text-[var(--color-status-danger-fg)] border-[var(--color-status-danger-bdr)]',
    dotClass: 'bg-[var(--color-status-danger-fg)]',
  },
};

export interface StatusBadgeProps {
  status: PaymentStatus;
  className?: string;
}

export function StatusBadge({ status, className }: StatusBadgeProps) {
  const cfg = STATUS_MAP[status];

  return (
    <span
      className={cn(
        'inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-medium leading-4 whitespace-nowrap',
        cfg.containerClass,
        className,
      )}
    >
      {cfg.pulse ? (
        <span className="relative flex h-2 w-2 items-center justify-center" aria-hidden="true">
          <span className="animate-status-pulse absolute inline-flex h-full w-full rounded-full bg-[var(--color-status-sent-fg)]/45" />
          <span className="relative inline-flex h-1.5 w-1.5 rounded-full bg-[var(--color-status-sent-fg)]" />
        </span>
      ) : cfg.hollow ? (
        <span
          className={cn('h-1.5 w-1.5 rounded-full border-[1.5px] bg-transparent', cfg.dotClass)}
          aria-hidden="true"
        />
      ) : (
        <span className={cn('h-1.5 w-1.5 rounded-full', cfg.dotClass)} aria-hidden="true" />
      )}
      {cfg.label}
    </span>
  );
}
