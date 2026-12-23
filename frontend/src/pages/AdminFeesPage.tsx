import { useEffect, useMemo, useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  CheckCircle2,
  Percent,
  Plus,
  RefreshCw,
  Sparkles,
  Trash2,
} from 'lucide-react';
import { toast } from 'sonner';
import type {
  FeeRule,
  Promotion,
  TierRequest,
} from '@/types/api';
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
} from '@/components/ui';
import { adminApi, ApiError, QUERY_KEYS } from '@/lib/api';
import { cn } from '@/lib/cn';
import {
  formatDateTime,
  formatMoneyNumber,
  getFeeRuleTypeLabel,
} from '@/lib/format';

interface BoundedTierDraft {
  id: string;
  upperBound: string;
  feeAmount: string;
}

function summarizeFeeRule(
  rule: FeeRule,
  savedTiers?: TierRequest[],
): string {
  switch (rule.ruleType) {
    case 'FIXED':
      return rule.fixedAmount !== null
        ? `EGP ${formatMoneyNumber(rule.fixedAmount)} flat fee`
        : 'Flat fee schedule';
    case 'PERCENTAGE': {
      const pct =
        rule.percentageRate !== null
          ? `${(rule.percentageRate * 100).toFixed(2)}%`
          : '0.00%';
      const min =
        rule.minFee !== null
          ? ` (min EGP ${formatMoneyNumber(rule.minFee)})`
          : '';
      return `${pct} of bill${min}`;
    }
    case 'TIERED':
      return savedTiers && savedTiers.length > 0
        ? `${savedTiers.length} configured amount brackets`
        : 'Multi-bracket tiered fee schedule';
  }
}

