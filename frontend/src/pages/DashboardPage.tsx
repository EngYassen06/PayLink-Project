import { useMemo, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowRight, Plus, RefreshCw, X } from 'lucide-react';
import { toast } from 'sonner';
import type { LedgerEntryResponse, LedgerEntryType } from '@/types/api';
import {
  Button,
  Card,
  CardContent,
  CardHeader,
  CardTitle,
  ErrorBanner,
  Input,
  MoneyAmount,
} from '@/components/ui';
import { useAuth } from '@/context/AuthContext';
import { ApiError, QUERY_KEYS, walletApi } from '@/lib/api';
import { cn } from '@/lib/cn';
import { formatDateTime, formatMoneyNumber, getLedgerEntryLabel } from '@/lib/format';

const TOPUP_PRESETS = [100, 250, 500, 1000] as const;

type ActivityFilter = 'ALL' | 'TOPUPS' | 'PAYMENTS' | 'PENDING' | 'COMMISSIONS';

function matchesFilter(entry: LedgerEntryResponse, filter: ActivityFilter): boolean {
  switch (filter) {
    case 'ALL':
      return true;
    case 'TOPUPS':
      return entry.entryType === 'TOPUP';
    case 'PAYMENTS':
      return entry.entryType === 'CHARGE' || entry.entryType === 'FEE_INCOME';
    case 'PENDING':
      return entry.entryType === 'HOLD' || entry.entryType === 'HOLD_RELEASE';
    case 'COMMISSIONS':
      return entry.entryType === 'COMMISSION';
  }
}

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
    case 'FEE_INCOME':
      return 'bg-[var(--color-bg-subtle)] text-[var(--color-ink-primary)] border-[var(--color-border-hairline)]';
  }
}

function getPrimaryAmountDisplay(entry: LedgerEntryResponse): {
  amount: number;
  tone: 'credit' | 'held' | 'default' | 'muted';
  signed: boolean;
} {
  if (entry.entryType === 'TOPUP' || entry.entryType === 'COMMISSION') {
    return {
      amount: entry.availableDelta,
      tone: entry.availableDelta > 0 ? 'credit' : 'default',
      signed: entry.availableDelta !== 0,
    };
  }
  if (entry.entryType === 'HOLD') {
    const val = entry.availableDelta !== 0 ? entry.availableDelta : -Math.abs(entry.heldDelta);
    return { amount: val, tone: 'held', signed: true };
  }
  if (entry.entryType === 'HOLD_RELEASE') {
    const val = entry.availableDelta !== 0 ? entry.availableDelta : Math.abs(entry.heldDelta);
    return { amount: val, tone: 'default', signed: true };
  }
  const val = entry.availableDelta !== 0 ? entry.availableDelta : entry.heldDelta;
  return {
    amount: val,
    tone: val === 0 ? 'muted' : 'default',
    signed: val !== 0,
  };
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
      setFieldError('Please enter an amount.');
      return;
    }
    const value = Number(trimmed);
    if (!Number.isFinite(value) || value < 1) {
      setFieldError('Minimum amount is EGP 1.00.');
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
        label={compact ? undefined : 'Amount'}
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
          : 'Add Funds'}
      </Button>
    </form>
  );
}

