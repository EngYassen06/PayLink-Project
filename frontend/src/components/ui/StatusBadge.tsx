import type { PaymentStatus } from '@/types/api';
import { cn } from '@/lib/cn';
import { getPaymentStatusLabel } from '@/lib/format';

interface StatusStyleConfig {
  containerClass: string;
  dotClass: string;
  pulse?: boolean;
  hollow?: boolean;
}

const DETAILED_STYLE_MAP: Record<PaymentStatus, StatusStyleConfig> = {
  Completed: {
    containerClass:
      'bg-[var(--color-status-completed-bg)] text-[var(--color-status-completed-fg)] border-[var(--color-status-completed-bdr)]',
    dotClass: 'bg-[var(--color-status-completed-fg)]',
  },
  SentToBiller: {
    containerClass:
      'bg-[var(--color-status-sent-bg)] text-[var(--color-status-sent-fg)] border-[var(--color-status-sent-bdr)]',
    dotClass: 'bg-[var(--color-status-sent-fg)]',
    pulse: true,
  },
  FundsHeld: {
    containerClass:
      'bg-[var(--color-status-held-bg)] text-[var(--color-status-held-fg)] border-[var(--color-status-held-bdr)]',
    dotClass: 'bg-[var(--color-status-held-fg)]',
  },
  Initiated: {
    containerClass:
      'bg-[var(--color-status-held-bg)] text-[var(--color-status-held-fg)] border-[var(--color-status-held-bdr)]',
    dotClass: 'border-[var(--color-status-held-fg)]',
    hollow: true,
  },
  Unknown: {
    containerClass:
      'bg-[var(--color-status-unknown-bg)] text-[var(--color-status-unknown-fg)] border-[var(--color-status-unknown-bdr)]',
    dotClass: 'bg-[var(--color-status-unknown-fg)]',
  },
  Refunded: {
    containerClass:
      'bg-[var(--color-status-refunded-bg)] text-[var(--color-status-refunded-fg)] border-[var(--color-status-refunded-bdr)]',
    dotClass: 'bg-[var(--color-status-refunded-fg)]',
  },
  Failed: {
    containerClass:
      'bg-[var(--color-status-danger-bg)] text-[var(--color-status-danger-fg)] border-[var(--color-status-danger-bdr)]',
    dotClass: 'bg-[var(--color-status-danger-fg)]',
  },
  Rejected: {
    containerClass:
      'bg-[var(--color-status-danger-bg)] text-[var(--color-status-danger-fg)] border-[var(--color-status-danger-bdr)]',
    dotClass: 'bg-[var(--color-status-danger-fg)]',
  },
};

function getConsumerStyle(status: PaymentStatus): StatusStyleConfig {
  switch (status) {
    case 'Completed':
      return DETAILED_STYLE_MAP.Completed;
    case 'SentToBiller':
    case 'FundsHeld':
    case 'Initiated':
    case 'Unknown':
      return DETAILED_STYLE_MAP.SentToBiller;
    case 'Refunded':
      return DETAILED_STYLE_MAP.Refunded;
    case 'Failed':
    case 'Rejected':
      return DETAILED_STYLE_MAP.Failed;
  }
}

export interface StatusBadgeProps {
  status: PaymentStatus;
  /** When true, displays exact internal backend statuses (for Support & Admin views). */
  detailed?: boolean;
  className?: string;
}

export function StatusBadge({
  status,
  detailed = false,
  className,
}: StatusBadgeProps) {
  const cfg = detailed ? DETAILED_STYLE_MAP[status] : getConsumerStyle(status);
  const label = getPaymentStatusLabel(status, detailed);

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
      {label}
    </span>
  );
}
