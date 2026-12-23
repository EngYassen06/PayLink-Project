import { AlertCircle, AlertTriangle, ShieldAlert } from 'lucide-react';
import { cn } from '@/lib/cn';
import { describeApiError, type FriendlyErrorDisplay } from '@/lib/format';

export interface ErrorBannerProps {
  error?: unknown;
  title?: string;
  description?: string;
  tag?: string;
  tone?: 'danger' | 'warning';
  className?: string;
}

export function ErrorBanner({
  error,
  title,
  description,
  tag,
  tone,
  className,
}: ErrorBannerProps) {
  const derived: FriendlyErrorDisplay | null = error ? describeApiError(error) : null;
  const finalTitle = title ?? derived?.title;
  const finalDescription = description ?? derived?.description;
  const finalTag = tag ?? derived?.tag;
  const finalTone = tone ?? derived?.tone ?? 'danger';

  if (!finalTitle && !finalDescription) return null;

  const isWarning = finalTone === 'warning';
  const Icon = isWarning
    ? AlertTriangle
    : finalTag
      ? ShieldAlert
      : AlertCircle;

  return (
    <div
      role="alert"
      className={cn(
        'flex items-start gap-3 rounded-lg border px-4 py-3 text-left',
        isWarning
          ? 'bg-[var(--color-status-unknown-bg)] border-[var(--color-status-unknown-bdr)]'
          : 'bg-[var(--color-status-danger-bg)] border-[var(--color-status-danger-bdr)]',
        className,
      )}
    >
      <Icon
        className={cn(
          'mt-0.5 h-4 w-4 shrink-0',
          isWarning
            ? 'text-[var(--color-status-unknown-fg)]'
            : 'text-[var(--color-status-danger-fg)]',
        )}
        aria-hidden="true"
      />
      <div className="min-w-0 flex-1 space-y-1">
        <div className="flex flex-wrap items-center gap-2">
          {finalTag && (
            <span
              className={cn(
                'inline-flex items-center rounded border bg-white px-1.5 py-0.5 text-[11px] font-medium leading-none',
                isWarning
                  ? 'border-[var(--color-status-unknown-bdr)] text-[var(--color-status-unknown-fg)]'
                  : 'border-[var(--color-status-danger-bdr)] text-[var(--color-status-danger-fg)]',
              )}
            >
              {finalTag}
            </span>
          )}
          {finalTitle && (
            <p
              className={cn(
                'text-[13px] font-semibold leading-5',
                isWarning
                  ? 'text-[var(--color-status-unknown-fg)]'
                  : 'text-[var(--color-status-danger-fg)]',
              )}
            >
              {finalTitle}
            </p>
          )}
        </div>
        {finalDescription && (
          <p className="text-xs leading-relaxed text-[var(--color-ink-secondary)]">
            {finalDescription}
          </p>
        )}
      </div>
    </div>
  );
}