export function AdminFeesPage() {
  const queryClient = useQueryClient();

  const feeRulesQuery = useQuery({
    queryKey: QUERY_KEYS.adminFees,
    queryFn: ({ signal }) => adminApi.getFeeRules(signal),
  });

  const billersQuery = useQuery({
    queryKey: QUERY_KEYS.adminBillers,
    queryFn: ({ signal }) => adminApi.getAllBillers(signal),
  });

  // Selected Fee Rule Editor State
  const [selectedRuleId, setSelectedRuleId] = useState<number | null>(null);
  const [fixedAmountInput, setFixedAmountInput] = useState('2.50');
  const [percentagePercentInput, setPercentagePercentInput] = useState('1.50');
  const [minFeeInput, setMinFeeInput] = useState('1.00');
  const [boundedTiers, setBoundedTiers] = useState<BoundedTierDraft[]>([
    { id: 'tier-1', upperBound: '200.00', feeAmount: '2.00' },
  ]);
  const [finalTierFeeInput, setFinalTierFeeInput] = useState('4.00');
  const [feeReason, setFeeReason] = useState('');
  const [feeFieldErrors, setFeeFieldErrors] = useState<Record<string, string>>({});
  const [feeSubmitError, setFeeSubmitError] = useState<unknown>(null);

  // Remember tiers saved in this session for TIERED rules
  const [sessionSavedTiers, setSessionSavedTiers] = useState<
    Record<number, TierRequest[]>
  >({});

  // Promotion Creator State
  const [promoBillerId, setPromoBillerId] = useState('');
  const [promoName, setPromoName] = useState('');
  const [promoStartsLocal, setPromoStartsLocal] = useState('');
  const [promoEndsLocal, setPromoEndsLocal] = useState('');
  const [promoEnabled, setPromoEnabled] = useState(true);
  const [promoReason, setPromoReason] = useState('');
  const [promoFieldErrors, setPromoFieldErrors] = useState<Record<string, string>>({});
  const [promoSubmitError, setPromoSubmitError] = useState<unknown>(null);
  const [createdPromotions, setCreatedPromotions] = useState<Promotion[]>([]);

  const selectedRule = useMemo(
    () => (feeRulesQuery.data ?? []).find((r) => r.id === selectedRuleId) ?? null,
    [feeRulesQuery.data, selectedRuleId],
  );

  const loadRuleIntoEditor = (
    rule: FeeRule,
    tierLookup: Record<number, TierRequest[]> = sessionSavedTiers,
  ) => {
    setSelectedRuleId(rule.id);
    setFeeFieldErrors({});
    setFeeSubmitError(null);
    setFeeReason('');

    if (rule.ruleType === 'FIXED') {
      setFixedAmountInput(
        rule.fixedAmount !== null ? rule.fixedAmount.toFixed(2) : '0.00',
      );
    } else if (rule.ruleType === 'PERCENTAGE') {
      setPercentagePercentInput(
        rule.percentageRate !== null
          ? Number((rule.percentageRate * 100).toFixed(4)).toString()
          : '1.5',
      );
      setMinFeeInput(rule.minFee !== null ? rule.minFee.toFixed(2) : '0.00');
    } else if (rule.ruleType === 'TIERED') {
      const cached = tierLookup[rule.id];
      if (cached && cached.length > 0) {
        const bounded = cached
          .filter((t) => t.upperBound !== null)
          .map((t, i) => ({
            id: `tier-${i}-${Date.now()}`,
            upperBound: t.upperBound!.toFixed(2),
            feeAmount: t.feeAmount.toFixed(2),
          }));
        const finalT = cached.find((t) => t.upperBound === null);
        setBoundedTiers(bounded);
        setFinalTierFeeInput(finalT ? finalT.feeAmount.toFixed(2) : '4.00');
      } else {
        setBoundedTiers([
          { id: 'tier-1', upperBound: '200.00', feeAmount: '2.00' },
          { id: 'tier-2', upperBound: '1000.00', feeAmount: '3.50' },
        ]);
        setFinalTierFeeInput('5.00');
      }
    }
  };

  useEffect(() => {
    if (
      selectedRuleId === null &&
      feeRulesQuery.data &&
      feeRulesQuery.data.length > 0
    ) {
      loadRuleIntoEditor(feeRulesQuery.data[0]);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [feeRulesQuery.data, selectedRuleId]);

  useEffect(() => {
    if (!promoBillerId && billersQuery.data && billersQuery.data.length > 0) {
      setPromoBillerId(String(billersQuery.data[0].id));
    }
  }, [billersQuery.data, promoBillerId]);

  const updateFeeMutation = useMutation({
    mutationFn: adminApi.updateFeeRule,
    onSuccess: (updated, payload) => {
      if (payload.tiers) {
        setSessionSavedTiers((prev) => ({
          ...prev,
          [updated.id]: payload.tiers!,
        }));
      }
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.adminFees });
      toast.success(`Updated fee schedule "${updated.name}"`);
      setFeeReason('');
      setFeeSubmitError(null);
    },
    onError: (err) => {
      if (err instanceof ApiError && err.validationErrors) {
        setFeeFieldErrors(err.validationErrors);
      } else {
        setFeeSubmitError(err);
      }
    },
  });

  const createPromoMutation = useMutation({
    mutationFn: adminApi.createPromotion,
    onSuccess: (created) => {
      setCreatedPromotions((prev) => [created, ...prev]);
      toast.success(`Created promotion "${created.name}"`);
      setPromoName('');
      setPromoStartsLocal('');
      setPromoEndsLocal('');
      setPromoReason('');
      setPromoFieldErrors({});
      setPromoSubmitError(null);
    },
    onError: (err) => {
      if (err instanceof ApiError && err.validationErrors) {
        setPromoFieldErrors(err.validationErrors);
      } else {
        setPromoSubmitError(err);
      }
    },
  });

  const handleSaveFeeRule = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!selectedRule) return;
    setFeeSubmitError(null);

    const nextErrors: Record<string, string> = {};
    if (feeReason.trim().length > 500) {
      nextErrors.reason = 'Audit note must not exceed 500 characters.';
    }

    if (selectedRule.ruleType === 'FIXED') {
      const fixedVal = Number(fixedAmountInput);
      if (fixedAmountInput.trim() === '' || !Number.isFinite(fixedVal) || fixedVal < 0) {
        nextErrors.fixedAmount = 'Fixed fee must be EGP 0.00 or greater.';
      }
      if (Object.keys(nextErrors).length > 0) {
        setFeeFieldErrors(nextErrors);
        return;
      }
      setFeeFieldErrors({});
      updateFeeMutation.mutate({
        id: selectedRule.id,
        fixedAmount: Math.round(fixedVal * 100) / 100,
        percentageRate: null,
        minFee: null,
        tiers: null,
        reason: feeReason.trim() || null,
      });
      return;
    }

    if (selectedRule.ruleType === 'PERCENTAGE') {
      const pctDisplay = Number(percentagePercentInput);
      const minVal = Number(minFeeInput);
      if (
        percentagePercentInput.trim() === '' ||
        !Number.isFinite(pctDisplay) ||
        pctDisplay < 0 ||
        pctDisplay > 100
      ) {
        nextErrors.percentageRate = 'Enter a percentage between 0% and 100%.';
      }
      if (minFeeInput.trim() === '' || !Number.isFinite(minVal) || minVal < 0) {
        nextErrors.minFee = 'Minimum fee must be EGP 0.00 or greater.';
      }
      if (Object.keys(nextErrors).length > 0) {
        setFeeFieldErrors(nextErrors);
        return;
      }
      setFeeFieldErrors({});
      const decimalMultiplier = Number((pctDisplay / 100).toFixed(6));
      updateFeeMutation.mutate({
        id: selectedRule.id,
        fixedAmount: null,
        percentageRate: decimalMultiplier,
        minFee: Math.round(minVal * 100) / 100,
        tiers: null,
        reason: feeReason.trim() || null,
      });
      return;
    }

    // TIERED validation
    const compiledTiers: TierRequest[] = [];
    let previousUpper = 0;

    for (let i = 0; i < boundedTiers.length; i++) {
      const row = boundedTiers[i];
      const ub = Number(row.upperBound);
      const fee = Number(row.feeAmount);
      if (!row.upperBound.trim() || !Number.isFinite(ub) || ub <= 0) {
        nextErrors.tiers = `Bracket #${i + 1}: upper limit must be greater than EGP 0.00.`;
        break;
      }
      if (ub <= previousUpper) {
        nextErrors.tiers = `Bracket #${i + 1}: upper limit must be greater than EGP ${formatMoneyNumber(previousUpper)}.`;
        break;
      }
      if (row.feeAmount.trim() === '' || !Number.isFinite(fee) || fee < 0) {
        nextErrors.tiers = `Bracket #${i + 1}: fee must be EGP 0.00 or greater.`;
        break;
      }
      previousUpper = ub;
      compiledTiers.push({
        upperBound: Math.round(ub * 100) / 100,
        feeAmount: Math.round(fee * 100) / 100,
      });
    }

    const finalFee = Number(finalTierFeeInput);
    if (
      !nextErrors.tiers &&
      (finalTierFeeInput.trim() === '' || !Number.isFinite(finalFee) || finalFee < 0)
    ) {
      nextErrors.tiers = 'Final unbounded bracket fee must be EGP 0.00 or greater.';
    }

    if (Object.keys(nextErrors).length > 0) {
      setFeeFieldErrors(nextErrors);
      return;
    }

    compiledTiers.push({
      upperBound: null,
      feeAmount: Math.round(finalFee * 100) / 100,
    });

    setFeeFieldErrors({});
    updateFeeMutation.mutate({
      id: selectedRule.id,
      fixedAmount: null,
      percentageRate: null,
      minFee: null,
      tiers: compiledTiers,
      reason: feeReason.trim() || null,
    });
  };

  const handleCreatePromotion = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setPromoSubmitError(null);

    const nextErrors: Record<string, string> = {};
    const bId = Number(promoBillerId);
    if (!promoBillerId || !Number.isInteger(bId) || bId <= 0) {
      nextErrors.billerId = 'Please select a billing provider.';
    }
    if (!promoName.trim()) {
      nextErrors.name = 'Please enter a campaign name.';
    } else if (promoName.trim().length > 100) {
      nextErrors.name = 'Campaign name must not exceed 100 characters.';
    }

    const startDate = promoStartsLocal ? new Date(promoStartsLocal) : null;
    const endDate = promoEndsLocal ? new Date(promoEndsLocal) : null;

    if (!startDate || Number.isNaN(startDate.getTime())) {
      nextErrors.startsAt = 'Please select a valid start date and time.';
    }
    if (!endDate || Number.isNaN(endDate.getTime())) {
      nextErrors.endsAt = 'Please select a valid end date and time.';
    } else if (
      startDate &&
      !Number.isNaN(startDate.getTime()) &&
      endDate.getTime() <= startDate.getTime()
    ) {
      nextErrors.endsAt = 'End date must be after the start date.';
    }

    if (promoReason.trim().length > 500) {
      nextErrors.reason = 'Audit note must not exceed 500 characters.';
    }

    if (Object.keys(nextErrors).length > 0) {
      setPromoFieldErrors(nextErrors);
      return;
    }

    setPromoFieldErrors({});
    createPromoMutation.mutate({
      billerId: bId,
      name: promoName.trim(),
      startsAt: startDate!.toISOString(),
      endsAt: endDate!.toISOString(),
      isEnabled: promoEnabled,
      reason: promoReason.trim() || null,
    });
  };

  // Sample fee preview for PERCENTAGE editor
  const percentagePreviewFee = useMemo(() => {
    const pct = Number(percentagePercentInput);
    const min = Number(minFeeInput);
    if (!Number.isFinite(pct) || pct < 0) return null;
    const raw = 200 * (pct / 100);
    const effective = Number.isFinite(min) && min > raw ? min : raw;
    return Math.round(effective * 100) / 100;
  }, [percentagePercentInput, minFeeInput]);

  return (
    <div className="space-y-8">
      {/* Page Header */}
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
          Fees &amp; Promotions
        </h1>
        <p className="text-sm text-[var(--color-ink-secondary)]">
          Configure fixed, percentage, and tiered service fee schedules, and launch zero-fee promotional campaigns.
        </p>
      </div>

      {/* SECTION 1: FEE RULES ENGINE */}
      <section className="space-y-4">
        <div className="flex items-center justify-between gap-2">
          <div>
            <h2 className="text-base font-semibold text-[var(--color-ink-primary)]">
              Service Fee Schedules
            </h2>
            <p className="text-xs text-[var(--color-ink-secondary)]">
              Select a fee schedule on the left to adjust its pricing formula.
            </p>
          </div>
          {feeRulesQuery.isError && (
            <Button
              variant="outline"
              size="sm"
              onClick={() => void feeRulesQuery.refetch()}
              leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
            >
              Retry
            </Button>
          )}
        </div>

        {feeRulesQuery.isLoading ? (
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-12 animate-pulse">
            <div className="lg:col-span-5 h-64 rounded-xl bg-[var(--color-bg-surface)] border border-[var(--color-border-hairline)]" />
            <div className="lg:col-span-7 h-64 rounded-xl bg-[var(--color-bg-surface)] border border-[var(--color-border-hairline)]" />
          </div>
        ) : feeRulesQuery.isError ? (
          <ErrorBanner error={feeRulesQuery.error} />
        ) : (feeRulesQuery.data?.length ?? 0) === 0 ? (
          <Card>
            <CardContent className="py-10 text-center text-xs text-[var(--color-ink-secondary)]">
              No fee schedules are currently registered.
            </CardContent>
          </Card>
        ) : (
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-12 items-start">
            {/* Left: Fee Rules List */}
            <div className="lg:col-span-5 space-y-2.5">
              {feeRulesQuery.data!.map((rule) => {
                const isSelected = rule.id === selectedRuleId;
                return (
                  <button
                    key={rule.id}
                    type="button"
                    onClick={() => loadRuleIntoEditor(rule)}
                    className={cn(
                      'w-full rounded-xl border p-4 text-left transition-all cursor-pointer space-y-1.5',
                      isSelected
                        ? 'bg-[var(--color-brand-accent-subtle)] border-[var(--color-brand-accent)] ring-2 ring-[var(--color-brand-accent)]/15'
                        : 'bg-[var(--color-bg-surface)] border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)] shadow-[var(--shadow-card)]',
                    )}
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span
                        className={cn(
                          'text-sm font-semibold',
                          isSelected
                            ? 'text-[var(--color-brand-accent)]'
                            : 'text-[var(--color-ink-primary)]',
                        )}
                      >
                        {rule.name}
                      </span>
                      <span className="rounded-md border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-2 py-0.5 text-[11px] font-medium text-[var(--color-ink-secondary)]">
                        {getFeeRuleTypeLabel(rule.ruleType)}
                      </span>
                    </div>
                    <p className="text-xs font-money text-[var(--color-ink-secondary)]">
                      {summarizeFeeRule(rule, sessionSavedTiers[rule.id])}
                    </p>
                  </button>
                );
              })}
            </div>

            {/* Right: Tailored Fee Rule Editor */}
            {selectedRule && (
              <Card className="lg:col-span-7">
                <CardHeader className="border-b border-[var(--color-border-hairline)]">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="space-y-0.5">
                      <CardTitle>Edit {selectedRule.name}</CardTitle>
                      <CardDescription>
                        Pricing model: {getFeeRuleTypeLabel(selectedRule.ruleType)}
                      </CardDescription>
                    </div>
                    <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-[var(--color-brand-accent-subtle)] text-[var(--color-brand-accent)]">
                      <Percent className="h-4 w-4" aria-hidden="true" />
                    </span>
                  </div>
                </CardHeader>

                <CardContent className="pt-5">
                  <form onSubmit={handleSaveFeeRule} noValidate className="space-y-5">
                    {feeSubmitError !== null && (
                      <ErrorBanner error={feeSubmitError} />
                    )}

                    {/* FIXED Editor */}
                    {selectedRule.ruleType === 'FIXED' && (
                      <Input
                        label="Fixed service fee"
                        currencyPrefix="EGP"
                        type="number"
                        inputMode="decimal"
                        min="0"
                        step="0.01"
                        value={fixedAmountInput}
                        onChange={(e) => {
                          setFixedAmountInput(e.target.value);
                          if (feeFieldErrors.fixedAmount) {
                            setFeeFieldErrors((p) => ({ ...p, fixedAmount: '' }));
                          }
                        }}
                        error={feeFieldErrors.fixedAmount}
                        helperText="Charged as a flat EGP amount on every transaction using this schedule."
                      />
                    )}

                    {/* PERCENTAGE Editor */}
                    {selectedRule.ruleType === 'PERCENTAGE' && (
                      <div className="space-y-4">
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                          <Input
                            label="Percentage rate (%)"
                            monospace
                            type="number"
                            inputMode="decimal"
                            min="0"
                            max="100"
                            step="0.01"
                            placeholder="1.50"
                            value={percentagePercentInput}
                            onChange={(e) => {
                              setPercentagePercentInput(e.target.value);
                              if (feeFieldErrors.percentageRate) {
                                setFeeFieldErrors((p) => ({
                                  ...p,
                                  percentageRate: '',
                                }));
                              }
                            }}
                            error={feeFieldErrors.percentageRate}
                            helperText="e.g. 1.50 applies a 1.5% fee."
                          />

                          <Input
                            label="Minimum fee floor"
                            currencyPrefix="EGP"
                            type="number"
                            inputMode="decimal"
                            min="0"
                            step="0.01"
                            placeholder="1.00"
                            value={minFeeInput}
                            onChange={(e) => {
                              setMinFeeInput(e.target.value);
                              if (feeFieldErrors.minFee) {
                                setFeeFieldErrors((p) => ({ ...p, minFee: '' }));
                              }
                            }}
                            error={feeFieldErrors.minFee}
                            helperText="Applied when percentage is below floor."
                          />
                        </div>

                        {percentagePreviewFee !== null && (
                          <div className="rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] px-3.5 py-2.5 flex flex-wrap items-center justify-between gap-2 text-xs">
                            <span className="text-[var(--color-ink-secondary)]">
                              Sample calculation on an EGP 200.00 bill:
                            </span>
                            <MoneyAmount
                              amount={percentagePreviewFee}
                              currency="EGP"
                              size="sm"
                            />
                          </div>
                        )}
                      </div>
                    )}

                    {/* TIERED Editor */}
                    {selectedRule.ruleType === 'TIERED' && (
                      <div className="space-y-3">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <span className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                            Amount brackets (ascending)
                          </span>
                          <Button
                            type="button"
                            variant="outline"
                            size="sm"
                            onClick={() => {
                              const lastUpper =
                                boundedTiers.length > 0
                                  ? Number(
                                      boundedTiers[boundedTiers.length - 1].upperBound,
                                    ) || 200
                                  : 0;
                              setBoundedTiers((prev) => [
                                ...prev,
                                {
                                  id: `tier-${Date.now()}`,
                                  upperBound: (lastUpper + 500).toFixed(2),
                                  feeAmount: '3.00',
                                },
                              ]);
                              if (feeFieldErrors.tiers) {
                                setFeeFieldErrors((p) => ({ ...p, tiers: '' }));
                              }
                            }}
                            leftIcon={<Plus className="h-3.5 w-3.5" />}
                          >
                            Add Bracket
                          </Button>
                        </div>

                        <div className="space-y-2.5">
                          {boundedTiers.map((tier, index) => (
                            <div
                              key={tier.id}
                              className="grid grid-cols-1 sm:grid-cols-12 gap-2.5 items-end rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-3"
                            >
                              <div className="sm:col-span-5">
                                <Input
                                  label={`Bracket #${index + 1} — Up to`}
                                  currencyPrefix="EGP"
                                  type="number"
                                  inputMode="decimal"
                                  min="0.01"
                                  step="0.01"
                                  value={tier.upperBound}
                                  onChange={(e) => {
                                    const val = e.target.value;
                                    setBoundedTiers((prev) =>
                                      prev.map((t) =>
                                        t.id === tier.id
                                          ? { ...t, upperBound: val }
                                          : t,
                                      ),
                                    );
                                    if (feeFieldErrors.tiers) {
                                      setFeeFieldErrors((p) => ({ ...p, tiers: '' }));
                                    }
                                  }}
                                />
                              </div>

                              <div className="sm:col-span-5">
                                <Input
                                  label="Service fee"
                                  currencyPrefix="EGP"
                                  type="number"
                                  inputMode="decimal"
                                  min="0"
                                  step="0.01"
                                  value={tier.feeAmount}
                                  onChange={(e) => {
                                    const val = e.target.value;
                                    setBoundedTiers((prev) =>
                                      prev.map((t) =>
                                        t.id === tier.id
                                          ? { ...t, feeAmount: val }
                                          : t,
                                      ),
                                    );
                                    if (feeFieldErrors.tiers) {
                                      setFeeFieldErrors((p) => ({ ...p, tiers: '' }));
                                    }
                                  }}
                                />
                              </div>

                              <div className="sm:col-span-2 flex justify-end">
                                <Button
                                  type="button"
                                  variant="ghost"
                                  size="md"
                                  aria-label={`Remove bracket ${index + 1}`}
                                  onClick={() =>
                                    setBoundedTiers((prev) =>
                                      prev.filter((t) => t.id !== tier.id),
                                    )
                                  }
                                >
                                  <Trash2 className="h-4 w-4 text-[var(--color-status-danger-fg)]" />
                                </Button>
                              </div>
                            </div>
                          ))}

                          {/* Final Unbounded Tier (Required upperBound = null) */}
                          <div className="grid grid-cols-1 sm:grid-cols-12 gap-2.5 items-end rounded-lg border border-[var(--color-brand-accent-border)] bg-[var(--color-brand-accent-subtle)]/50 p-3">
                            <div className="sm:col-span-5 space-y-1.5">
                              <span className="block text-[13px] font-medium text-[var(--color-ink-primary)]">
                                Final Bracket — Upper limit
                              </span>
                              <div className="flex h-10 items-center rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-3 text-xs font-medium text-[var(--color-ink-secondary)]">
                                Above previous bracket (No upper limit)
                              </div>
                            </div>

                            <div className="sm:col-span-7">
                              <Input
                                label="Service fee"
                                currencyPrefix="EGP"
                                type="number"
                                inputMode="decimal"
                                min="0"
                                step="0.01"
                                value={finalTierFeeInput}
                                onChange={(e) => {
                                  setFinalTierFeeInput(e.target.value);
                                  if (feeFieldErrors.tiers) {
                                    setFeeFieldErrors((p) => ({ ...p, tiers: '' }));
                                  }
                                }}
                              />
                            </div>
                          </div>
                        </div>

                        {feeFieldErrors.tiers && (
                          <p
                            role="alert"
                            className="text-xs text-[var(--color-status-danger-fg)]"
                          >
                            {feeFieldErrors.tiers}
                          </p>
                        )}
                      </div>
                    )}

                    {/* Audit Reason */}
                    <div className="space-y-1">
                      <div className="flex items-center justify-between">
                        <label
                          htmlFor="fee-audit-reason"
                          className="text-[13px] font-medium text-[var(--color-ink-primary)]"
                        >
                          Audit note (optional)
                        </label>
                        <span className="text-xs font-money text-[var(--color-ink-muted)]">
                          {feeReason.length}/500
                        </span>
                      </div>
                      <Input
                        id="fee-audit-reason"
                        maxLength={500}
                        placeholder="Reason for updating this fee schedule"
                        value={feeReason}
                        onChange={(e) => setFeeReason(e.target.value)}
                        error={feeFieldErrors.reason}
                      />
                    </div>

                    <div className="flex justify-end pt-1">
                      <Button
                        type="submit"
                        variant="primary"
                        loading={updateFeeMutation.isPending}
                      >
                        Save Fee Schedule
                      </Button>
                    </div>
                  </form>
                </CardContent>
              </Card>
            )}
          </div>
        )}
      </section>

      {/* SECTION 2: PROMOTIONS CREATOR */}
      <section className="space-y-4 border-t border-[var(--color-border-hairline)] pt-6">
        <div className="space-y-0.5">
          <h2 className="text-base font-semibold text-[var(--color-ink-primary)]">
            Promotional Fee Waivers
          </h2>
          <p className="text-xs text-[var(--color-ink-secondary)]">
            Schedule zero-fee bill payment campaigns for a specific billing provider.
          </p>
        </div>

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12 items-start">
          {/* Create Promotion Form */}
          <Card className="lg:col-span-7">
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="space-y-0.5">
                  <CardTitle>Launch New Promotion</CardTitle>
                  <CardDescription>
                    Waives customer service fees automatically during the active campaign window.
                  </CardDescription>
                </div>

                {/* Enable Switch */}
                <label className="inline-flex items-center gap-2 text-xs font-medium text-[var(--color-ink-primary)] cursor-pointer select-none">
                  <span>{promoEnabled ? 'Enabled immediately' : 'Create paused'}</span>
                  <button
                    type="button"
                    role="switch"
                    aria-checked={promoEnabled}
                    onClick={() => setPromoEnabled((v) => !v)}
                    className={cn(
                      'relative inline-flex h-5 w-9 shrink-0 items-center rounded-full transition-colors cursor-pointer',
                      promoEnabled
                        ? 'bg-[var(--color-brand-accent)]'
                        : 'bg-[var(--color-border-strong)]',
                    )}
                  >
                    <span
                      className={cn(
                        'inline-block h-4 w-4 transform rounded-full bg-white shadow-xs transition-transform',
                        promoEnabled ? 'translate-x-4.5' : 'translate-x-0.5',
                      )}
                    />
                  </button>
                </label>
              </div>
            </CardHeader>

            <CardContent className="pt-5">
              <form onSubmit={handleCreatePromotion} noValidate className="space-y-4">
                {promoSubmitError !== null && (
                  <ErrorBanner error={promoSubmitError} />
                )}

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <div className="space-y-1.5">
                    <label
                      htmlFor="promo-biller"
                      className="text-[13px] font-medium text-[var(--color-ink-primary)]"
                    >
                      Billing provider
                    </label>
                    <select
                      id="promo-biller"
                      value={promoBillerId}
                      onChange={(e) => {
                        setPromoBillerId(e.target.value);
                        if (promoFieldErrors.billerId) {
                          setPromoFieldErrors((p) => ({ ...p, billerId: '' }));
                        }
                      }}
                      className="h-10 w-full rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-3 text-sm text-[var(--color-ink-primary)] focus:border-[var(--color-brand-accent)] focus:outline-none focus:ring-3 focus:ring-[var(--color-brand-accent)]/20"
                    >
                      {(billersQuery.data ?? []).map((b) => (
                        <option key={b.id} value={String(b.id)}>
                          {b.name} ({b.code})
                        </option>
                      ))}
                    </select>
                    {promoFieldErrors.billerId && (
                      <p role="alert" className="text-xs text-[var(--color-status-danger-fg)]">
                        {promoFieldErrors.billerId}
                      </p>
                    )}
                  </div>

                  <Input
                    label="Campaign name"
                    placeholder="e.g. Zero Fee Week"
                    value={promoName}
                    onChange={(e) => {
                      setPromoName(e.target.value);
                      if (promoFieldErrors.name) {
                        setPromoFieldErrors((p) => ({ ...p, name: '' }));
                      }
                    }}
                    error={promoFieldErrors.name}
                  />
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <Input
                    label="Starts at"
                    type="datetime-local"
                    value={promoStartsLocal}
                    onChange={(e) => {
                      setPromoStartsLocal(e.target.value);
                      if (promoFieldErrors.startsAt) {
                        setPromoFieldErrors((p) => ({ ...p, startsAt: '' }));
                      }
                    }}
                    error={promoFieldErrors.startsAt}
                  />

                  <Input
                    label="Ends at"
                    type="datetime-local"
                    value={promoEndsLocal}
                    onChange={(e) => {
                      setPromoEndsLocal(e.target.value);
                      if (promoFieldErrors.endsAt) {
                        setPromoFieldErrors((p) => ({ ...p, endsAt: '' }));
                      }
                    }}
                    error={promoFieldErrors.endsAt}
                  />
                </div>

                <Input
                  label="Audit note (optional)"
                  maxLength={500}
                  placeholder="Campaign objective or marketing reference"
                  value={promoReason}
                  onChange={(e) => setPromoReason(e.target.value)}
                  error={promoFieldErrors.reason}
                />

                <div className="flex justify-end pt-1">
                  <Button
                    type="submit"
                    variant="primary"
                    loading={createPromoMutation.isPending}
                    leftIcon={<Sparkles className="h-4 w-4" />}
                  >
                    Create Promotion
                  </Button>
                </div>
              </form>
            </CardContent>
          </Card>

          {/* Session Created Promotions Confirmation List */}
          <Card className="lg:col-span-5">
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <CardTitle>Created This Session</CardTitle>
              <CardDescription>
                Confirmation receipts for promotional campaigns created during this session.
              </CardDescription>
            </CardHeader>

            <CardContent className="pt-5">
              {createdPromotions.length === 0 ? (
                <div className="rounded-xl border border-dashed border-[var(--color-border-strong)] bg-[var(--color-bg-canvas)] p-6 text-center space-y-1.5">
                  <Sparkles
                    className="mx-auto h-5 w-5 text-[var(--color-brand-accent)]"
                    aria-hidden="true"
                  />
                  <p className="text-xs font-medium text-[var(--color-ink-primary)]">
                    No promotions created in this session yet
                  </p>
                  <p className="text-[11px] text-[var(--color-ink-secondary)] leading-relaxed">
                    Launch a campaign on the left to waive service fees for a provider during your chosen dates.
                  </p>
                </div>
              ) : (
                <div className="space-y-3">
                  {createdPromotions.map((promo) => (
                    <div
                      key={promo.id}
                      className="rounded-xl border border-[var(--color-status-completed-bdr)] bg-[var(--color-status-completed-bg)]/50 p-3.5 space-y-1.5"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="inline-flex items-center gap-1.5 text-xs font-semibold text-[var(--color-ink-primary)]">
                          <CheckCircle2
                            className="h-3.5 w-3.5 text-[var(--color-status-completed-fg)]"
                            aria-hidden="true"
                          />
                          {promo.name}
                        </span>
                        <span className="rounded-full border border-[var(--color-border-hairline)] bg-white px-2 py-0.5 text-[10px] font-medium text-[var(--color-ink-secondary)]">
                          {promo.biller?.name ?? 'Provider'} •{' '}
                          {promo.isEnabled ? 'Enabled' : 'Paused'}
                        </span>
                      </div>
                      <p className="text-[11px] text-[var(--color-ink-secondary)] font-money">
                        {formatDateTime(promo.startsAt)} → {formatDateTime(promo.endsAt)}
                      </p>
                    </div>
                  ))}
                </div>
              )}
            </CardContent>
          </Card>
        </div>
      </section>
    </div>
  );
}
