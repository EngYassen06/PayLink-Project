import { useMemo, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowRight, CreditCard, Info, Plus, RefreshCw, Wallet, X } from 'lucide-react';
import { toast } from 'sonner';
import type { LedgerEntryResponse, LedgerEntryType } from '@/types/api';
import {
  Button,
  Card,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
  ErrorBanner,
  Input,
  MoneyAmount,
  StatusBadge,
} from '@/components/ui';
import { ApiError, QUERY_KEYS, walletApi } from '@/lib/api';
import { cn } from '@/lib/cn';
import { formatDateTime, formatMoneyNumber, getLedgerEntryLabel } from '@/lib/format';

const TOPUP_PRESETS = [100, 250, 500, 1000] as const;

const LEDGER_FILTERS: Array<{ value: 'ALL' | LedgerEntryType; label: string }> = [
  { value: 'ALL', label: 'All Activity' },
  { value: 'TOPUP', label: 'Wallet Top-Up' },
  { value: 'HOLD', label: 'Funds Hold' },
  { value: 'HOLD_RELEASE', label: 'Hold Released' },
  { value: 'CHARGE', label: 'Bill Payment' },
  { value: 'FEE_INCOME', label: 'Service Fee' },
  { value: 'COMMISSION', label: 'Agent Commission' },
];

function getLedgerBadgeClass(type: LedgerEntryType): string {
  switch (type) {
    case 'TOPUP':
    case 'COMMISSION':
      return 'bg-[var(--color-status-completed-bg)] text-[var(--color-status-completed-fg)] border-[var(--color-status-completed-bdr)]';
    case 'HOLD':
      return 'bg-[var(--color-status-held-bg)] text-[var(--color-status-held-fg)] border-[var(--color-status-held-bdr)]';
    case 'HOLD_RELEASE':
      return 'bg-[var(--color-status-refunded-bg)] text-[var(--color-status-refunded-fg)] border-[var(--color-status-refunded-bdr)]';
    case 'CHARGE':
      return 'bg-[var(--color-bg-subtle)] text-[var(--color-ink-primary)] border-[var(--color-border-hairline)]';
    case 'FEE_INCOME':
      return 'bg-[var(--color-bg-subtle)] text-[var(--color-ink-secondary)] border-[var(--color-border-hairline)]';
  }
}

function formatLedgerReference(entry: LedgerEntryResponse): string {
  if (entry.paymentId !== null) return `Payment #${entry.paymentId}`;
  if (entry.topUpId !== null) return `Top-Up #${entry.topUpId}`;
  return '—';
}

interface TopUpFormProps {
  currency: string;
  onSuccess?: () => void;
  compact?: boolean;
}

