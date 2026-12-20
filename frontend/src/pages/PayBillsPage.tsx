import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  ArrowLeft,
  ArrowRight,
  Check,
  CheckCircle2,
  Clock,
  Copy,
  RefreshCw,
  ShieldCheck,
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
  formatServiceCategory,
  getIntegrationModeLabel,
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

  // Wallet balance chip
  const walletQuery = useQuery({
    queryKey: QUERY_KEYS.wallet,
    queryFn: ({ signal }) => walletApi.getMyWallet(signal),
  });

  // Active billers catalog
  const billersQuery = useQuery({
    queryKey: QUERY_KEYS.billers,
    queryFn: ({ signal }) => billerApi.getActiveBillers(signal),
  });

  const activeBillers = useMemo(
    () => (billersQuery.data ?? []).filter((b) => b.isActive),
    [billersQuery.data],
  );

  // Auto-select first active biller once loaded
  useEffect(() => {
    if (selectedBillerId === null && activeBillers.length > 0) {
      setSelectedBillerId(activeBillers[0].id);
    }
  }, [activeBillers, selectedBillerId]);

  const selectedBiller = useMemo(
    () => activeBillers.find((b) => b.id === selectedBillerId) ?? null,
    [activeBillers, selectedBillerId],
  );

  // Services for selected biller
  const servicesQuery = useQuery({
    queryKey: QUERY_KEYS.billerServices(selectedBillerId ?? 0),
    queryFn: ({ signal }) => billerApi.getBillerServices(selectedBillerId!, signal),
    enabled: selectedBillerId !== null,
  });

  const activeServices = useMemo(
    () => (servicesQuery.data?.services ?? []).filter((s) => s.isActive),
    [servicesQuery.data],
  );

  // Auto-select first active service when biller changes or services load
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

  // Step 1 -> Step 2: Bill Inquiry Mutation
  const inquiryMutation = useMutation({
    mutationFn: billerApi.inquireBill,
    onSuccess: (quote) => {
      setInquiryQuote(quote);
      // Lock a fresh Idempotency-Key for this verified quote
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

  // Step 2 -> Step 3: Create Payment Mutation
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
        toast.success('Payment completed');
      } else if (!isTerminalPaymentStatus(payment.status)) {
        toast.info('Payment sent to biller — awaiting confirmation');
      }
    },
    onError: (err) => {
      setPaymentError(err);
    },
  });

  // Step 3: Live 3-second polling while payment is non-terminal (SentToBiller / FundsHeld / Initiated)
  const paymentRef = submittedPayment?.paymentReference ?? '';
  const shouldPollOwnPayment =
    step === 3 &&
    Boolean(paymentRef) &&
    submittedPayment !== null &&
    !isTerminalPaymentStatus(submittedPayment.status) &&
    submittedCustomerId === null;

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
        toast.success('Biller confirmed your payment');
      } else if (
        activePayment.status === 'Failed' ||
        activePayment.status === 'Rejected' ||
        activePayment.status === 'Refunded'
      ) {
        toast.warning(`Payment status updated: ${activePayment.status}`);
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
          // Ignore malformed server regex so client never crashes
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
          nextErrors.amount = `Minimum amount for this service is EGP ${formatMoneyNumber(minAllowed)}.`;
        } else if (maxAllowed > 0 && num > maxAllowed) {
          nextErrors.amount = `Maximum amount for this service is EGP ${formatMoneyNumber(maxAllowed)}.`;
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
      toast.success('Payment reference copied');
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
    <div className="space-y-6">
      {/* Page Header + Available Wallet Balance Chip */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1 min-w-0">
          <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
            Pay Bills
          </h1>
          <p className="text-sm text-[var(--color-ink-secondary)]">
            Select a provider, preview your verified bill and fee breakdown, and settle securely.
          </p>
        </div>

        <div className="inline-flex items-center justify-between sm:justify-start gap-3 rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-4 py-2.5 shadow-[var(--shadow-card)] shrink-0">
          <div className="flex items-center gap-2 text-xs text-[var(--color-ink-muted)]">
            <Wallet className="h-3.5 w-3.5 text-[var(--color-brand-accent)]" aria-hidden="true" />
            <span className="font-semibold uppercase tracking-[0.05em]">Available</span>
          </div>
          {walletQuery.isLoading ? (
            <span className="h-4 w-24 rounded bg-[var(--color-bg-subtle)] animate-pulse" />
          ) : (
            <MoneyAmount
              amount={walletQuery.data?.availableBalance ?? 0}
              currency={walletQuery.data?.currency || 'EGP'}
              size="md"
            />
          )}
        </div>
      </div>

      {/* 3-Step Progress Indicator (Responsive at 390px) */}
      <Card className="px-4 py-3 sm:px-6">
        <ol className="grid grid-cols-3 gap-2 sm:flex sm:items-center sm:gap-4">
          {[
            { num: 1, title: 'Biller & Details', mobile: 'Details' },
            { num: 2, title: 'Bill & Fee Preview', mobile: 'Preview' },
            { num: 3, title: 'Receipt & Status', mobile: 'Receipt' },
          ].map((item, index) => {
            const isCurrent = step === item.num;
            const isCompleted = step > item.num;
            return (
              <li
                key={item.num}
                className="flex items-center gap-2 sm:gap-3 min-w-0"
              >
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
                  <span className="sm:hidden">{item.mobile}</span>
                  <span className="hidden sm:inline">{item.title}</span>
                </span>
                {index < 2 && (
                  <span
                    className="hidden sm:inline text-[var(--color-ink-muted)] pl-1"
                    aria-hidden="true"
                  >
                    →
                  </span>
                )}
              </li>
            );
          })}
        </ol>
      </Card>

      {/* STEP 1: SELECT BILLER, SERVICE & DYNAMIC FIELDS */}
      {step === 1 && (
        <div className="grid grid-cols-1 gap-6 lg:grid-cols-12 items-start">
          <Card className="lg:col-span-8">
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <CardTitle>1. Choose Provider &amp; Enter Account Details</CardTitle>
              <CardDescription>
                Select a biller below to load its services and required subscriber fields.
              </CardDescription>
            </CardHeader>

            <CardContent className="pt-5 space-y-6">
              {billersQuery.isLoading ? (
                <div className="grid grid-cols-1 sm:grid-cols-3 gap-3 animate-pulse">
                  {[1, 2, 3].map((i) => (
                    <div key={i} className="h-24 rounded-xl bg-[var(--color-bg-subtle)]" />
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
                    Retry loading billers
                  </Button>
                </div>
              ) : activeBillers.length === 0 ? (
                <div className="rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-6 text-center space-y-1">
                  <p className="text-sm font-medium text-[var(--color-ink-primary)]">
                    No active billers available
                  </p>
                  <p className="text-xs text-[var(--color-ink-secondary)]">
                    Please check back shortly once billing providers are enabled.
                  </p>
                </div>
              ) : (
                <>
                  {/* Biller Cards */}
                  <div className="space-y-2">
                    <label className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                      Billing provider
                    </label>
                    <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                      {activeBillers.map((biller) => {
                        const isSelected = biller.id === selectedBillerId;
                        return (
                          <button
                            key={biller.id}
                            type="button"
                            onClick={() => handleSelectBiller(biller.id)}
                            className={cn(
                              'flex flex-col items-start gap-1.5 rounded-xl border p-3.5 text-left transition-all cursor-pointer',
                              isSelected
                                ? 'bg-[var(--color-brand-accent-subtle)] border-[var(--color-brand-accent)] ring-2 ring-[var(--color-brand-accent)]/15'
                                : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)] hover:bg-[var(--color-bg-surface)]',
                            )}
                          >
                            <div className="flex w-full items-center justify-between gap-2">
                              <span
                                className={cn(
                                  'text-sm font-semibold truncate',
                                  isSelected
                                    ? 'text-[var(--color-brand-accent)]'
                                    : 'text-[var(--color-ink-primary)]',
                                )}
                              >
                                {biller.name}
                              </span>
                              {biller.integrationType === 'ASYNC_REST' && (
                                <Clock
                                  className="h-3.5 w-3.5 shrink-0 text-[var(--color-brand-accent)]"
                                  aria-hidden="true"
                                />
                              )}
                            </div>
                            <span className="text-[11px] text-[var(--color-ink-secondary)]">
                              {getIntegrationModeLabel(biller.integrationType)}
                            </span>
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
                      title="Online inquiry unavailable for batch-only provider"
                      description={`${selectedBiller?.name ?? 'This provider'} settles via scheduled batch files and does not support real-time bill inquiry.`}
                    />
                  ) : activeServices.length === 0 ? (
                    <div className="rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-5 text-center">
                      <p className="text-xs text-[var(--color-ink-secondary)]">
                        No active services are configured for {selectedBiller?.name}.
                      </p>
                    </div>
                  ) : (
                    <form onSubmit={handleInquireSubmit} noValidate className="space-y-5">
                      {inquiryError !== null && <ErrorBanner error={inquiryError} />}

                      {/* Service Selector (shown cleanly as pills when > 1 service, or summary badge when 1) */}
                      <div className="space-y-2">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <label className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                            Service
                          </label>
                          {selectedService && (
                            <span className="text-xs text-[var(--color-ink-muted)] font-money">
                              Limits: EGP {formatMoneyNumber(selectedService.minAmount)} –{' '}
                              {formatMoneyNumber(selectedService.maxAmount)}
                            </span>
                          )}
                        </div>

                        <div className="flex flex-wrap gap-2">
                          {activeServices.map((service) => {
                            const isSelected = service.id === selectedServiceId;
                            return (
                              <button
                                key={service.id}
                                type="button"
                                onClick={() => handleSelectService(service.id)}
                                className={cn(
                                  'inline-flex items-center gap-2 rounded-lg border px-3.5 py-2 text-xs font-medium transition-colors cursor-pointer',
                                  isSelected
                                    ? 'bg-[var(--color-bg-surface)] border-[var(--color-brand-accent)] text-[var(--color-brand-accent)] shadow-2xs'
                                    : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)] hover:border-[var(--color-border-strong)]',
                                )}
                              >
                                <span>{service.name}</span>
                                <span className="rounded bg-[var(--color-bg-subtle)] px-1.5 py-0.5 text-[10px] text-[var(--color-ink-muted)]">
                                  {formatServiceCategory(service.category)}
                                </span>
                              </button>
                            );
                          })}
                        </div>
                      </div>

                      {/* Dynamic Input Fields sorted by displayOrder */}
                      {sortedFields.length > 0 && (
                        <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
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

                      {/* Variable Amount Input (Required for TopUpNet/Telecom, optional toggle otherwise) */}
                      {variableAmountRequired ? (
                        <div className="space-y-2.5">
                          <div className="flex flex-wrap items-center justify-between gap-2">
                            <span className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                              Recharge amount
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
                                        'rounded-md border px-2 py-0.5 text-xs font-money transition-colors cursor-pointer',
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
                            aria-label="Recharge amount"
                            currencyPrefix="EGP"
                            type="number"
                            inputMode="decimal"
                            step="0.01"
                            min={selectedService ? String(Math.max(0.01, selectedService.minAmount)) : '0.01'}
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
                                ? `Allowed range: EGP ${formatMoneyNumber(selectedService.minAmount)} to EGP ${formatMoneyNumber(selectedService.maxAmount)}.`
                                : undefined
                            }
                          />
                        </div>
                      ) : showOptionalAmount ? (
                        <Input
                          label="Custom amount (optional)"
                          currencyPrefix="EGP"
                          type="number"
                          inputMode="decimal"
                          step="0.01"
                          placeholder="Leave blank to fetch current invoice balance"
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

                      {/* AGENT-ONLY On-Behalf Payment Option */}
                      {isAgent && (
                        <div className="rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-4 space-y-3">
                          <div className="space-y-0.5">
                            <p className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                              Agent Kiosk Option — Pay on behalf of customer
                            </p>
                            <p className="text-xs text-[var(--color-ink-secondary)]">
                              Enter a Customer ID to debit their wallet, or leave blank to pay from your own agent wallet.
                            </p>
                          </div>
                          <Input
                            label="Customer ID (optional)"
                            type="text"
                            inputMode="numeric"
                            monospace
                            placeholder="Leave blank for self-payment"
                            value={customerIdInput}
                            onChange={(e) => {
                              setCustomerIdInput(e.target.value);
                              if (fieldErrors.customerId) {
                                setFieldErrors((prev) => ({ ...prev, customerId: '' }));
                              }
                            }}
                            error={fieldErrors.customerId}
                          />
                        </div>
                      )}

                      <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between pt-2">
                        <p className="text-xs text-[var(--color-ink-muted)]">
                          No funds are held during bill inquiry.
                        </p>
                        <Button
                          type="submit"
                          variant="secondary"
                          size="lg"
                          loading={inquiryMutation.isPending}
                          rightIcon={<ArrowRight className="h-4 w-4" />}
                        >
                          Check Bill &amp; Preview Fee
                        </Button>
                      </div>
                    </form>
                  )}
                </>
              )}
            </CardContent>
          </Card>

          {/* Right Explainer Column */}
          <Card className="lg:col-span-4 p-5 space-y-4">
            <h2 className="text-sm font-semibold text-[var(--color-ink-primary)]">
              How PayLink protects your payment
            </h2>
            <ul className="space-y-3.5 text-xs text-[var(--color-ink-secondary)] leading-relaxed">
              <li className="flex items-start gap-2.5">
                <Zap className="mt-0.5 h-4 w-4 shrink-0 text-[var(--color-brand-accent)]" aria-hidden="true" />
                <span>
                  <strong className="text-[var(--color-ink-primary)] font-medium">
                    Upfront fee quote:
                  </strong>{' '}
                  See the exact bill balance, service fee, and any active zero-fee promotion before authorizing payment.
                </span>
              </li>
              <li className="flex items-start gap-2.5">
                <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-[var(--color-brand-accent)]" aria-hidden="true" />
                <span>
                  <strong className="text-[var(--color-ink-primary)] font-medium">
                    Duplicate-charge safeguard:
                  </strong>{' '}
                  Every payment confirmation carries a unique transaction lock so accidental double-clicks never charge you twice.
                </span>
              </li>
              <li className="flex items-start gap-2.5">
                <Clock className="mt-0.5 h-4 w-4 shrink-0 text-[var(--color-brand-accent)]" aria-hidden="true" />
                <span>
                  <strong className="text-[var(--color-ink-primary)] font-medium">
                    In-flight hold safety:
                  </strong>{' '}
                  For asynchronous mobile top-ups, funds are held safely until the telecom provider confirms delivery.
                </span>
              </li>
            </ul>
          </Card>
        </div>
      )}

      {/* STEP 2: BILL INQUIRY & FEE PREVIEW */}
      {step === 2 && inquiryQuote && (
        <div className="max-w-2xl mx-auto">
          <Card elevated>
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="space-y-1">
                  <CardTitle className="text-lg">2. Review Bill &amp; Fee Summary</CardTitle>
                  <CardDescription>
                    Confirm the verified subscriber details and total wallet debit below.
                  </CardDescription>
                </div>

                {inquiryQuote.promotionApplied && (
                  <span className="inline-flex items-center gap-1.5 rounded-full border border-[var(--color-status-completed-bdr)] bg-[var(--color-status-completed-bg)] px-3 py-1 text-xs font-medium text-[var(--color-status-completed-fg)]">
                    <Sparkles className="h-3.5 w-3.5" aria-hidden="true" />
                    Zero-Fee Promotion Applied
                  </span>
                )}
              </div>
            </CardHeader>

            <CardContent className="pt-5 space-y-5">
              {paymentError !== null && <ErrorBanner error={paymentError} />}

              {exceedsAvailableBalance && (
                <ErrorBanner
                  tone="warning"
                  tag="Low Balance"
                  title="Total exceeds your available balance"
                  description={`This payment requires ${currency} ${formatMoneyNumber(inquiryQuote.totalAmount)}, while your spendable balance is ${currency} ${formatMoneyNumber(walletQuery.data?.availableBalance ?? 0)}. Please top up your wallet before confirming.`}
                />
              )}

              {/* Subscriber & Service Details */}
              <div className="rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-4 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Provider &amp; Service</span>
                  <span className="font-medium text-[var(--color-ink-primary)]">
                    {selectedBiller?.name ?? inquiryQuote.billerCode}
                    {selectedService ? ` • ${selectedService.name}` : ''}
                  </span>
                </div>

                {inquiryQuote.customerName && (
                  <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                    <span className="text-[var(--color-ink-secondary)]">Subscriber Name</span>
                    <span className="font-medium text-[var(--color-ink-primary)]">
                      {inquiryQuote.customerName}
                    </span>
                  </div>
                )}

                {(inquiryQuote.billerReference || enteredPrimaryIdentifier) && (
                  <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                    <span className="text-[var(--color-ink-secondary)]">Account / Reference</span>
                    <span className="font-money text-xs text-[var(--color-ink-primary)]">
                      {inquiryQuote.billerReference || enteredPrimaryIdentifier}
                    </span>
                  </div>
                )}

                {isAgent && customerIdInput.trim() !== '' && (
                  <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                    <span className="text-[var(--color-ink-secondary)]">Debiting Customer Wallet</span>
                    <span className="font-money text-xs font-medium text-[var(--color-brand-accent)]">
                      Customer #{customerIdInput.trim()}
                    </span>
                  </div>
                )}

                <div className="border-t border-[var(--color-border-hairline)] pt-3 space-y-2.5">
                  <div className="flex items-center justify-between gap-2 text-sm">
                    <span className="text-[var(--color-ink-secondary)]">Bill Amount</span>
                    <MoneyAmount amount={inquiryQuote.billAmount} currency={currency} />
                  </div>

                  <div className="flex items-center justify-between gap-2 text-sm">
                    <span className="text-[var(--color-ink-secondary)]">Service Fee</span>
                    <div className="flex items-center gap-2">
                      {inquiryQuote.promotionApplied && (
                        <span className="text-[11px] font-medium text-[var(--color-status-completed-fg)]">
                          Waived
                        </span>
                      )}
                      <MoneyAmount
                        amount={inquiryQuote.feeAmount}
                        currency={currency}
                        tone={inquiryQuote.promotionApplied ? 'credit' : 'default'}
                      />
                    </div>
                  </div>
                </div>

                <div className="border-t border-[var(--color-border-hairline)] pt-3 flex items-baseline justify-between gap-2">
                  <span className="text-sm font-semibold text-[var(--color-ink-primary)]">
                    Total Wallet Debit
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
                    Go to Wallet &amp; Top Up →
                  </Link>
                </div>
              )}

              <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between pt-1">
                <Button
                  variant="outline"
                  onClick={handleBackToEdit}
                  disabled={paymentMutation.isPending}
                  leftIcon={<ArrowLeft className="h-4 w-4" />}
                >
                  Edit Details
                </Button>

                <Button
                  variant="primary"
                  size="lg"
                  onClick={handleConfirmPayment}
                  loading={paymentMutation.isPending}
                  leftIcon={<ShieldCheck className="h-4 w-4" />}
                >
                  Confirm &amp; Pay {currency} {formatMoneyNumber(inquiryQuote.totalAmount)}
                </Button>
              </div>
            </CardContent>
          </Card>
        </div>
      )}

      {/* STEP 3: LIVE PAYMENT STATUS & RECEIPT */}
      {step === 3 && activePayment && (
        <div className="max-w-2xl mx-auto">
          <Card
            elevated
            className={cn(
              !isTerminalPaymentStatus(activePayment.status) &&
                'border-[var(--color-brand-accent-border)]',
            )}
          >
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <div className="flex flex-wrap items-start justify-between gap-3">
                <div className="space-y-1">
                  <CardTitle className="text-lg">
                    {activePayment.status === 'Completed'
                      ? 'Payment Receipt'
                      : !isTerminalPaymentStatus(activePayment.status)
                        ? 'Awaiting Biller Confirmation'
                        : 'Payment Status Summary'}
                  </CardTitle>
                  <CardDescription>
                    {activePayment.status === 'Completed'
                      ? `${selectedBiller?.name ?? 'Biller'} confirmed your payment.`
                      : !isTerminalPaymentStatus(activePayment.status)
                        ? `Your funds are safely held while ${selectedBiller?.name ?? 'the biller'} finalizes settlement.`
                        : 'Review the final outcome and reference details below.'}
                  </CardDescription>
                </div>

                <StatusBadge status={activePayment.status} />
              </div>
            </CardHeader>

            <CardContent className="pt-5 space-y-5">
              {/* Async Live Waiting Tracker */}
              {!isTerminalPaymentStatus(activePayment.status) && (
                <div className="rounded-xl border border-[var(--color-brand-accent-border)] bg-[var(--color-brand-accent-subtle)] p-4 space-y-3">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <p className="text-xs font-semibold text-[var(--color-brand-accent)]">
                      {shouldPollOwnPayment
                        ? 'Checking live status automatically every 3 seconds…'
                        : 'Submitted to biller for confirmation'}
                    </p>
                    {submittedCustomerId === null && (
                      <Button
                        variant="outline"
                        size="sm"
                        onClick={() => void livePaymentQuery.refetch()}
                        loading={livePaymentQuery.isFetching}
                        leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
                      >
                        Refresh Status
                      </Button>
                    )}
                  </div>

                  <ol className="space-y-2 text-xs">
                    <li className="flex items-center gap-2 text-[var(--color-ink-primary)]">
                      <CheckCircle2
                        className="h-3.5 w-3.5 shrink-0 text-[var(--color-brand-accent)]"
                        aria-hidden="true"
                      />
                      <span>
                        {currency} {formatMoneyNumber(activePayment.totalAmount)} reserved safely in Held Balance
                      </span>
                    </li>
                    <li className="flex items-center gap-2 font-medium text-[var(--color-brand-accent)]">
                      <span className="flex h-3.5 w-3.5 shrink-0 items-center justify-center">
                        <span className="h-2 w-2 rounded-full bg-[var(--color-brand-accent)] animate-status-pulse" />
                      </span>
                      <span>Dispatched to {selectedBiller?.name ?? 'biller'} — awaiting confirmation</span>
                    </li>
                    <li className="flex items-center gap-2 text-[var(--color-ink-secondary)]">
                      <span className="ml-1 h-1.5 w-1.5 rounded-full bg-[var(--color-ink-muted)] shrink-0" />
                      <span>Funds automatically settle on confirmation or release back if declined</span>
                    </li>
                  </ol>

                  {submittedCustomerId !== null && (
                    <p className="text-[11px] text-[var(--color-ink-secondary)] pt-1 border-t border-[var(--color-brand-accent-border)]">
                      Submitted on behalf of Customer #{submittedCustomerId}. Live updates appear in the customer&apos;s wallet and Support lookup.
                    </p>
                  )}
                </div>
              )}

              {/* Payment Reference Copy Box */}
              <div className="flex flex-col gap-2 sm:flex-row sm:items-center sm:justify-between rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] px-4 py-3">
                <div className="min-w-0 space-y-0.5">
                  <p className="text-[11px] font-semibold uppercase tracking-[0.05em] text-[var(--color-ink-muted)]">
                    Payment Reference
                  </p>
                  <p className="font-money text-xs sm:text-[13px] font-medium text-[var(--color-ink-primary)] break-all">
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
                  className="self-start sm:self-center shrink-0"
                >
                  {copiedRef ? 'Copied' : 'Copy Reference'}
                </Button>
              </div>

              {/* Financial Breakdown */}
              <div className="rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] p-4 space-y-2.5">
                {selectedBiller && (
                  <div className="flex flex-wrap items-center justify-between gap-2 text-sm">
                    <span className="text-[var(--color-ink-secondary)]">Provider</span>
                    <span className="font-medium text-[var(--color-ink-primary)]">
                      {selectedBiller.name}
                      {selectedService ? ` • ${selectedService.name}` : ''}
                    </span>
                  </div>
                )}

                <div className="flex items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Bill Amount</span>
                  <MoneyAmount amount={activePayment.amount} currency={currency} />
                </div>

                <div className="flex items-center justify-between gap-2 text-sm">
                  <span className="text-[var(--color-ink-secondary)]">Service Fee</span>
                  <MoneyAmount amount={activePayment.fee} currency={currency} />
                </div>

                <div className="border-t border-[var(--color-border-hairline)] pt-2.5 flex items-baseline justify-between gap-2">
                  <span className="text-sm font-semibold text-[var(--color-ink-primary)]">
                    Total Amount
                  </span>
                  <MoneyAmount amount={activePayment.totalAmount} currency={currency} size="lg" />
                </div>

                <div className="border-t border-[var(--color-border-hairline)] pt-2.5 flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--color-ink-muted)]">
                  <span>Date &amp; Time</span>
                  <span>{formatDateTime(activePayment.createdAt)}</span>
                </div>

                {activePayment.message && (
                  <div className="border-t border-[var(--color-border-hairline)] pt-2.5 flex flex-col gap-1 text-xs">
                    <span className="text-[var(--color-ink-muted)]">Note</span>
                    <span className="text-[var(--color-ink-secondary)]">
                      {activePayment.message}
                    </span>
                  </div>
                )}
              </div>

              <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between pt-1">
                <Button
                  variant="outline"
                  onClick={() => navigate('/payments')}
                >
                  View Payments History
                </Button>
                <Button
                  variant="primary"
                  onClick={handleStartNewPayment}
                >
                  Pay Another Bill
                </Button>
              </div>
            </CardContent>
          </Card>
        </div>
      )}
    </div>
  );
}
