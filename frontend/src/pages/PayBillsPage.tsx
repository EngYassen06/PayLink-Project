import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ArrowLeft,
  ArrowRight,
  Building2,
  Check,
  Copy,
  Droplets,
  RefreshCw,
  Smartphone,
  Sparkles,
  Wallet,
  Zap,
} from 'lucide-react';
import { toast } from 'sonner';
import type {
  BillerDto,
  BillInquiryResponse,
  PaymentResponse,
  ServiceDto,
  ServiceInputFieldDto,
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
  StatusBadge,
} from '@/components/ui';
import { useAuth } from '@/context/AuthContext';
import {
  ApiError,
  billerApi,
  createIdempotencyKey,
  paymentApi,
  QUERY_KEYS,
  walletApi,
} from '@/lib/api';
import { cn } from '@/lib/cn';
import {
  formatDateTime,
  formatMoneyNumber,
  getPaymentStatusLabel,
  isTerminalPaymentStatus,
} from '@/lib/format';

type FlowStep = 1 | 2 | 3;

const AMOUNT_PRESETS = [50, 100, 200, 500] as const;

function requiresVariableAmount(biller: BillerDto | null, service: ServiceDto | null): boolean {
  if (!biller || !service) return false;
  if (biller.code.toUpperCase() === 'TOPUPNET') return true;
  if (biller.integrationType === 'ASYNC_REST') return true;
  if (/TELECOM|MOBILE|TOPUP|RECHARGE/i.test(service.category)) return true;
  if (/top-?up|recharge|airtime/i.test(service.name)) return true;
  return false;
}

function getBillerVisual(biller: BillerDto) {
  const key = `${biller.code} ${biller.name}`.toUpperCase();
  if (key.includes('ELEC') || key.includes('POWER')) {
    return { Icon: Zap, subtitle: 'Electricity' };
  }
  if (key.includes('AQUA') || key.includes('WATER')) {
    return { Icon: Droplets, subtitle: 'Water' };
  }
  if (key.includes('TOPUP') || key.includes('TELECOM') || key.includes('MOBILE')) {
    return { Icon: Smartphone, subtitle: 'Mobile Top-Up' };
  }
  return { Icon: Building2, subtitle: 'Utility & Bills' };
}

function getInputPlaceholder(field: ServiceInputFieldDto, billerCode: string): string {
  const key = field.fieldKey.toLowerCase();
  const code = billerCode.toUpperCase();
  if (key.includes('meter') || code === 'ELECTROCO') return 'e.g. 12345';
  if (key.includes('water') || key.includes('account') || code === 'AQUACO') return 'e.g. WTR-1001';
  if (key.includes('phone') || key.includes('mobile') || key.includes('msisdn') || code === 'TOPUPNET') {
    return 'e.g. 01012345678';
  }
  return `Enter ${field.label.toLowerCase()}`;
}

