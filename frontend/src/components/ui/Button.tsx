import { forwardRef, type ButtonHTMLAttributes, type ReactNode } from 'react';
import { Loader2 } from 'lucide-react';
import { cn } from '@/lib/cn';

export type ButtonVariant =
  | 'primary'
  | 'secondary'
  | 'outline'
  | 'ghost'
  | 'destructive'
  | 'destructiveOutline';

export type ButtonSize = 'sm' | 'md' | 'lg';

export interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  variant?: ButtonVariant;
  size?: ButtonSize;
  loading?: boolean;
  fullWidth?: boolean;
  leftIcon?: ReactNode;
  rightIcon?: ReactNode;
}

const VARIANT_CLASSES: Record<ButtonVariant, string> = {
  primary:
    'bg-[var(--color-brand-primary)] text-[var(--color-ink-on-primary)] hover:bg-[var(--color-brand-primary-hover)] focus-visible:ring-[var(--color-brand-accent)]/30 shadow-xs',
  secondary:
    'bg-[var(--color-brand-accent)] text-[var(--color-ink-on-primary)] hover:bg-[var(--color-brand-accent-hover)] focus-visible:ring-[var(--color-brand-accent)]/35 shadow-xs',
  outline:
    'bg-[var(--color-bg-surface)] text-[var(--color-ink-primary)] border border-[var(--color-border-strong)] hover:bg-[var(--color-bg-canvas)] focus-visible:ring-[var(--color-brand-accent)]/25',
  ghost:
    'bg-[var(--color-bg-subtle)] text-[var(--color-ink-secondary)] hover:bg-[#E2E8F0]/70 hover:text-[var(--color-ink-primary)] focus-visible:ring-[var(--color-brand-accent)]/25',
  destructive:
    'bg-[var(--color-status-danger-fg)] text-white hover:bg-[#9F1239] focus-visible:ring-[var(--color-status-danger-fg)]/30 shadow-xs',
  destructiveOutline:
    'bg-[var(--color-status-danger-bg)] text-[var(--color-status-danger-fg)] border border-[var(--color-status-danger-bdr)] hover:bg-[#FFE4E6] focus-visible:ring-[var(--color-status-danger-fg)]/25',
};

const SIZE_CLASSES: Record<ButtonSize, string> = {
  sm: 'h-9 px-3.5 text-xs gap-1.5',
  md: 'h-10.5 px-4.5 text-[13px] gap-2',
  lg: 'h-12 px-5.5 text-sm gap-2',
};

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(
  function Button(
    {
      variant = 'primary',
      size = 'md',
      loading = false,
      fullWidth = false,
      leftIcon,
      rightIcon,
      disabled,
      className,
      children,
      type = 'button',
      ...rest
    },
    ref,
  ) {
    const isDisabled = disabled || loading;

    return (
      <button
        ref={ref}
        type={type}
        disabled={isDisabled}
        className={cn(
          'inline-flex items-center justify-center rounded-xl font-semibold tracking-[-0.01em] transition-all duration-200 ease-out hover:-translate-y-0.5 active:translate-y-0 active:scale-[0.98] select-none',
          'focus-visible:outline-none focus-visible:ring-3',
          'disabled:opacity-55 disabled:cursor-not-allowed cursor-pointer',
          VARIANT_CLASSES[variant],
          SIZE_CLASSES[size],
          fullWidth && 'w-full',
          className,
        )}
        {...rest}
      >
        {loading ? (
          <Loader2 className="h-4 w-4 animate-spin shrink-0" aria-hidden="true" />
        ) : (
          leftIcon && <span className="shrink-0">{leftIcon}</span>
        )}
        <span>{children}</span>
        {!loading && rightIcon && <span className="shrink-0">{rightIcon}</span>}
      </button>
    );
  },
);
