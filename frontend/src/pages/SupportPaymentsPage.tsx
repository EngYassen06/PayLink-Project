import { useEffect, useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';
import {
  ArrowRight,
  Check,
  Clock,
  Copy,
  FileSearch,
  RefreshCw,
  Search,
} from 'lucide-react';
import { toast } from 'sonner';
import type { PaymentStatus } from '@/types/api';
import {
  Button,
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
  ErrorBanner,
  MoneyAmount,
  StatusBadge,
} from '@/components/ui';
import { ApiError, QUERY_KEYS, supportApi } from '@/lib/api';
import { cn } from '@/lib/cn';
import {
  formatDateTime,
  formatDateTimeWithSeconds,
  formatStatusTrigger,
  getPaymentStatusLabel,
} from '@/lib/format';

function getTimelineDotClass(status: PaymentStatus): string {
  switch (status) {
    case 'Completed':
      return 'bg-[var(--color-status-completed-fg)] ring-4 ring-[var(--color-status-completed-bg)]';
    case 'Failed':
    case 'Rejected':
      return 'bg-[var(--color-status-danger-fg)] ring-4 ring-[var(--color-status-danger-bg)]';
    case 'Unknown':
      return 'bg-[var(--color-status-unknown-fg)] ring-4 ring-[var(--color-status-unknown-bg)]';
    case 'Refunded':
      return 'bg-[var(--color-status-refunded-fg)] ring-4 ring-[var(--color-status-refunded-bg)]';
    default:
      return 'bg-[var(--color-brand-accent)] ring-4 ring-[var(--color-brand-accent-subtle)]';
  }
}

export function SupportPaymentsPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const initialRef = searchParams.get('ref')?.trim() ?? '';

  const [referenceInput, setReferenceInput] = useState(initialRef);
  const [activeReference, setActiveReference] = useState(initialRef);
  const [inputError, setInputError] = useState('');
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    const paramRef = searchParams.get('ref')?.trim() ?? '';
    if (paramRef && paramRef !== activeReference) {
      setReferenceInput(paramRef);
      setActiveReference(paramRef);
    }
  }, [searchParams, activeReference]);

  const lookupQuery = useQuery({
    queryKey: QUERY_KEYS.supportPaymentLookup(activeReference),
    queryFn: ({ signal }) => supportApi.lookupPayment(activeReference, signal),
    enabled: activeReference.length > 0,
    retry: (failureCount, err) => {
      if (err instanceof ApiError && err.status === 404) return false;
      return failureCount < 1;
    },
  });

  const handleSearch = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    const trimmed = referenceInput.trim();
    if (!trimmed) {
      setInputError('Please enter a payment reference to look up.');
      return;
    }
    setInputError('');
    setCopied(false);
    setActiveReference(trimmed);
    setSearchParams({ ref: trimmed }, { replace: true });
  };

  const handleCopyRef = async (ref: string) => {
    try {
      await navigator.clipboard.writeText(ref);
      setCopied(true);
      toast.success('Payment reference copied');
      setTimeout(() => setCopied(false), 2000);
    } catch {
      toast.error('Unable to copy reference');
    }
  };

  const isNotFound =
    lookupQuery.isError &&
    lookupQuery.error instanceof ApiError &&
    lookupQuery.error.status === 404;

  const lookupData = lookupQuery.data;

  return (
    <div className="space-y-6">
      {/* Page Header */}
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
          Payment Lookup
        </h1>
        <p className="text-sm text-[var(--color-ink-secondary)]">
          Inspect any transaction by its payment reference and trace every state transition from creation to final settlement.
        </p>
      </div>

      {/* Search Card */}
      <Card>
        <CardContent className="pt-5 pb-5">
          <form onSubmit={handleSearch} noValidate className="space-y-2">
            <label
              htmlFor="support-payment-ref"
              className="text-[13px] font-medium text-[var(--color-ink-primary)]"
            >
              Payment Reference
            </label>
            <div className="flex flex-col gap-3 sm:flex-row sm:items-center">
              <div className="relative flex-1">
                <Search
                  className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-[var(--color-ink-muted)]"
                  aria-hidden="true"
                />
                <input
                  id="support-payment-ref"
                  type="search"
                  placeholder="Enter reference (e.g. PAY-37a2453b-b8a8-4af3-…)"
                  value={referenceInput}
                  onChange={(e) => {
                    setReferenceInput(e.target.value);
                    if (inputError) setInputError('');
                  }}
                  aria-invalid={Boolean(inputError)}
                  className={cn(
                    'h-10 w-full rounded-lg bg-[var(--color-bg-canvas)] pl-10 pr-3 text-sm font-money text-[var(--color-ink-primary)] placeholder:font-sans placeholder:text-[var(--color-ink-muted)] border transition-all focus:bg-[var(--color-bg-surface)] focus:outline-none',
                    inputError
                      ? 'border-[var(--color-status-danger-fg)] focus:ring-3 focus:ring-[var(--color-status-danger-fg)]/15'
                      : 'border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)] focus:border-[var(--color-brand-accent)] focus:ring-3 focus:ring-[var(--color-brand-accent)]/20',
                  )}
                />
              </div>

              <div className="flex items-center gap-2 shrink-0">
                <Button
                  type="submit"
                  variant="secondary"
                  loading={lookupQuery.isFetching}
                  leftIcon={<Search className="h-4 w-4" />}
                  className="flex-1 sm:flex-initial"
                >
                  Look Up Payment
                </Button>
                {activeReference && (
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => void lookupQuery.refetch()}
                    disabled={lookupQuery.isFetching}
                    aria-label="Refresh payment diagnostic"
                    leftIcon={<RefreshCw className="h-4 w-4" />}
                  >
                    Refresh
                  </Button>
                )}
              </div>
            </div>
            {inputError && (
              <p role="alert" className="text-xs text-[var(--color-status-danger-fg)]">
                {inputError}
              </p>
            )}
          </form>
        </CardContent>
      </Card>

      {/* Initial Empty Prompt */}
      {!activeReference && (
        <Card>
          <CardContent className="py-12 text-center space-y-2.5">
            <div className="mx-auto flex h-11 w-11 items-center justify-center rounded-xl bg-[var(--color-brand-accent-subtle)] text-[var(--color-brand-accent)]">
              <FileSearch className="h-5 w-5" aria-hidden="true" />
            </div>
            <h2 className="text-sm font-semibold text-[var(--color-ink-primary)]">
              Ready to inspect a transaction
            </h2>
            <p className="text-xs text-[var(--color-ink-secondary)] max-w-md mx-auto leading-relaxed">
              Paste a customer&apos;s payment reference above to view its amount breakdown, settlement outcome, and complete status transition timeline.
            </p>
          </CardContent>
        </Card>
      )}

      {/* Loading Skeleton */}
      {activeReference && lookupQuery.isLoading && (
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12 animate-pulse">
          <div className="lg:col-span-5 h-72 rounded-xl bg-[var(--color-bg-surface)] border border-[var(--color-border-hairline)]" />
          <div className="lg:col-span-7 h-72 rounded-xl bg-[var(--color-bg-surface)] border border-[var(--color-border-hairline)]" />
        </div>
      )}

      {/* Clean 404 Not Found State */}
      {activeReference && isNotFound && (
        <Card>
          <CardContent className="py-12 text-center space-y-3">
            <div className="mx-auto flex h-11 w-11 items-center justify-center rounded-xl bg-[var(--color-status-unknown-bg)] text-[var(--color-status-unknown-fg)] border border-[var(--color-status-unknown-bdr)]">
              <FileSearch className="h-5 w-5" aria-hidden="true" />
            </div>
            <div className="space-y-1">
              <h2 className="text-sm font-semibold text-[var(--color-ink-primary)]">
                No payment found for this reference
              </h2>
              <p className="text-xs text-[var(--color-ink-secondary)] max-w-md mx-auto leading-relaxed">
                We couldn&apos;t locate a transaction matching{' '}
                <span className="font-money font-medium text-[var(--color-ink-primary)] break-all">
                  {activeReference}
                </span>
                . Double-check the reference characters and try again.
              </p>
            </div>
          </CardContent>
        </Card>
      )}

      {/* Other Error State */}
      {activeReference && lookupQuery.isError && !isNotFound && (
        <ErrorBanner error={lookupQuery.error} />
      )}

      {/* Lookup Results: Payment Summary + Vertical Status History Timeline */}
      {lookupData && (
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12 items-start">
          {/* Left: Payment Summary Card */}
          <Card className="lg:col-span-5">
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <CardTitle>Transaction Summary</CardTitle>
                <StatusBadge status={lookupData.payment.status} detailed />
              </div>
              <CardDescription>
                Recorded on {formatDateTime(lookupData.payment.createdAt)}
              </CardDescription>
            </CardHeader>

            <CardContent className="pt-5 space-y-4">
              {/* Hero Total */}
              <div className="rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-4 space-y-1">
                <p className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                  Total Charged
                </p>
                <MoneyAmount
                  amount={lookupData.payment.totalAmount}
                  currency="EGP"
                  size="hero"
                />
              </div>

              {/* Copyable Reference */}
              <div className="rounded-xl border border-[var(--color-border-hairline)] p-3.5 space-y-1.5">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs text-[var(--color-ink-muted)]">
                    Payment Reference
                  </span>
                  <button
                    type="button"
                    onClick={() => void handleCopyRef(lookupData.payment.paymentReference)}
                    className="inline-flex items-center gap-1 text-xs font-medium text-[var(--color-brand-accent)] hover:text-[var(--color-brand-accent-hover)] cursor-pointer"
                  >
                    {copied ? (
                      <>
                        <Check className="h-3.5 w-3.5" />
                        <span>Copied</span>
                      </>
                    ) : (
                      <>
                        <Copy className="h-3.5 w-3.5" />
                        <span>Copy</span>
                      </>
                    )}
                  </button>
                </div>
                <p className="font-money text-xs font-medium text-[var(--color-ink-primary)] break-all">
                  {lookupData.payment.paymentReference}
                </p>
              </div>

              {/* Breakdown Rows */}
              <div className="rounded-xl border border-[var(--color-border-hairline)] divide-y divide-[var(--color-border-hairline)]">
                <div className="flex items-center justify-between px-4 py-3 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Bill Amount</span>
                  <MoneyAmount amount={lookupData.payment.amount} currency="EGP" />
                </div>
                <div className="flex items-center justify-between px-4 py-3 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Service Fee</span>
                  <MoneyAmount amount={lookupData.payment.fee} currency="EGP" />
                </div>
                <div className="flex items-center justify-between px-4 py-3 text-sm font-semibold">
                  <span className="text-[var(--color-ink-primary)]">Total Amount</span>
                  <MoneyAmount amount={lookupData.payment.totalAmount} currency="EGP" />
                </div>
                {lookupData.payment.message && (
                  <div className="px-4 py-3 space-y-1 text-xs">
                    <span className="text-[var(--color-ink-muted)]">Provider / System Note</span>
                    <p className="text-[var(--color-ink-secondary)] leading-relaxed">
                      {lookupData.payment.message}
                    </p>
                  </div>
                )}
              </div>
            </CardContent>
          </Card>

          {/* Right: Vertical Status History Timeline */}
          <Card className="lg:col-span-7">
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="space-y-0.5">
                  <CardTitle>Status Transition Timeline</CardTitle>
                  <CardDescription>
                    Chronological audit trail of state changes for this payment.
                  </CardDescription>
                </div>
                <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--color-border-hairline)] bg-[var(--color-bg-subtle)] px-2.5 py-0.5 text-xs font-medium text-[var(--color-ink-secondary)]">
                  <Clock className="h-3.5 w-3.5 text-[var(--color-brand-accent)]" aria-hidden="true" />
                  {lookupData.statusHistory.length}{' '}
                  {lookupData.statusHistory.length === 1 ? 'event' : 'events'}
                </span>
              </div>
            </CardHeader>

            <CardContent className="pt-6">
              {lookupData.statusHistory.length === 0 ? (
                <p className="py-6 text-center text-xs text-[var(--color-ink-secondary)]">
                  No status transitions have been recorded for this payment yet.
                </p>
              ) : (
                <ol className="relative space-y-4">
                  {lookupData.statusHistory.map((item, idx) => {
                    const isLast = idx === lookupData.statusHistory.length - 1;
                    return (
                      <li
                        key={`${item.toStatus}-${item.changedAt}-${idx}`}
                        className="relative flex gap-4"
                      >
                        {/* Vertical Rail */}
                        <div className="flex flex-col items-center">
                          <span
                            className={cn(
                              'mt-1.5 h-2.5 w-2.5 shrink-0 rounded-full',
                              getTimelineDotClass(item.toStatus),
                            )}
                            aria-hidden="true"
                          />
                          {!isLast && (
                            <span
                              className="mt-2 w-[2px] flex-1 bg-[var(--color-border-hairline)]"
                              aria-hidden="true"
                            />
                          )}
                        </div>

                        {/* Event Card */}
                        <div className="min-w-0 flex-1 rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-3.5 space-y-2">
                          <div className="flex flex-wrap items-center justify-between gap-2">
                            <div className="flex flex-wrap items-center gap-1.5 text-xs font-medium text-[var(--color-ink-primary)]">
                              <span className="text-[var(--color-ink-muted)]">
                                {item.fromStatus
                                  ? getPaymentStatusLabel(item.fromStatus, true)
                                  : 'Created'}
                              </span>
                              <ArrowRight
                                className="h-3.5 w-3.5 text-[var(--color-ink-muted)] shrink-0"
                                aria-hidden="true"
                              />
                              <StatusBadge status={item.toStatus} detailed />
                            </div>

                            <span className="inline-flex items-center rounded-md border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-2 py-0.5 text-[11px] font-medium text-[var(--color-ink-secondary)]">
                              {formatStatusTrigger(item.trigger)}
                            </span>
                          </div>

                          <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-[var(--color-ink-muted)]">
                            <span>
                              {item.changedBy
                                ? `Updated by ${item.changedBy}`
                                : 'Automated system transition'}
                            </span>
                            <span className="font-money">
                              {formatDateTimeWithSeconds(item.changedAt)}
                            </span>
                          </div>
                        </div>
                      </li>
                    );
                  })}
                </ol>
              )}
            </CardContent>
          </Card>
        </div>
      )}
    </div>
  );
}