export function PayBillsPage() {
  const { user } = useAuth();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const isAgent = user?.role === 'AGENT';

  const [step, setStep] = useState<FlowStep>(1);
  const [selectedBillerId, setSelectedBillerId] = useState<number | null>(null);
  const [selectedServiceId, setSelectedServiceId] = useState<number | null>(null);

  // CRITICAL CONTRACT RULE: keys are String(field.id), NEVER fieldKey
  const [inputValues, setInputValues] = useState<Record<string, string>>({});
  const [amountInput, setAmountInput] = useState('');
  const [showOptionalAmount, setShowOptionalAmount] = useState(false);
  const [customerIdInput, setCustomerIdInput] = useState('');

  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [inquiryError, setInquiryError] = useState<unknown>(null);
  const [paymentError, setPaymentError] = useState<unknown>(null);

  const [inquiryQuote, setInquiryQuote] = useState<BillInquiryResponse | null>(null);
  const [idempotencyKey, setIdempotencyKey] = useState<string>('');
  const [submittedPayment, setSubmittedPayment] = useState<PaymentResponse | null>(null);
  const [submittedCustomerId, setSubmittedCustomerId] = useState<number | null>(null);
  const [copiedRef, setCopiedRef] = useState(false);

  const walletQuery = useQuery({
    queryKey: QUERY_KEYS.wallet,
    queryFn: ({ signal }) => walletApi.getMyWallet(signal),
  });

  const billersQuery = useQuery({
    queryKey: QUERY_KEYS.billers,
    queryFn: ({ signal }) => billerApi.getActiveBillers(signal),
  });

  const activeBillers = useMemo(
    () => (billersQuery.data ?? []).filter((b) => b.isActive),
    [billersQuery.data],
  );

  useEffect(() => {
    if (selectedBillerId === null && activeBillers.length > 0) {
      setSelectedBillerId(activeBillers[0].id);
    }
  }, [activeBillers, selectedBillerId]);

  const selectedBiller = useMemo(
    () => activeBillers.find((b) => b.id === selectedBillerId) ?? null,
    [activeBillers, selectedBillerId],
  );

  const servicesQuery = useQuery({
    queryKey: QUERY_KEYS.billerServices(selectedBillerId ?? 0),
    queryFn: ({ signal }) => billerApi.getBillerServices(selectedBillerId!, signal),
    enabled: selectedBillerId !== null,
  });

  const activeServices = useMemo(
    () => (servicesQuery.data?.services ?? []).filter((s) => s.isActive),
    [servicesQuery.data],
  );

  useEffect(() => {
    if (activeServices.length === 0) {
      setSelectedServiceId(null);
      return;
    }
    const stillValid = activeServices.some((s) => s.id === selectedServiceId);
    if (!stillValid) {
      setSelectedServiceId(activeServices[0].id);
      setInputValues({});
      setFieldErrors({});
      setInquiryError(null);
    }
  }, [activeServices, selectedServiceId]);

  const selectedService = useMemo(
    () => activeServices.find((s) => s.id === selectedServiceId) ?? null,
    [activeServices, selectedServiceId],
  );

  const sortedFields = useMemo(() => {
    if (!selectedService) return [];
    return [...selectedService.inputFields].sort((a, b) => a.displayOrder - b.displayOrder);
  }, [selectedService]);

  const variableAmountRequired = useMemo(
    () => requiresVariableAmount(selectedBiller, selectedService),
    [selectedBiller, selectedService],
  );

  const isBatchOnlyBiller = selectedBiller?.integrationType === 'BATCH_CSV';

  const validPresets = useMemo(() => {
    if (!selectedService) return [];
    return AMOUNT_PRESETS.filter(
      (p) => p >= selectedService.minAmount && p <= selectedService.maxAmount,
    );
  }, [selectedService]);

  const inquiryMutation = useMutation({
    mutationFn: billerApi.inquireBill,
    onSuccess: (quote) => {
      setInquiryQuote(quote);
      setIdempotencyKey(createIdempotencyKey());
      setPaymentError(null);
      setInquiryError(null);
      setStep(2);
    },
    onError: (err) => {
      if (err instanceof ApiError) {
        if (err.validationErrors) {
          setFieldErrors(err.validationErrors);
          if (err.validationErrors.amount) {
            setShowOptionalAmount(true);
          }
          return;
        }
        if (/amount/i.test(err.message)) {
          setShowOptionalAmount(true);
        }
      }
      setInquiryError(err);
    },
  });

  const paymentMutation = useMutation({
    mutationFn: ({
      customerId,
      key,
    }: {
      customerId: number | null;
      key: string;
    }) => {
      if (!selectedService || !inquiryQuote) {
        throw new Error('Missing service or inquiry details');
      }
      const cleanedInputs: Record<string, string> = {};
      for (const field of sortedFields) {
        const val = (inputValues[String(field.id)] ?? '').trim();
        if (val !== '') {
          cleanedInputs[String(field.id)] = val;
        }
      }

      return paymentApi.createPayment(
        {
          serviceId: selectedService.id,
          billAmount: inquiryQuote.billAmount,
          promotionId: null,
          inputValues: cleanedInputs,
          agentId: null,
          customerId: isAgent ? customerId : null,
        },
        key,
      );
    },
    onSuccess: (payment, vars) => {
      setSubmittedPayment(payment);
      setSubmittedCustomerId(vars.customerId);
      setPaymentError(null);
      setStep(3);

      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.wallet });
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.ledger });
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.payments });

      if (payment.status === 'Completed') {
        toast.success('Payment successful');
      } else if (!isTerminalPaymentStatus(payment.status)) {
        toast.info('Your payment is being processed');
      }
    },
    onError: (err) => {
      setPaymentError(err);
    },
  });

  const paymentRef = submittedPayment?.paymentReference ?? '';

  const livePaymentQuery = useQuery({
    queryKey: QUERY_KEYS.paymentDetail(paymentRef),
    queryFn: ({ signal }) => paymentApi.getPaymentByReference(paymentRef, signal),
    enabled: step === 3 && Boolean(paymentRef) && submittedCustomerId === null,
    initialData: submittedPayment ?? undefined,
    refetchInterval: (query) => {
      const current = query.state.data;
      if (!current) return false;
      return isTerminalPaymentStatus(current.status) ? false : 3000;
    },
  });

  const activePayment = livePaymentQuery.data ?? submittedPayment;
  const previousStatusRef = useRef<string | null>(null);

  useEffect(() => {
    if (!activePayment) {
      previousStatusRef.current = null;
      return;
    }
    const prev = previousStatusRef.current;
    if (prev && prev !== activePayment.status) {
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.wallet });
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.ledger });
      void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.payments });

      if (activePayment.status === 'Completed') {
        toast.success('Payment confirmed');
      } else if (
        activePayment.status === 'Failed' ||
        activePayment.status === 'Rejected' ||
        activePayment.status === 'Refunded'
      ) {
        toast.warning(
          `Payment ${getPaymentStatusLabel(activePayment.status).toLowerCase()}`,
        );
      }
    }
    previousStatusRef.current = activePayment.status;
  }, [activePayment, queryClient]);

  const handleSelectBiller = (billerId: number) => {
    if (billerId === selectedBillerId) return;
    setSelectedBillerId(billerId);
    setSelectedServiceId(null);
    setInputValues({});
    setAmountInput('');
    setShowOptionalAmount(false);
    setFieldErrors({});
    setInquiryError(null);
    setInquiryQuote(null);
    if (step !== 1) setStep(1);
  };

  const handleSelectService = (serviceId: number) => {
    if (serviceId === selectedServiceId) return;
    setSelectedServiceId(serviceId);
    setInputValues({});
    setAmountInput('');
    setShowOptionalAmount(false);
    setFieldErrors({});
    setInquiryError(null);
    setInquiryQuote(null);
  };

  const handleInquireSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setInquiryError(null);

    if (!selectedBiller || !selectedService) return;

    const nextErrors: Record<string, string> = {};
    const cleanedValues: Record<string, string> = {};

    for (const field of sortedFields) {
      const key = String(field.id);
      const rawValue = (inputValues[key] ?? '').trim();

      if (field.required && !rawValue) {
        nextErrors[key] = `Please enter ${field.label.toLowerCase()}.`;
        continue;
      }

      if (rawValue && field.validationPattern) {
        try {
          const regex = new RegExp(field.validationPattern);
          if (!regex.test(rawValue)) {
            nextErrors[key] = `Please enter a valid ${field.label.toLowerCase()}.`;
            continue;
          }
        } catch {
          // Ignore malformed server regex
        }
      }

      if (rawValue) {
        cleanedValues[key] = rawValue;
      }
    }

    let parsedAmount: number | undefined;
    const trimmedAmount = amountInput.trim();
    if (variableAmountRequired || trimmedAmount !== '') {
      if (!trimmedAmount) {
        nextErrors.amount = 'Please enter an amount.';
      } else {
        const num = Number(trimmedAmount);
        const minAllowed = Math.max(0.01, selectedService.minAmount);
        const maxAllowed = selectedService.maxAmount;
        if (!Number.isFinite(num) || num < minAllowed) {
          nextErrors.amount = `Minimum amount is EGP ${formatMoneyNumber(minAllowed)}.`;
        } else if (maxAllowed > 0 && num > maxAllowed) {
          nextErrors.amount = `Maximum amount is EGP ${formatMoneyNumber(maxAllowed)}.`;
        } else {
          parsedAmount = Math.round(num * 100) / 100;
        }
      }
    }

    if (isAgent && customerIdInput.trim() !== '') {
      const parsedCust = Number(customerIdInput.trim());
      if (!Number.isInteger(parsedCust) || parsedCust <= 0) {
        nextErrors.customerId = 'Customer ID must be a positive whole number.';
      }
    }

    if (Object.keys(nextErrors).length > 0) {
      setFieldErrors(nextErrors);
      return;
    }

    setFieldErrors({});
    inquiryMutation.mutate({
      billerId: selectedBiller.id,
      serviceId: selectedService.id,
      inputValues: cleanedValues,
      ...(parsedAmount !== undefined ? { amount: parsedAmount } : {}),
    });
  };

  const handleConfirmPayment = () => {
    setPaymentError(null);
    let parsedCustomerId: number | null = null;
    if (isAgent && customerIdInput.trim() !== '') {
      const num = Number(customerIdInput.trim());
      if (!Number.isInteger(num) || num <= 0) {
        setFieldErrors((prev) => ({
          ...prev,
          customerId: 'Customer ID must be a positive whole number.',
        }));
        return;
      }
      parsedCustomerId = num;
    }
    const keyToUse = idempotencyKey || createIdempotencyKey();
    if (!idempotencyKey) setIdempotencyKey(keyToUse);
    paymentMutation.mutate({ customerId: parsedCustomerId, key: keyToUse });
  };

  const handleBackToEdit = () => {
    setPaymentError(null);
    setStep(1);
  };

  const handleStartNewPayment = () => {
    setStep(1);
    setInputValues({});
    setAmountInput('');
    setCustomerIdInput('');
    setFieldErrors({});
    setInquiryError(null);
    setPaymentError(null);
    setInquiryQuote(null);
    setIdempotencyKey('');
    setSubmittedPayment(null);
    setSubmittedCustomerId(null);
    setCopiedRef(false);
  };

  const handleCopyReference = async (reference: string) => {
    try {
      await navigator.clipboard.writeText(reference);
      setCopiedRef(true);
      toast.success('Reference copied');
      setTimeout(() => setCopiedRef(false), 2000);
    } catch {
      toast.error('Could not copy reference');
    }
  };

  const currency = inquiryQuote?.currency || walletQuery.data?.currency || 'EGP';
  const payingOwnWallet = !isAgent || customerIdInput.trim() === '';
  const exceedsAvailableBalance =
    payingOwnWallet &&
    inquiryQuote !== null &&
    walletQuery.data !== undefined &&
    inquiryQuote.totalAmount > walletQuery.data.availableBalance;

  const enteredPrimaryIdentifier = useMemo(() => {
    if (sortedFields.length === 0) return null;
    const firstVal = (inputValues[String(sortedFields[0].id)] ?? '').trim();
    return firstVal || null;
  }, [sortedFields, inputValues]);

  return (
    <div className="max-w-2xl mx-auto space-y-6">
      {/* Page Header + Available Balance Chip */}
      <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
        <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
          Pay Bills
        </h1>

        <div className="inline-flex items-center justify-between sm:justify-start gap-2.5 rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-3.5 py-2 shadow-[var(--shadow-card)] shrink-0">
          <div className="flex items-center gap-1.5 text-xs text-[var(--color-ink-muted)]">
            <Wallet className="h-3.5 w-3.5 text-[var(--color-brand-accent)]" aria-hidden="true" />
            <span>Balance</span>
          </div>
          {walletQuery.isLoading ? (
            <span className="h-4 w-20 rounded bg-[var(--color-bg-subtle)] animate-pulse" />
          ) : (
            <MoneyAmount
              amount={walletQuery.data?.availableBalance ?? 0}
              currency={walletQuery.data?.currency || 'EGP'}
              size="md"
            />
          )}
        </div>
      </div>

      {/* Minimal 3-Step Indicator */}
      <ol className="grid grid-cols-3 gap-2 rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-4 py-3">
        {[
          { num: 1, label: 'Details' },
          { num: 2, label: 'Review' },
          { num: 3, label: 'Receipt' },
        ].map((item, index) => {
          const isCurrent = step === item.num;
          const isCompleted = step > item.num;
          return (
            <li key={item.num} className="flex items-center gap-2 min-w-0">
              <span
                className={cn(
                  'flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold font-money transition-colors',
                  isCompleted
                    ? 'bg-[var(--color-status-completed-bg)] text-[var(--color-status-completed-fg)] border border-[var(--color-status-completed-bdr)]'
                    : isCurrent
                      ? 'bg-[var(--color-brand-accent)] text-white'
                      : 'bg-[var(--color-bg-subtle)] text-[var(--color-ink-muted)]',
                )}
              >
                {isCompleted ? <Check className="h-3.5 w-3.5" /> : item.num}
              </span>
              <span
                className={cn(
                  'truncate text-xs sm:text-[13px] font-medium',
                  isCurrent || isCompleted
                    ? 'text-[var(--color-ink-primary)]'
                    : 'text-[var(--color-ink-muted)]',
                )}
              >
                {item.label}
              </span>
              {index < 2 && (
                <span
                  className="hidden sm:inline text-[var(--color-ink-muted)] ml-auto pr-2"
                  aria-hidden="true"
                >
                  →
                </span>
              )}
            </li>
          );
        })}
      </ol>

      {/* STEP 1: CHOOSE PROVIDER & DETAILS */}
      {step === 1 && (
        <Card>
          <CardContent className="pt-6 space-y-6">
            {billersQuery.isLoading ? (
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 animate-pulse">
                {[1, 2, 3].map((i) => (
                  <div key={i} className="h-20 rounded-xl bg-[var(--color-bg-subtle)]" />
                ))}
              </div>
            ) : billersQuery.isError ? (
              <div className="space-y-3">
                <ErrorBanner error={billersQuery.error} />
                <Button
                  variant="outline"
                  size="sm"
                  onClick={() => void billersQuery.refetch()}
                  leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
                >
                  Try again
                </Button>
              </div>
            ) : activeBillers.length === 0 ? (
              <div className="rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-6 text-center">
                <p className="text-sm font-medium text-[var(--color-ink-primary)]">
                  No billers available right now
                </p>
              </div>
            ) : (
              <>
                {/* Clean Biller Selector (Zero technical protocols) */}
                <div className="space-y-2.5">
                  <label className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                    Select provider
                  </label>
                  <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                    {activeBillers.map((biller) => {
                      const isSelected = biller.id === selectedBillerId;
                      const { Icon, subtitle } = getBillerVisual(biller);
                      return (
                        <button
                          key={biller.id}
                          type="button"
                          onClick={() => handleSelectBiller(biller.id)}
                          className={cn(
                            'flex items-center gap-3 rounded-xl border p-3.5 text-left transition-all cursor-pointer',
                            isSelected
                              ? 'bg-[var(--color-brand-accent-subtle)] border-[var(--color-brand-accent)] ring-2 ring-[var(--color-brand-accent)]/15'
                              : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)] hover:bg-[var(--color-bg-surface)]',
                          )}
                        >
                          <span
                            className={cn(
                              'flex h-9 w-9 shrink-0 items-center justify-center rounded-lg',
                              isSelected
                                ? 'bg-[var(--color-brand-accent)] text-white'
                                : 'bg-[var(--color-bg-surface)] text-[var(--color-ink-secondary)] border border-[var(--color-border-hairline)]',
                            )}
                          >
                            <Icon className="h-4 w-4" aria-hidden="true" />
                          </span>
                          <div className="min-w-0">
                            <p
                              className={cn(
                                'text-sm font-semibold truncate',
                                isSelected
                                  ? 'text-[var(--color-brand-accent)]'
                                  : 'text-[var(--color-ink-primary)]',
                              )}
                            >
                              {biller.name}
                            </p>
                            <p className="text-xs text-[var(--color-ink-muted)] truncate">
                              {subtitle}
                            </p>
                          </div>
                        </button>
                      );
                    })}
                  </div>
                </div>

                {/* Services & Dynamic Inputs */}
                {servicesQuery.isLoading ? (
                  <div className="space-y-3 animate-pulse">
                    <div className="h-10 w-full rounded-lg bg-[var(--color-bg-subtle)]" />
                    <div className="h-10 w-full rounded-lg bg-[var(--color-bg-subtle)]" />
                  </div>
                ) : servicesQuery.isError ? (
                  <ErrorBanner error={servicesQuery.error} />
                ) : isBatchOnlyBiller ? (
                  <ErrorBanner
                    tone="warning"
                    title="Online payment unavailable"
                    description={`${selectedBiller?.name ?? 'This provider'} is currently unavailable for instant online payment.`}
                  />
                ) : activeServices.length === 0 ? (
                  <p className="text-xs text-[var(--color-ink-secondary)] text-center py-4">
                    No services available for {selectedBiller?.name}.
                  </p>
                ) : (
                  <form onSubmit={handleInquireSubmit} noValidate className="space-y-5">
                    {inquiryError !== null && <ErrorBanner error={inquiryError} />}

                    {/* Only show service picker when a biller has multiple services */}
                    {activeServices.length > 1 && (
                      <div className="space-y-2">
                        <label className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                          Service
                        </label>
                        <div className="flex flex-wrap gap-2">
                          {activeServices.map((service) => {
                            const isSelected = service.id === selectedServiceId;
                            return (
                              <button
                                key={service.id}
                                type="button"
                                onClick={() => handleSelectService(service.id)}
                                className={cn(
                                  'rounded-lg border px-3.5 py-2 text-xs font-medium transition-colors cursor-pointer',
                                  isSelected
                                    ? 'bg-[var(--color-bg-surface)] border-[var(--color-brand-accent)] text-[var(--color-brand-accent)]'
                                    : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)] hover:border-[var(--color-border-strong)]',
                                )}
                              >
                                {service.name}
                              </button>
                            );
                          })}
                        </div>
                      </div>
                    )}

                    {/* Dynamic Account / Meter / Mobile Fields */}
                    {sortedFields.length > 0 && (
                      <div className="space-y-4">
                        {sortedFields.map((field) => {
                          const key = String(field.id);
                          const dt = field.dataType.toUpperCase();
                          const inputMode =
                            dt.includes('PHONE') || dt.includes('TEL')
                              ? 'tel'
                              : dt.includes('NUM') || dt.includes('INT')
                                ? 'numeric'
                                : 'text';

                          return (
                            <Input
                              key={field.id}
                              label={
                                field.required ? field.label : `${field.label} (optional)`
                              }
                              type="text"
                              inputMode={inputMode}
                              monospace
                              placeholder={getInputPlaceholder(
                                field,
                                selectedBiller?.code ?? '',
                              )}
                              value={inputValues[key] ?? ''}
                              onChange={(e) => {
                                const nextVal = e.target.value;
                                setInputValues((prev) => ({ ...prev, [key]: nextVal }));
                                if (fieldErrors[key]) {
                                  setFieldErrors((prev) => ({ ...prev, [key]: '' }));
                                }
                              }}
                              error={fieldErrors[key]}
                            />
                          );
                        })}
                      </div>
                    )}

                    {/* Amount Input (only when variable recharge is required or requested) */}
                    {variableAmountRequired ? (
                      <div className="space-y-2.5">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <span className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                            Amount
                          </span>
                          {validPresets.length > 0 && (
                            <div className="flex flex-wrap gap-1.5">
                              {validPresets.map((preset) => {
                                const active =
                                  Number(amountInput) === preset && amountInput.trim() !== '';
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
                                      'rounded-md border px-2.5 py-1 text-xs font-money transition-colors cursor-pointer',
                                      active
                                        ? 'bg-[var(--color-brand-accent-subtle)] border-[var(--color-brand-accent)] text-[var(--color-brand-accent)]'
                                        : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)] hover:border-[var(--color-border-strong)]',
                                    )}
                                  >
                                    {preset} EGP
                                  </button>
                                );
                              })}
                            </div>
                          )}
                        </div>

                        <Input
                          aria-label="Amount"
                          currencyPrefix="EGP"
                          type="number"
                          inputMode="decimal"
                          step="0.01"
                          min={
                            selectedService
                              ? String(Math.max(0.01, selectedService.minAmount))
                              : '0.01'
                          }
                          max={selectedService ? String(selectedService.maxAmount) : undefined}
                          placeholder="100.00"
                          value={amountInput}
                          onChange={(e) => {
                            setAmountInput(e.target.value);
                            if (fieldErrors.amount) {
                              setFieldErrors((prev) => ({ ...prev, amount: '' }));
                            }
                          }}
                          error={fieldErrors.amount}
                          helperText={
                            selectedService
                              ? `EGP ${formatMoneyNumber(selectedService.minAmount)} – EGP ${formatMoneyNumber(selectedService.maxAmount)}`
                              : undefined
                          }
                        />
                      </div>
                    ) : showOptionalAmount ? (
                      <Input
                        label="Amount"
                        currencyPrefix="EGP"
                        type="number"
                        inputMode="decimal"
                        step="0.01"
                        placeholder="0.00"
                        value={amountInput}
                        onChange={(e) => {
                          setAmountInput(e.target.value);
                          if (fieldErrors.amount) {
                            setFieldErrors((prev) => ({ ...prev, amount: '' }));
                          }
                        }}
                        error={fieldErrors.amount}
                      />
                    ) : null}

                    {/* AGENT-ONLY Customer ID */}
                    {isAgent && (
                      <Input
                        label="Customer ID (optional)"
                        type="text"
                        inputMode="numeric"
                        monospace
                        placeholder="Leave blank to pay from your own wallet"
                        value={customerIdInput}
                        onChange={(e) => {
                          setCustomerIdInput(e.target.value);
                          if (fieldErrors.customerId) {
                            setFieldErrors((prev) => ({ ...prev, customerId: '' }));
                          }
                        }}
                        error={fieldErrors.customerId}
                      />
                    )}

                    <Button
                      type="submit"
                      variant="primary"
                      size="lg"
                      fullWidth
                      loading={inquiryMutation.isPending}
                      rightIcon={<ArrowRight className="h-4 w-4" />}
                    >
                      Continue
                    </Button>
                  </form>
                )}
              </>
            )}
          </CardContent>
        </Card>
      )}

      {/* STEP 2: REVIEW BILL & FEE */}
      {step === 2 && inquiryQuote && (
        <Card elevated>
          <CardHeader className="border-b border-[var(--color-border-hairline)]">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <CardTitle className="text-lg">Review Payment</CardTitle>
              {inquiryQuote.promotionApplied && (
                <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--color-status-completed-bdr)] bg-[var(--color-status-completed-bg)] px-2.5 py-0.5 text-xs font-medium text-[var(--color-status-completed-fg)]">
                  <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                  Zero Fee
                </span>
              )}
            </div>
            <CardDescription>
              Check the details below before confirming.
            </CardDescription>
          </CardHeader>

          <CardContent className="pt-5 space-y-5">
            {paymentError !== null && <ErrorBanner error={paymentError} />}

            {exceedsAvailableBalance && (
              <ErrorBanner
                tone="warning"
                title="Insufficient balance"
                description={`You need ${currency} ${formatMoneyNumber(inquiryQuote.totalAmount)}, but your available balance is ${currency} ${formatMoneyNumber(walletQuery.data?.availableBalance ?? 0)}.`}
              />
            )}

            <div className="rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-4 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                <span className="text-[var(--color-ink-secondary)]">Provider</span>
                <span className="font-medium text-[var(--color-ink-primary)]">
                  {selectedBiller?.name ?? inquiryQuote.billerCode}
                </span>
              </div>

              {inquiryQuote.customerName && (
                <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Name</span>
                  <span className="font-medium text-[var(--color-ink-primary)]">
                    {inquiryQuote.customerName}
                  </span>
                </div>
              )}

              {(inquiryQuote.billerReference || enteredPrimaryIdentifier) && (
                <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Account</span>
                  <span className="font-money text-xs text-[var(--color-ink-primary)]">
                    {inquiryQuote.billerReference || enteredPrimaryIdentifier}
                  </span>
                </div>
              )}

              {isAgent && customerIdInput.trim() !== '' && (
                <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Customer</span>
                  <span className="font-money text-xs font-medium text-[var(--color-brand-accent)]">
                    #{customerIdInput.trim()}
                  </span>
                </div>
              )}

              <div className="border-t border-[var(--color-border-hairline)] pt-3 space-y-2">
                <div className="flex items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Bill Amount</span>
                  <MoneyAmount amount={inquiryQuote.billAmount} currency={currency} />
                </div>

                <div className="flex items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Fee</span>
                  <MoneyAmount
                    amount={inquiryQuote.feeAmount}
                    currency={currency}
                    tone={inquiryQuote.promotionApplied ? 'credit' : 'default'}
                  />
                </div>
              </div>

              <div className="border-t border-[var(--color-border-hairline)] pt-3 flex items-baseline justify-between gap-2">
                <span className="text-sm font-semibold text-[var(--color-ink-primary)]">
                  Total
                </span>
                <MoneyAmount
                  amount={inquiryQuote.totalAmount}
                  currency={currency}
                  size="lg"
                />
              </div>
            </div>

            {exceedsAvailableBalance && (
              <div className="flex justify-end">
                <Link
                  to="/dashboard"
                  className="text-xs font-medium text-[var(--color-brand-accent)] hover:text-[var(--color-brand-accent-hover)]"
                >
                  Add funds to wallet →
                </Link>
              </div>
            )}

            <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between">
              <Button
                variant="outline"
                onClick={handleBackToEdit}
                disabled={paymentMutation.isPending}
                leftIcon={<ArrowLeft className="h-4 w-4" />}
              >
                Back
              </Button>

              <Button
                variant="primary"
                size="lg"
                onClick={handleConfirmPayment}
                loading={paymentMutation.isPending}
              >
                Pay {currency} {formatMoneyNumber(inquiryQuote.totalAmount)}
              </Button>
            </div>
          </CardContent>
        </Card>
      )}

      {/* STEP 3: RECEIPT */}
      {step === 3 && activePayment && (
        <Card elevated>
          <CardHeader className="border-b border-[var(--color-border-hairline)]">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="space-y-0.5">
                <CardTitle className="text-lg">
                  {activePayment.status === 'Completed'
                    ? 'Payment Confirmed'
                    : !isTerminalPaymentStatus(activePayment.status)
                      ? 'Payment Processing'
                      : 'Payment Summary'}
                </CardTitle>
                <CardDescription>
                  {formatDateTime(activePayment.createdAt)}
                </CardDescription>
              </div>
              <StatusBadge status={activePayment.status} />
            </div>
          </CardHeader>

          <CardContent className="pt-5 space-y-5">
            {/* Calm Processing Notice (when awaiting provider confirmation) */}
            {!isTerminalPaymentStatus(activePayment.status) && (
              <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl border border-[var(--color-brand-accent-border)] bg-[var(--color-brand-accent-subtle)] px-4 py-3">
                <p className="text-xs font-medium text-[var(--color-brand-accent)]">
                  Confirming your payment with {selectedBiller?.name ?? 'the provider'}…
                </p>
                {submittedCustomerId === null && (
                  <Button
                    variant="outline"
                    size="sm"
                    onClick={() => void livePaymentQuery.refetch()}
                    loading={livePaymentQuery.isFetching}
                    leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
                  >
                    Refresh
                  </Button>
                )}
              </div>
            )}

            {/* Financial Summary */}
            <div className="rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-4 space-y-2.5">
              {selectedBiller && (
                <div className="flex items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Provider</span>
                  <span className="font-medium text-[var(--color-ink-primary)]">
                    {selectedBiller.name}
                  </span>
                </div>
              )}

              <div className="flex items-center justify-between gap-2 text-sm">
                <span className="text-[var(--color-ink-secondary)]">Bill Amount</span>
                <MoneyAmount amount={activePayment.amount} currency={currency} />
              </div>

              <div className="flex items-center justify-between gap-2 text-sm">
                <span className="text-[var(--color-ink-secondary)]">Fee</span>
                <MoneyAmount amount={activePayment.fee} currency={currency} />
              </div>

              <div className="border-t border-[var(--color-border-hairline)] pt-2.5 flex items-baseline justify-between gap-2">
                <span className="text-sm font-semibold text-[var(--color-ink-primary)]">
                  Total Paid
                </span>
                <MoneyAmount amount={activePayment.totalAmount} currency={currency} size="lg" />
              </div>
            </div>

            {/* Compact Copyable Receipt Reference */}
            <div className="flex items-center justify-between gap-3 rounded-xl border border-[var(--color-border-hairline)] px-4 py-3">
              <div className="min-w-0">
                <p className="text-[11px] text-[var(--color-ink-muted)]">Receipt Reference</p>
                <p className="font-money text-xs text-[var(--color-ink-primary)] break-all">
                  {activePayment.paymentReference}
                </p>
              </div>
              <Button
                variant="outline"
                size="sm"
                onClick={() => void handleCopyReference(activePayment.paymentReference)}
                leftIcon={
                  copiedRef ? (
                    <Check className="h-3.5 w-3.5 text-[var(--color-status-completed-fg)]" />
                  ) : (
                    <Copy className="h-3.5 w-3.5" />
                  )
                }
                className="shrink-0"
              >
                {copiedRef ? 'Copied' : 'Copy'}
              </Button>
            </div>

            <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between pt-1">
              <Button variant="outline" onClick={() => navigate('/payments')}>
                View Payments
              </Button>
              <Button variant="primary" onClick={handleStartNewPayment}>
                Pay Another Bill
              </Button>
            </div>
          </CardContent>
        </Card>
      )}
    </div>
  );
}