function TopUpForm({ currency, onSuccess, compact = false }: TopUpFormProps) {
  const queryClient = useQueryClient();
  const [amountInput, setAmountInput] = useState('500.00');
  const [fieldError, setFieldError] = useState('');
  const [submitError, setSubmitError] = useState<unknown>(null);

  const mutation = useMutation({
    mutationFn: (amount: number) => walletApi.topUpMyWallet(amount),
    onSuccess: (updatedWallet, creditedAmount) => {
      queryClient.setQueryData(QUERY_KEYS.wallet, updatedWallet);
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.wallet });
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.ledger });
      toast.success(`Added ${currency} ${formatMoneyNumber(creditedAmount)} to your wallet`);
      setSubmitError(null);
      setFieldError('');
      onSuccess?.();
    },
    onError: (err) => {
      if (err instanceof ApiError && err.validationErrors?.amount) {
        setFieldError(err.validationErrors.amount);
      } else {
        setSubmitError(err);
      }
    },
  });

  const parsedAmount = Number(amountInput);
  const activePreset = Number.isFinite(parsedAmount)
    ? TOPUP_PRESETS.find((p) => Math.abs(p - parsedAmount) < 0.001)
    : undefined;

  const handleSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setSubmitError(null);

    const trimmed = amountInput.trim();
    if (!trimmed) {
      setFieldError('Please enter an amount to add.');
      return;
    }
    const value = Number(trimmed);
    if (!Number.isFinite(value) || value < 1) {
      setFieldError('Minimum top-up amount is EGP 1.00.');
      return;
    }
    const rounded = Math.round(value * 100) / 100;
    setFieldError('');
    mutation.mutate(rounded);
  };

  return (
    <form onSubmit={handleSubmit} noValidate className="space-y-3.5">
      {submitError !== null && <ErrorBanner error={submitError} />}

      <div className="grid grid-cols-4 gap-2">
        {TOPUP_PRESETS.map((preset) => {
          const isSelected = activePreset === preset;
          return (
            <button
              key={preset}
              type="button"
              onClick={() => {
                setAmountInput(preset.toFixed(2));
                setFieldError('');
                setSubmitError(null);
              }}
              className={cn(
                'rounded-lg border py-1.5 px-2 text-xs font-medium font-money transition-colors cursor-pointer',
                isSelected
                  ? 'bg-[var(--color-brand-accent-subtle)] border-[var(--color-brand-accent)] text-[var(--color-brand-accent)]'
                  : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)] hover:border-[var(--color-border-strong)] hover:text-[var(--color-ink-primary)]',
              )}
            >
              +{preset.toLocaleString('en-US')}
            </button>
          );
        })}
      </div>

      <Input
        label={compact ? undefined : 'Top-up amount'}
        aria-label="Top-up amount"
        currencyPrefix={currency}
        type="number"
        inputMode="decimal"
        min="1"
        step="0.01"
        placeholder="500.00"
        value={amountInput}
        onChange={(e) => {
          setAmountInput(e.target.value);
          if (fieldError) setFieldError('');
        }}
        error={fieldError}
        helperText={compact ? undefined : 'Minimum deposit EGP 1.00 via simulated card.'}
      />

      <Button
        type="submit"
        variant="primary"
        fullWidth
        loading={mutation.isPending}
        leftIcon={<Plus className="h-4 w-4" />}
      >
        {Number.isFinite(parsedAmount) && parsedAmount >= 1
          ? `Add ${currency} ${formatMoneyNumber(parsedAmount)}`
          : 'Top Up Wallet'}
      </Button>
    </form>
  );
}

