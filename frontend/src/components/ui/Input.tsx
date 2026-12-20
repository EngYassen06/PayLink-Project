import { forwardRef, useId, type InputHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  label?: string;
  helperText?: string;
  error?: string;
  currencyPrefix?: string;
  monospace?: boolean;
}

export const Input = forwardRef<HTMLInputElement, InputProps>(
  function Input(
    {
      label,
      helperText,
      error,
      currencyPrefix,
      monospace = false,
      id,
      className,
      ...rest
    },
    ref,
  ) {
    const generatedId = useId();
    const inputId = id ?? generatedId;
    const messageId = `${inputId}-msg`;
    const hasError = Boolean(error);

    return (
      <div className="flex flex-col gap-1.5 w-full">
        {label && (
          <label
            htmlFor={inputId}
            className="text-[13px] font-medium text-[var(--color-ink-primary)] leading-5"
          >
            {label}
          </label>
        )}

        <div className="relative flex items-center">
          {currencyPrefix && (
            <span
              className="pointer-events-none absolute left-3 text-xs font-medium font-money text-[var(--color-ink-muted)] select-none"
              aria-hidden="true"
            >
              {currencyPrefix}
            </span>
          )}
          <input
            ref={ref}
            id={inputId}
            aria-invalid={hasError}
            aria-describedby={error || helperText ? messageId : undefined}
            className={cn(
              'h-11 w-full rounded-xl bg-[var(--color-bg-surface)] px-3.5 text-sm text-[var(--color-ink-primary)] shadow-[0_1px_2px_rgb(20_36_58/3%)]',
              'placeholder:text-[var(--color-ink-muted)] transition-all duration-150',
              'border focus:outline-none',
              hasError
                ? 'border-[var(--color-status-danger-fg)] focus:border-[var(--color-status-danger-fg)] focus:ring-3 focus:ring-[var(--color-status-danger-fg)]/15'
                : 'border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)] focus:border-[var(--color-brand-accent)] focus:ring-3 focus:ring-[var(--color-brand-accent)]/20',
              'disabled:bg-[var(--color-bg-canvas)] disabled:text-[var(--color-ink-muted)] disabled:cursor-not-allowed',
              currencyPrefix && 'pl-12 text-right font-money',
              monospace && !currencyPrefix && 'font-money',
              className,
            )}
            {...rest}
          />
        </div>

        {error ? (
          <p
            id={messageId}
            role="alert"
            className="text-xs text-[var(--color-status-danger-fg)] leading-4"
          >
            {error}
          </p>
        ) : helperText ? (
          <p
            id={messageId}
            className="text-xs text-[var(--color-ink-muted)] leading-4"
          >
            {helperText}
          </p>
        ) : null}
      </div>
    );
  },
);
