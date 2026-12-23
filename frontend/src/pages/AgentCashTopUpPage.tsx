import { useState, type FormEvent } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { CheckCircle2, RotateCcw } from 'lucide-react';
import { toast } from 'sonner';
import type { WalletSummaryResponse } from '@/types/api';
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
import { ApiError, QUERY_KEYS, walletApi } from '@/lib/api';
import { cn } from '@/lib/cn';
import { formatMoneyNumber } from '@/lib/format';

const CASH_PRESETS = [100, 250, 500, 1000, 2000] as const;

export function AgentCashTopUpPage() {
  const queryClient = useQueryClient();

  const [customerIdInput, setCustomerIdInput] = useState('');
  const [amountInput, setAmountInput] = useState('250.00');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [submitError, setSubmitError] = useState<unknown>(null);

  const [lastReceipt, setLastReceipt] = useState<{
    wallet: WalletSummaryResponse;
    depositedAmount: number;
  } | null>(null);

  const depositMutation = useMutation({
    mutationFn: ({
      customerId,
      amount,
    }: {
      customerId: number;
      amount: number;
    }) => walletApi.agentTopUpCustomer(customerId, amount),
    onSuccess: (updatedCustomerWallet, vars) => {
      setLastReceipt({
        wallet: updatedCustomerWallet,
        depositedAmount: vars.amount,
      });
      setSubmitError(null);
      setFieldErrors({});
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.wallet });
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.ledger });
      toast.success(
        `Added EGP ${formatMoneyNumber(vars.amount)} to Customer #${vars.customerId}`,
      );
    },
    onError: (err) => {
      if (err instanceof ApiError && err.validationErrors) {
        setFieldErrors(err.validationErrors);
      } else {
        setSubmitError(err);
      }
    },
  });

  const parsedAmount = Number(amountInput);

  const handleSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setSubmitError(null);

    const nextErrors: Record<string, string> = {};
    const trimmedCust = customerIdInput.trim();
    const custNum = Number(trimmedCust);

    if (!trimmedCust) {
      nextErrors.customerId = 'Please enter the customer ID.';
    } else if (!Number.isInteger(custNum) || custNum <= 0) {
      nextErrors.customerId = 'Customer ID must be a positive whole number.';
    }

    const trimmedAmount = amountInput.trim();
    const amtNum = Number(trimmedAmount);
    if (!trimmedAmount) {
      nextErrors.amount = 'Please enter a deposit amount.';
    } else if (!Number.isFinite(amtNum) || amtNum < 1) {
      nextErrors.amount = 'Minimum deposit is EGP 1.00.';
    }

    if (Object.keys(nextErrors).length > 0) {
      setFieldErrors(nextErrors);
      return;
    }

    setFieldErrors({});
    depositMutation.mutate({
      customerId: custNum,
      amount: Math.round(amtNum * 100) / 100,
    });
  };

  const handleReset = () => {
    setCustomerIdInput('');
    setAmountInput('250.00');
    setFieldErrors({});
    setSubmitError(null);
    setLastReceipt(null);
  };

  return (
    <div className="max-w-xl mx-auto space-y-6">
      <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
        Cash Top-Up
      </h1>

      <Card>
        <CardContent className="pt-6">
          <form onSubmit={handleSubmit} noValidate className="space-y-5">
            {submitError !== null && <ErrorBanner error={submitError} />}

            <Input
              label="Customer ID"
              type="text"
              inputMode="numeric"
              monospace
              placeholder="e.g. 10"
              value={customerIdInput}
              onChange={(e) => {
                setCustomerIdInput(e.target.value);
                if (fieldErrors.customerId) {
                  setFieldErrors((prev) => ({ ...prev, customerId: '' }));
                }
              }}
              error={fieldErrors.customerId}
            />

            <div className="space-y-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                  Amount
                </span>
                <div className="flex flex-wrap gap-1.5">
                  {CASH_PRESETS.map((preset) => {
                    const isSelected =
                      Number.isFinite(parsedAmount) &&
                      Math.abs(parsedAmount - preset) < 0.001;
                    return (
                      <button
                        key={preset}
                        type="button"
                        onClick={() => {
                          setAmountInput(preset.toFixed(2));
                          if (fieldErrors.amount) {
                            setFieldErrors((prev) => ({ ...prev, amount: '' }));
                          }
                        }}
                        className={cn(
                          'rounded-md border px-2 py-0.5 text-xs font-money transition-colors cursor-pointer',
                          isSelected
                            ? 'bg-[var(--color-brand-accent-subtle)] border-[var(--color-brand-accent)] text-[var(--color-brand-accent)]'
                            : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)] hover:border-[var(--color-border-strong)]',
                        )}
                      >
                        +{preset.toLocaleString('en-US')}
                      </button>
                    );
                  })}
                </div>
              </div>

              <Input
                aria-label="Deposit amount"
                currencyPrefix="EGP"
                type="number"
                inputMode="decimal"
                min="1"
                step="0.01"
                placeholder="250.00"
                value={amountInput}
                onChange={(e) => {
                  setAmountInput(e.target.value);
                  if (fieldErrors.amount) {
                    setFieldErrors((prev) => ({ ...prev, amount: '' }));
                  }
                }}
                error={fieldErrors.amount}
              />
            </div>

            <Button
              type="submit"
              variant="primary"
              size="lg"
              fullWidth
              loading={depositMutation.isPending}
            >
              {Number.isFinite(parsedAmount) && parsedAmount >= 1
                ? `Add EGP ${formatMoneyNumber(parsedAmount)}`
                : 'Add Funds'}
            </Button>
          </form>
        </CardContent>
      </Card>

      {lastReceipt && (
        <Card elevated className="border-[var(--color-status-completed-bdr)]">
          <CardHeader className="border-b border-[var(--color-border-hairline)]">
            <div className="flex items-center justify-between gap-2">
              <CardTitle className="flex items-center gap-2 text-[var(--color-status-completed-fg)]">
                <CheckCircle2 className="h-4 w-4 shrink-0" aria-hidden="true" />
                <span>Deposit Confirmed</span>
              </CardTitle>
              <span className="text-xs font-money text-[var(--color-ink-muted)]">
                Customer #{lastReceipt.wallet.userId}
              </span>
            </div>
          </CardHeader>

          <CardContent className="pt-5 space-y-4">
            <div className="rounded-xl border border-[var(--color-status-completed-bdr)] bg-[var(--color-status-completed-bg)] p-4 flex items-baseline justify-between gap-2">
              <span className="text-xs font-medium text-[var(--color-status-completed-fg)]">
                Credited
              </span>
              <MoneyAmount
                amount={lastReceipt.depositedAmount}
                currency={lastReceipt.wallet.currency}
                size="lg"
                signed
                tone="credit"
              />
            </div>

            <div className="flex items-center justify-between rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] px-4 py-3 text-sm">
              <span className="text-[var(--color-ink-secondary)]">New Balance</span>
              <MoneyAmount
                amount={lastReceipt.wallet.availableBalance}
                currency={lastReceipt.wallet.currency}
              />
            </div>

            <Button
              variant="outline"
              fullWidth
              onClick={handleReset}
              leftIcon={<RotateCcw className="h-4 w-4" />}
            >
              New Deposit
            </Button>
          </CardContent>
        </Card>
      )}
    </div>
  );
}