export function DashboardPage() {
  const navigate = useNavigate();
  const [selectedFilter, setSelectedFilter] = useState<'ALL' | LedgerEntryType>('ALL');
  const [isModalOpen, setIsModalOpen] = useState(false);

  const walletQuery = useQuery({
    queryKey: QUERY_KEYS.wallet,
    queryFn: ({ signal }) => walletApi.getMyWallet(signal),
  });

  const ledgerQuery = useQuery({
    queryKey: QUERY_KEYS.ledger,
    queryFn: ({ signal }) => walletApi.getMyLedger(signal),
  });

  const currency = walletQuery.data?.currency || 'EGP';

  const filteredEntries = useMemo(() => {
    const list = ledgerQuery.data ?? [];
    if (selectedFilter === 'ALL') return list;
    return list.filter((entry) => entry.entryType === selectedFilter);
  }, [ledgerQuery.data, selectedFilter]);

  const handleRefreshAll = () => {
    void walletQuery.refetch();
    void ledgerQuery.refetch();
  };

  return (
    <div className="space-y-6">
      {/* Page Header */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1 min-w-0">
          <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
            Wallet &amp; Ledger
          </h1>
          <p className="text-sm text-[var(--color-ink-secondary)]">
            Manage your spendable balance, monitor held in-flight funds, and inspect every ledger movement.
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2.5 shrink-0">
          <Button
            variant="outline"
            onClick={() => navigate('/pay')}
            rightIcon={<ArrowRight className="h-4 w-4" />}
          >
            Pay a Bill
          </Button>
          <Button
            variant="primary"
            onClick={() => setIsModalOpen(true)}
            leftIcon={<Plus className="h-4 w-4" />}
          >
            Top Up Wallet
          </Button>
        </div>
      </div>

      {/* Wallet Error State */}
      {walletQuery.isError && (
        <div className="space-y-3">
          <ErrorBanner error={walletQuery.error} />
          <Button
            variant="outline"
            size="sm"
            onClick={() => void walletQuery.refetch()}
            leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
          >
            Retry loading wallet
          </Button>
        </div>
      )}

      {/* Top Row: Dual Balance KPI Cards + Inline Quick Top-Up Card */}
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-3">
        {/* Card 1: Available Balance */}
        <Card className="flex flex-col justify-between p-5 sm:p-6">
          {walletQuery.isLoading ? (
            <div className="space-y-4 animate-pulse">
              <div className="h-4 w-32 rounded bg-[var(--color-bg-subtle)]" />
              <div className="h-9 w-48 rounded bg-[var(--color-bg-subtle)]" />
              <div className="h-8 w-full rounded bg-[var(--color-bg-subtle)]" />
            </div>
          ) : (
            <>
              <div className="space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-secondary)]">
                    Available Balance
                  </span>
                  <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--color-border-hairline)] bg-[var(--color-bg-subtle)] px-2.5 py-0.5 text-[11px] font-medium text-[var(--color-ink-secondary)]">
                    <Wallet className="h-3 w-3 text-[var(--color-brand-accent)]" aria-hidden="true" />
                    Spendable
                  </span>
                </div>

                <div className="pt-1 overflow-x-auto">
                  <MoneyAmount
                    amount={walletQuery.data?.availableBalance ?? 0}
                    currency={currency}
                    size="hero"
                  />
                </div>
              </div>

              <p className="mt-5 text-xs leading-relaxed text-[var(--color-ink-secondary)]">
                Ready for immediate bill inquiries, utility settlements, and mobile recharges.
              </p>
            </>
          )}
        </Card>

        {/* Card 2: Held Balance (In-Flight) */}
        <Card className="flex flex-col justify-between p-5 sm:p-6">
          {walletQuery.isLoading ? (
            <div className="space-y-4 animate-pulse">
              <div className="h-4 w-36 rounded bg-[var(--color-bg-subtle)]" />
              <div className="h-9 w-36 rounded bg-[var(--color-bg-subtle)]" />
              <div className="h-8 w-full rounded bg-[var(--color-bg-subtle)]" />
            </div>
          ) : (
            <>
              <div className="space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span className="text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-secondary)]">
                    Held Balance (In-Flight)
                  </span>
                  {(walletQuery.data?.heldBalance ?? 0) > 0 ? (
                    <StatusBadge status="FundsHeld" />
                  ) : (
                    <span className="inline-flex items-center rounded-full border border-[var(--color-border-hairline)] bg-[var(--color-bg-subtle)] px-2.5 py-0.5 text-[11px] font-medium text-[var(--color-ink-muted)]">
                      No active holds
                    </span>
                  )}
                </div>

                <div className="pt-1 overflow-x-auto">
                  <MoneyAmount
                    amount={walletQuery.data?.heldBalance ?? 0}
                    currency={currency}
                    size="hero"
                    tone={(walletQuery.data?.heldBalance ?? 0) > 0 ? 'held' : 'default'}
                  />
                </div>
              </div>

              <div className="mt-5 flex items-start gap-2 text-xs leading-relaxed text-[var(--color-ink-secondary)]">
                <Info className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--color-ink-muted)]" aria-hidden="true" />
                <p>
                  Temporarily reserved while asynchronous billers confirm your payment. Automatically settled or released back if a biller declines.
                </p>
              </div>
            </>
          )}
        </Card>

        {/* Card 3: Quick Top-Up Card */}
        <Card className="p-5 sm:p-6 border-[var(--color-brand-accent-border)]">
          <div className="space-y-3.5">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <h2 className="text-[15px] font-semibold text-[var(--color-ink-primary)]">
                Quick Top-Up
              </h2>
              <span className="inline-flex items-center gap-1 rounded-md border border-[var(--color-brand-accent-border)] bg-[var(--color-brand-accent-subtle)] px-2 py-0.5 text-[11px] font-medium text-[var(--color-brand-accent)]">
                <CreditCard className="h-3 w-3" aria-hidden="true" />
                Simulated Card
              </span>
            </div>

            <TopUpForm currency={currency} compact />
          </div>
        </Card>
      </div>

      {/* Double-Entry Wallet Ledger */}
      <Card>
        <CardHeader className="border-b border-[var(--color-border-hairline)] pb-4">
          <div className="flex flex-col gap-3 lg:flex-row lg:items-center lg:justify-between">
            <div className="space-y-1">
              <CardTitle>Wallet Activity Ledger</CardTitle>
              <CardDescription>
                Every credit, temporary hold, release, and bill payment recorded with exact balance changes.
              </CardDescription>
            </div>

            <div className="flex items-center gap-2 overflow-x-auto pb-1 lg:pb-0">
              {LEDGER_FILTERS.map((filter) => {
                const isActive = selectedFilter === filter.value;
                return (
                  <button
                    key={filter.value}
                    type="button"
                    onClick={() => setSelectedFilter(filter.value)}
                    className={cn(
                      'shrink-0 rounded-full border px-3 py-1 text-xs font-medium transition-colors cursor-pointer',
                      isActive
                        ? 'bg-[var(--color-bg-sidebar-active)] border-[var(--color-brand-accent)] text-[var(--color-brand-accent)]'
                        : 'bg-[var(--color-bg-surface)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)] hover:border-[var(--color-border-strong)] hover:text-[var(--color-ink-primary)]',
                    )}
                  >
                    {filter.label}
                  </button>
                );
              })}
            </div>
          </div>
        </CardHeader>

        {ledgerQuery.isLoading ? (
          <div className="p-6 space-y-3 animate-pulse">
            {[1, 2, 3, 4].map((row) => (
              <div key={row} className="h-11 w-full rounded-lg bg-[var(--color-bg-subtle)]" />
            ))}
          </div>
        ) : ledgerQuery.isError ? (
          <div className="p-6 space-y-3">
            <ErrorBanner error={ledgerQuery.error} />
            <Button
              variant="outline"
              size="sm"
              onClick={handleRefreshAll}
              leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
            >
              Retry loading ledger
            </Button>
          </div>
        ) : filteredEntries.length === 0 ? (
          <div className="px-6 py-12 text-center space-y-2">
            <p className="text-sm font-medium text-[var(--color-ink-primary)]">
              {selectedFilter === 'ALL'
                ? 'No ledger entries yet'
                : `No "${getLedgerEntryLabel(selectedFilter)}" entries found`}
            </p>
            <p className="text-xs text-[var(--color-ink-secondary)] max-w-md mx-auto">
              {selectedFilter === 'ALL'
                ? 'Top up your wallet above to record your first balance movement.'
                : 'Try selecting a different activity filter to view other wallet movements.'}
            </p>
          </div>
        ) : (
          <>
            {/* Desktop Table */}
            <div className="hidden md:block overflow-x-auto">
              <table className="w-full border-collapse text-left">
                <thead>
                  <tr className="border-b border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)]">
                    <th className="py-2.5 pl-6 pr-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Entry
                    </th>
                    <th className="py-2.5 px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Type
                    </th>
                    <th className="py-2.5 px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Linked Activity
                    </th>
                    <th className="py-2.5 px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Date &amp; Time
                    </th>
                    <th className="py-2.5 px-3 text-right text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Available Change
                    </th>
                    <th className="py-2.5 pl-3 pr-6 text-right text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                      Held Change
                    </th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--color-border-hairline)]">
                  {filteredEntries.map((entry) => {
                    const availTone =
                      entry.availableDelta > 0
                        ? entry.entryType === 'TOPUP' || entry.entryType === 'COMMISSION'
                          ? 'credit'
                          : 'default'
                        : entry.availableDelta === 0
                          ? 'muted'
                          : 'default';

                    const heldTone =
                      entry.heldDelta > 0
                        ? 'held'
                        : entry.heldDelta === 0
                          ? 'muted'
                          : 'default';

                    return (
                      <tr
                        key={entry.entryId}
                        className="hover:bg-[var(--color-bg-canvas)]/60 transition-colors"
                      >
                        <td className="py-3.5 pl-6 pr-3 text-xs font-money text-[var(--color-ink-secondary)]">
                          #{entry.entryId}
                        </td>
                        <td className="py-3.5 px-3">
                          <span
                            className={cn(
                              'inline-flex items-center rounded-md border px-2 py-0.5 text-xs font-medium',
                              getLedgerBadgeClass(entry.entryType),
                            )}
                          >
                            {getLedgerEntryLabel(entry.entryType)}
                          </span>
                        </td>
                        <td className="py-3.5 px-3 text-xs font-money text-[var(--color-ink-secondary)]">
                          {formatLedgerReference(entry)}
                        </td>
                        <td className="py-3.5 px-3 text-xs text-[var(--color-ink-muted)]">
                          {formatDateTime(entry.createdAt)}
                        </td>
                        <td className="py-3.5 px-3 text-right">
                          <MoneyAmount
                            amount={entry.availableDelta}
                            currency={currency}
                            signed={entry.availableDelta !== 0}
                            tone={availTone}
                          />
                        </td>
                        <td className="py-3.5 pl-3 pr-6 text-right">
                          <MoneyAmount
                            amount={entry.heldDelta}
                            currency={currency}
                            signed={entry.heldDelta !== 0}
                            tone={heldTone}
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
              {filteredEntries.map((entry) => {
                const availTone =
                  entry.availableDelta > 0
                    ? entry.entryType === 'TOPUP' || entry.entryType === 'COMMISSION'
                      ? 'credit'
                      : 'default'
                    : entry.availableDelta === 0
                      ? 'muted'
                      : 'default';

                const heldTone =
                  entry.heldDelta > 0
                    ? 'held'
                    : entry.heldDelta === 0
                      ? 'muted'
                      : 'default';

                return (
                  <div key={entry.entryId} className="p-4 space-y-3">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span
                        className={cn(
                          'inline-flex items-center rounded-md border px-2 py-0.5 text-xs font-medium',
                          getLedgerBadgeClass(entry.entryType),
                        )}
                      >
                        {getLedgerEntryLabel(entry.entryType)}
                      </span>
                      <span className="text-xs font-money text-[var(--color-ink-muted)]">
                        #{entry.entryId} • {formatLedgerReference(entry)}
                      </span>
                    </div>

                    <div className="grid grid-cols-2 gap-2 rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-2.5">
                      <div className="space-y-0.5 min-w-0">
                        <p className="text-[10px] font-semibold uppercase tracking-[0.05em] text-[var(--color-ink-muted)]">
                          Available
                        </p>
                        <MoneyAmount
                          amount={entry.availableDelta}
                          currency={currency}
                          size="sm"
                          signed={entry.availableDelta !== 0}
                          tone={availTone}
                        />
                      </div>
                      <div className="space-y-0.5 min-w-0 text-right">
                        <p className="text-[10px] font-semibold uppercase tracking-[0.05em] text-[var(--color-ink-muted)]">
                          Held
                        </p>
                        <MoneyAmount
                          amount={entry.heldDelta}
                          currency={currency}
                          size="sm"
                          signed={entry.heldDelta !== 0}
                          tone={heldTone}
                        />
                      </div>
                    </div>

                    <p className="text-[11px] text-[var(--color-ink-muted)]">
                      {formatDateTime(entry.createdAt)}
                    </p>
                  </div>
                );
              })}
            </div>
          </>
        )}
      </Card>

      {/* Top Up Wallet Modal Dialog */}
      {isModalOpen && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4"
          role="dialog"
          aria-modal="true"
          aria-labelledby="topup-modal-title"
        >
          <div
            className="fixed inset-0 bg-[#0F172A]/40 backdrop-blur-[1px]"
            onClick={() => setIsModalOpen(false)}
          />
          <Card elevated className="relative z-10 w-full max-w-md">
            <CardHeader className="flex flex-row items-start justify-between border-b border-[var(--color-border-hairline)] pb-4">
              <div className="space-y-1 pr-4">
                <CardTitle id="topup-modal-title" className="text-base">
                  Top Up Your Wallet
                </CardTitle>
                <CardDescription>
                  Funds are credited immediately to your spendable {currency} balance.
                </CardDescription>
              </div>
              <button
                type="button"
                onClick={() => setIsModalOpen(false)}
                aria-label="Close modal"
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] cursor-pointer"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </CardHeader>
            <CardContent className="pt-5">
              <TopUpForm
                currency={currency}
                onSuccess={() => setIsModalOpen(false)}
              />
            </CardContent>
          </Card>
        </div>
      )}
    </div>
  );
}
