import { cn } from '@/lib/cn';
import { formatMoneyNumber } from '@/lib/format';

export type MoneySize = 'sm' | 'md' | 'lg' | 'hero';
export type MoneyTone = 'default' | 'credit' | 'held' | 'muted' | 'danger';

export interface MoneyAmountProps {
  amount: number;
  currency?: string;
  size?: MoneySize;
  tone?: MoneyTone;
  signed?: boolean;
  currencyPosition?: 'prefix' | 'suffix';
  className?: string;
}

const VALUE_SIZE_CLASSES: Record<MoneySize, string> = {
  sm: 'text-xs font-medium',
  md: 'text-[13px] font-medium',
  lg: 'text-lg font-semibold tracking-[-0.01em]',
  hero: 'text-[28px] font-bold tracking-[-0.02em] leading-9',
};

const CURRENCY_SIZE_CLASSES: Record<MoneySize, string> = {
  sm: 'text-[10px]',
  md: 'text-[11px]',
  lg: 'text-xs',
  hero: 'text-sm font-medium',
};

const TONE_CLASSES: Record<MoneyTone, string> = {
  default: 'text-[var(--color-ink-primary)]',
  credit: 'text-[var(--color-status-completed-fg)]',
  held: 'text-[var(--color-status-held-fg)]',
  muted: 'text-[var(--color-ink-muted)]',
  danger: 'text-[var(--color-status-danger-fg)]',
};

export function MoneyAmount({
  amount,
  currency = 'EGP',
  size = 'md',
  tone = 'default',
  signed = false,
  currencyPosition = 'prefix',
  className,
}: MoneyAmountProps) {
  const isNegative = amount < 0;
  const isPositive = amount > 0;
  const signPrefix = signed ? (isNegative ? '-' : isPositive ? '+' : '') : isNegative ? '-' : '';
  const formatted = `${signPrefix}${formatMoneyNumber(Math.abs(amount))}`;

  return (
    <span
      className={cn(
        'inline-flex items-baseline gap-1 font-money whitespace-nowrap',
        TONE_CLASSES[tone],
        className,
      )}
    >
      {currencyPosition === 'prefix' && (
        <span className={cn('text-[var(--color-ink-muted)] font-normal', CURRENCY_SIZE_CLASSES[size])}>
          {currency}
        </span>
      )}
      <span className={VALUE_SIZE_CLASSES[size]}>{formatted}</span>
      {currencyPosition === 'suffix' && (
        <span className={cn('text-[var(--color-ink-muted)] font-normal', CURRENCY_SIZE_CLASSES[size])}>
          {currency}
        </span>
      )}
    </span>
  );
}