export function DashboardPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const [selectedFilter, setSelectedFilter] = useState<ActivityFilter>('ALL');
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

  const activityFilters = useMemo(() => {
    const base: Array<{ value: ActivityFilter; label: string }> = [
      { value: 'ALL', label: 'All' },
      { value: 'TOPUPS', label: 'Top-Ups' },
      { value: 'PAYMENTS', label: 'Payments' },
      { value: 'PENDING', label: 'Pending' },
    ];
    if (user?.role === 'AGENT') {
      base.push({ value: 'COMMISSIONS', label: 'Commissions' });
    }
    return base;
  }, [user?.role]);

  const filteredEntries = useMemo(() => {
    const list = ledgerQuery.data ?? [];
    return list.filter((entry) => matchesFilter(entry, selectedFilter));
  }, [ledgerQuery.data, selectedFilter]);

  const handleRefreshAll = () => {
    void walletQuery.refetch();
    void ledgerQuery.refetch();
  };

  return (
    <div className="space-y-6">
      {/* Clean Page Header */}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
          Wallet
        </h1>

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
            Add Funds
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
            Try again
          </Button>
        </div>
      )}

      {/* Top Row: Calm Balance Cards + Quick Add Funds */}
      <div className="grid grid-cols-1 gap-5 lg:grid-cols-3">
        {/* Card 1: Available Balance */}
        <Card className="flex flex-col justify-between p-6">
          {walletQuery.isLoading ? (
            <div className="space-y-3 animate-pulse">
              <div className="h-4 w-28 rounded bg-[var(--color-bg-subtle)]" />
              <div className="h-9 w-44 rounded bg-[var(--color-bg-subtle)]" />
            </div>
          ) : (
            <>
              <div className="space-y-2.5">
                <span className="text-xs font-medium text-[var(--color-ink-secondary)]">
                  Available Balance
                </span>
                <div className="overflow-x-auto">
                  <MoneyAmount
                    amount={walletQuery.data?.availableBalance ?? 0}
                    currency={currency}
                    size="hero"
                  />
                </div>
              </div>
              <p className="mt-4 text-xs text-[var(--color-ink-muted)]">
                Ready to spend on bills and recharges.
              </p>
            </>
          )}
        </Card>

        {/* Card 2: Pending Balance */}
        <Card className="flex flex-col justify-between p-6">
          {walletQuery.isLoading ? (
            <div className="space-y-3 animate-pulse">
              <div className="h-4 w-24 rounded bg-[var(--color-bg-subtle)]" />
              <div className="h-9 w-36 rounded bg-[var(--color-bg-subtle)]" />
            </div>
          ) : (
            <>
              <div className="space-y-2.5">
                <span className="text-xs font-medium text-[var(--color-ink-secondary)]">
                  Pending
                </span>
                <div className="overflow-x-auto">
                  <MoneyAmount
                    amount={walletQuery.data?.heldBalance ?? 0}
                    currency={currency}
                    size="hero"
                    tone={(walletQuery.data?.heldBalance ?? 0) > 0 ? 'held' : 'default'}
                  />
                </div>
              </div>
              <p className="mt-4 text-xs text-[var(--color-ink-muted)]">
                Reserved for payments in progress.
              </p>
            </>
          )}
        </Card>

        {/* Card 3: Quick Add Funds */}
        <Card className="p-6">
          <div className="space-y-3.5">
            <h2 className="text-sm font-semibold text-[var(--color-ink-primary)]">
              Quick Top-Up
            </h2>
            <TopUpForm currency={currency} compact />
          </div>
        </Card>
      </div>

      {/* Recent Activity */}
      <Card>
        <CardHeader className="border-b border-[var(--color-border-hairline)] pb-4">
          <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            <CardTitle>Recent Activity</CardTitle>

            <div className="flex items-center gap-2 overflow-x-auto pb-1 sm:pb-0">
              {activityFilters.map((filter) => {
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
              Try again
            </Button>
          </div>
        ) : filteredEntries.length === 0 ? (
          <div className="px-6 py-12 text-center space-y-1.5">
            <p className="text-sm font-medium text-[var(--color-ink-primary)]">
              No activity yet
            </p>
            <p className="text-xs text-[var(--color-ink-muted)]">
              {selectedFilter === 'ALL'
                ? 'Add funds to your wallet or pay a bill to see activity here.'
                : 'Try selecting another filter.'}
            </p>
          </div>
        ) : (
          <div className="divide-y divide-[var(--color-border-hairline)]">
            {filteredEntries.map((entry) => {
              const display = getPrimaryAmountDisplay(entry);
              return (
                <div
                  key={entry.entryId}
                  className="flex items-center justify-between gap-4 px-5 py-3.5 sm:px-6 hover:bg-[var(--color-bg-canvas)]/60 transition-colors"
                >
                  <div className="flex flex-col sm:flex-row sm:items-center gap-1.5 sm:gap-3 min-w-0">
                    <span
                      className={cn(
                        'inline-flex w-fit items-center rounded-md border px-2 py-0.5 text-xs font-medium',
                        getLedgerBadgeClass(entry.entryType),
                      )}
                    >
                      {getLedgerEntryLabel(entry.entryType)}
                    </span>
                    <span className="text-xs text-[var(--color-ink-muted)]">
                      {formatDateTime(entry.createdAt)}
                    </span>
                  </div>

                  <div className="text-right shrink-0">
                    <MoneyAmount
                      amount={display.amount}
                      currency={currency}
                      signed={display.signed}
                      tone={display.tone}
                    />
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </Card>

      {/* Add Funds Modal Dialog */}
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
            <CardHeader className="flex flex-row items-center justify-between border-b border-[var(--color-border-hairline)] pb-4">
              <CardTitle id="topup-modal-title" className="text-base">
                Add Funds
              </CardTitle>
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
