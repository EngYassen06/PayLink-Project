import { useEffect, useMemo, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Check,
  ChevronRight,
  Copy,
  Plus,
  RefreshCw,
  Search,
  X,
} from 'lucide-react';
import { toast } from 'sonner';
import type { PaymentResponse, PaymentStatus } from '@/types/api';
import {
  Button,
  Card,
  CardDescription,
  CardHeader,
  CardTitle,
  ErrorBanner,
  MoneyAmount,
  StatusBadge,
} from '@/components/ui';
import { paymentApi, QUERY_KEYS } from '@/lib/api';
import { cn } from '@/lib/cn';
import {
  formatDateTime,
  formatMoneyNumber,
  getPaymentStatusLabel,
  isTerminalPaymentStatus,
} from '@/lib/format';

const STATUS_FILTERS: Array<'ALL' | PaymentStatus> = [
  'ALL',
  'Completed',
  'SentToBiller',
  'FundsHeld',
  'Initiated',
  'Unknown',
  'Refunded',
  'Failed',
  'Rejected',
];

export function PaymentsHistoryPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const [searchTerm, setSearchTerm] = useState('');
  const [statusFilter, setStatusFilter] = useState<'ALL' | PaymentStatus>('ALL');
  const [selectedRef, setSelectedRef] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  const paymentsQuery = useQuery({
    queryKey: QUERY_KEYS.payments,
    queryFn: ({ signal }) => paymentApi.getPayments(signal),
  });

  const filteredPayments = useMemo(() => {
    const list = paymentsQuery.data ?? [];
    const normalizedSearch = searchTerm.trim().toLowerCase();

    return list.filter((p) => {
      if (statusFilter !== 'ALL' && p.status !== statusFilter) {
        return false;
      }
      if (
        normalizedSearch &&
        !p.paymentReference.toLowerCase().includes(normalizedSearch)
      ) {
        return false;
      }
      return true;
    });
  }, [paymentsQuery.data, searchTerm, statusFilter]);

  const selectedFromList: PaymentResponse | undefined = useMemo(
    () => (paymentsQuery.data ?? []).find((p) => p.paymentReference === selectedRef),
    [paymentsQuery.data, selectedRef],
  );

  const detailQuery = useQuery({
    queryKey: QUERY_KEYS.paymentDetail(selectedRef ?? ''),
    queryFn: ({ signal }) => paymentApi.getPaymentByReference(selectedRef!, signal),
    enabled: selectedRef !== null,
    initialData: selectedFromList,
  });

  useEffect(() => {
    if (!selectedRef) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setSelectedRef(null);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [selectedRef]);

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

  const handleRefreshDetail = async () => {
    const res = await detailQuery.refetch();
    if (res.data) {
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.payments });
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.wallet });
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.ledger });
    }
  };

  const detailPayment = detailQuery.data ?? selectedFromList ?? null;

  return (
    <div className="space-y-6">
      {/* Page Header */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1 min-w-0">
          <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
            Payments
          </h1>
          <p className="text-sm text-[var(--color-ink-secondary)]">
            Search your bill payment receipts, filter by settlement status, and inspect full fee breakdowns.
          </p>
        </div>

        <Button
          variant="primary"
          onClick={() => navigate('/pay')}
          leftIcon={<Plus className="h-4 w-4" />}
          className="self-start sm:self-auto shrink-0"
        >
          New Bill Payment
        </Button>
      </div>

      {/* Filterable Payments Card */}
      <Card>
        <CardHeader className="border-b border-[var(--color-border-hairline)] space-y-4 pb-4">
          <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            <div className="space-y-0.5">
              <CardTitle>Payment History</CardTitle>
              <CardDescription>
                Select any row to open its full transaction receipt.
              </CardDescription>
            </div>

            {/* Search Reference Input */}
            <div className="relative w-full sm:w-72">
              <Search
                className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[var(--color-ink-muted)]"
                aria-hidden="true"
              />
              <input
                type="search"
                aria-label="Search by payment reference"
                placeholder="Search reference (e.g. PAY-…)"
                value={searchTerm}
                onChange={(e) => setSearchTerm(e.target.value)}
                className="h-9 w-full rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] pl-9 pr-3 text-xs font-money text-[var(--color-ink-primary)] placeholder:font-sans placeholder:text-[var(--color-ink-muted)] focus:border-[var(--color-brand-accent)] focus:bg-[var(--color-bg-surface)] focus:outline-none focus:ring-3 focus:ring-[var(--color-brand-accent)]/20"
              />
            </div>
          </div>

          {/* All 8 Exact PaymentStatus Filter Pills */}
          <div className="flex items-center gap-1.5 overflow-x-auto pb-1">
            {STATUS_FILTERS.map((st) => {
              const isSelected = statusFilter === st;
              const label = st === 'ALL' ? 'All Statuses' : getPaymentStatusLabel(st);
              return (
                <button
                  key={st}
                  type="button"
                  onClick={() => setStatusFilter(st)}
                  className={cn(
                    'shrink-0 rounded-full border px-3 py-1 text-xs font-medium transition-colors cursor-pointer',
                    isSelected
                      ? 'bg-[var(--color-bg-sidebar-active)] border-[var(--color-brand-accent)] text-[var(--color-brand-accent)]'
                      : 'bg-[var(--color-bg-surface)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)] hover:border-[var(--color-border-strong)] hover:text-[var(--color-ink-primary)]',
                  )}
                >
                  {label}
                </button>
              );
            })}
          </div>
        </CardHeader>

        {paymentsQuery.isLoading ? (
          <div className="p-6 space-y-3 animate-pulse">
            {[1, 2, 3, 4, 5].map((i) => (
              <div key={i} className="h-12 w-full rounded-lg bg-[var(--color-bg-subtle)]" />
            ))}
          </div>
        ) : paymentsQuery.isError ? (
          <div className="p-6 space-y-3">
            <ErrorBanner error={paymentsQuery.error} />
            <Button
              variant="outline"
              size="sm"
              onClick={() => void paymentsQuery.refetch()}
              leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
            >
              Retry loading payments
            </Button>
          </div>
        ) : filteredPayments.length === 0 ? (
          <div className="px-6 py-12 text-center space-y-3">
            <div className="space-y-1">
              <p className="text-sm font-medium text-[var(--color-ink-primary)]">
                {(paymentsQuery.data?.length ?? 0) === 0
                  ? 'No bill payments yet'
                  : 'No matching payments found'}
              </p>
              <p className="text-xs text-[var(--color-ink-secondary)] max-w-md mx-auto">
                {(paymentsQuery.data?.length ?? 0) === 0
                  ? 'Once you pay your first utility bill or mobile top-up, your receipts will appear here.'
                  : 'Try clearing your reference search or switching to "All Statuses".'}
              </p>
            </div>
            {(paymentsQuery.data?.length ?? 0) === 0 ? (
              <Button variant="secondary" size="sm" onClick={() => navigate('/pay')}>
                Pay Your First Bill
              </Button>
            ) : (
              <Button
                variant="outline"
                size="sm"
                onClick={() => {
                  setSearchTerm('');
                  setStatusFilter('ALL');
                }}
              >
                Reset Filters
              </Button>
            )}
          </div>
        ) : (
          <>
            {/* Desktop Table */}
            <div className="hidden md:block overflow-x-auto">
              <table className="w-full border-collapse text-left">
                <thead>
                  <tr className="border-b border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)]">
                    <th className="py-2.5 pl-6 pr-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Payment Reference
                    </th>
                    <th className="py-2.5 px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Status
                    </th>
                    <th className="py-2.5 px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Date &amp; Time
                    </th>
                    <th className="py-2.5 px-3 text-right text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Bill + Fee
                    </th>
                    <th className="py-2.5 px-3 text-right text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Total
                    </th>
                    <th className="py-2.5 pl-2 pr-6 w-10" aria-label="Details" />
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--color-border-hairline)]">
                  {filteredPayments.map((payment) => {
                    const isSelected = payment.paymentReference === selectedRef;
                    return (
                      <tr
                        key={payment.paymentReference}
                        onClick={() => {
                          setSelectedRef(payment.paymentReference);
                          setCopied(false);
                        }}
                        className={cn(
                          'cursor-pointer transition-colors',
                          isSelected
                            ? 'bg-[var(--color-brand-accent-subtle)]'
                            : 'hover:bg-[var(--color-bg-canvas)]/80',
                        )}
                      >
                        <td
                          className={cn(
                            'py-3.5 pl-6 pr-3 text-xs font-money font-medium',
                            isSelected
                              ? 'text-[var(--color-brand-accent)]'
                              : 'text-[var(--color-ink-primary)]',
                          )}
                        >
                          {payment.paymentReference}
                        </td>
                        <td className="py-3.5 px-3">
                          <StatusBadge status={payment.status} />
                        </td>
                        <td className="py-3.5 px-3 text-xs text-[var(--color-ink-muted)]">
                          {formatDateTime(payment.createdAt)}
                        </td>
                        <td className="py-3.5 px-3 text-right text-xs font-money text-[var(--color-ink-secondary)]">
                          {formatMoneyNumber(payment.amount)} + {formatMoneyNumber(payment.fee)}
                        </td>
                        <td className="py-3.5 px-3 text-right">
                          <MoneyAmount amount={payment.totalAmount} currency="EGP" />
                        </td>
                        <td className="py-3.5 pl-2 pr-6 text-right">
                          <ChevronRight
                            className="h-4 w-4 inline-block text-[var(--color-ink-muted)]"
                            aria-hidden="true"
                          />
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>

            {/* Mobile Stacked Cards (Zero clipping at 390px) */}
            <div className="md:hidden divide-y divide-[var(--color-border-hairline)]">
              {filteredPayments.map((payment) => {
                const isSelected = payment.paymentReference === selectedRef;
                return (
                  <button
                    key={payment.paymentReference}
                    type="button"
                    onClick={() => {
                      setSelectedRef(payment.paymentReference);
                      setCopied(false);
                    }}
                    className={cn(
                      'w-full p-4 text-left space-y-2.5 transition-colors cursor-pointer',
                      isSelected
                        ? 'bg-[var(--color-brand-accent-subtle)]'
                        : 'hover:bg-[var(--color-bg-canvas)]',
                    )}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <StatusBadge status={payment.status} />
                      <MoneyAmount amount={payment.totalAmount} currency="EGP" size="md" />
                    </div>

                    <p className="font-money text-xs font-medium text-[var(--color-ink-primary)] break-all">
                      {payment.paymentReference}
                    </p>

                    <div className="flex flex-wrap items-center justify-between gap-2 text-[11px] text-[var(--color-ink-muted)]">
                      <span>{formatDateTime(payment.createdAt)}</span>
                      <span className="font-money">
                        Bill {formatMoneyNumber(payment.amount)} + Fee {formatMoneyNumber(payment.fee)}
                      </span>
                    </div>
                  </button>
                );
              })}
            </div>
          </>
        )}
      </Card>

      {/* Slide-Over Payment Detail Drawer */}
      {selectedRef !== null && (
        <div
          className="fixed inset-0 z-50 flex justify-end"
          role="dialog"
          aria-modal="true"
          aria-labelledby="payment-drawer-title"
        >
          <div
            className="fixed inset-0 bg-[#0F172A]/40 backdrop-blur-[1px]"
            onClick={() => setSelectedRef(null)}
          />

          <aside className="relative z-10 flex h-full w-full max-w-md flex-col justify-between bg-[var(--color-bg-surface)] border-l border-[var(--color-border-hairline)] shadow-[var(--shadow-float)] overflow-y-auto">
            <div className="p-6 space-y-6">
              {/* Drawer Header */}
              <div className="flex items-start justify-between gap-3 border-b border-[var(--color-border-hairline)] pb-4">
                <div className="space-y-1">
                  <h2
                    id="payment-drawer-title"
                    className="text-base font-semibold text-[var(--color-ink-primary)]"
                  >
                    Payment Receipt Details
                  </h2>
                  <p className="text-xs text-[var(--color-ink-secondary)]">
                    Complete breakdown and settlement status.
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setSelectedRef(null)}
                  aria-label="Close details drawer"
                  className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] cursor-pointer"
                >
                  <X className="h-4 w-4" aria-hidden="true" />
                </button>
              </div>

              {detailQuery.isLoading && !detailPayment ? (
                <div className="space-y-4 animate-pulse">
                  <div className="h-24 rounded-xl bg-[var(--color-bg-subtle)]" />
                  <div className="h-40 rounded-xl bg-[var(--color-bg-subtle)]" />
                </div>
              ) : detailQuery.isError && !detailPayment ? (
                <ErrorBanner error={detailQuery.error} />
              ) : detailPayment ? (
                <>
                  {/* Hero Total Box */}
                  <div className="rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-4 space-y-3">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                        Total Charged
                      </span>
                      <StatusBadge status={detailPayment.status} />
                    </div>
                    <MoneyAmount
                      amount={detailPayment.totalAmount}
                      currency="EGP"
                      size="hero"
                    />
                  </div>

                  {/* Copyable Payment Reference */}
                  <div className="rounded-xl border border-[var(--color-border-hairline)] p-3.5 space-y-2">
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-xs text-[var(--color-ink-muted)]">
                        Payment Reference
                      </span>
                      <button
                        type="button"
                        onClick={() => void handleCopyRef(detailPayment.paymentReference)}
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
                      {detailPayment.paymentReference}
                    </p>
                  </div>

                  {/* Itemized Breakdown */}
                  <div className="rounded-xl border border-[var(--color-border-hairline)] divide-y divide-[var(--color-border-hairline)]">
                    <div className="flex items-center justify-between px-4 py-3 text-sm">
                      <span className="text-[var(--color-ink-secondary)]">Bill Amount</span>
                      <MoneyAmount amount={detailPayment.amount} currency="EGP" />
                    </div>
                    <div className="flex items-center justify-between px-4 py-3 text-sm">
                      <span className="text-[var(--color-ink-secondary)]">Service Fee</span>
                      <MoneyAmount amount={detailPayment.fee} currency="EGP" />
                    </div>
                    <div className="flex items-center justify-between px-4 py-3 text-sm font-semibold">
                      <span className="text-[var(--color-ink-primary)]">Total Amount</span>
                      <MoneyAmount amount={detailPayment.totalAmount} currency="EGP" />
                    </div>
                    <div className="flex flex-wrap items-center justify-between gap-2 px-4 py-3 text-xs">
                      <span className="text-[var(--color-ink-muted)]">Date &amp; Time</span>
                      <span className="text-[var(--color-ink-primary)]">
                        {formatDateTime(detailPayment.createdAt)}
                      </span>
                    </div>
                    {detailPayment.message && (
                      <div className="px-4 py-3 space-y-1 text-xs">
                        <span className="text-[var(--color-ink-muted)]">Status Note</span>
                        <p className="text-[var(--color-ink-secondary)] leading-relaxed">
                          {detailPayment.message}
                        </p>
                      </div>
                    )}
                  </div>

                  {!isTerminalPaymentStatus(detailPayment.status) && (
                    <Button
                      variant="secondary"
                      fullWidth
                      onClick={() => void handleRefreshDetail()}
                      loading={detailQuery.isFetching}
                      leftIcon={<RefreshCw className="h-4 w-4" />}
                    >
                      Refresh Live Status
                    </Button>
                  )}
                </>
              ) : null}
            </div>

            <div className="border-t border-[var(--color-border-hairline)] p-4 bg-[var(--color-bg-canvas)]">
              <Button
                variant="outline"
                fullWidth
                onClick={() => setSelectedRef(null)}
              >
                Close
              </Button>
            </div>
          </aside>
        </div>
      )}
    </div>
  );
}
