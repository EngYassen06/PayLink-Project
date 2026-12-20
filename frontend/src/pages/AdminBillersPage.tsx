import { useEffect, useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Building2,
  ChevronDown,
  ChevronUp,
  Pencil,
  Plus,
  RefreshCw,
  X,
} from 'lucide-react';
import { toast } from 'sonner';
import type {
  BillerDto,
  BillerIntegrationType,
  CreateBillerRequest,
  CreateBillerServiceRequest,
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
} from '@/components/ui';
import { adminApi, ApiError, billerApi, QUERY_KEYS } from '@/lib/api';
import { cn } from '@/lib/cn';
import {
  formatDateTime,
  formatMoneyNumber,
  formatServiceCategory,
  getFeeRuleTypeLabel,
  getIntegrationModeLabel,
} from '@/lib/format';

const INTEGRATION_OPTIONS: Array<{
  value: BillerIntegrationType;
  label: string;
  hint: string;
}> = [
  {
    value: 'REST_JSON',
    label: 'Instant JSON API',
    hint: 'Real-time synchronous JSON bill inquiry and settlement.',
  },
  {
    value: 'SOAP_XML',
    label: 'Instant XML Gateway',
    hint: 'Real-time synchronous XML utility settlement.',
  },
  {
    value: 'ASYNC_REST',
    label: 'Async Webhook',
    hint: 'Holds funds during dispatch and settles via signed provider callback.',
  },
  {
    value: 'BATCH_CSV',
    label: 'Batch Settlement',
    hint: 'Offline CSV batch settlement provider (no live inquiry).',
  },
];

const CATEGORY_PRESETS = [
  'ELECTRICITY',
  'WATER',
  'TELECOM',
  'GAS',
  'INTERNET',
  'GOVERNMENT',
] as const;

function AvailabilitySwitch({
  checked,
  disabled,
  onToggle,
  label,
}: {
  checked: boolean;
  disabled?: boolean;
  onToggle: () => void;
  label: string;
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={label}
      disabled={disabled}
      onClick={onToggle}
      className={cn(
        'relative inline-flex h-5 w-9 shrink-0 items-center rounded-full transition-colors duration-150 focus-visible:outline-none focus-visible:ring-3 focus-visible:ring-[var(--color-brand-accent)]/30 disabled:opacity-50 cursor-pointer',
        checked
          ? 'bg-[var(--color-brand-accent)]'
          : 'bg-[var(--color-border-strong)]',
      )}
    >
      <span
        className={cn(
          'inline-block h-4 w-4 transform rounded-full bg-white shadow-xs transition-transform duration-150',
          checked ? 'translate-x-4.5' : 'translate-x-0.5',
        )}
      />
    </button>
  );
}

export function AdminBillersPage() {
  const queryClient = useQueryClient();

  const [expandedBillerId, setExpandedBillerId] = useState<number | null>(null);

  // Add / Edit Biller Modal State
  const [billerModalMode, setBillerModalMode] = useState<'create' | 'edit' | null>(null);
  const [editingBiller, setEditingBiller] = useState<BillerDto | null>(null);
  const [billerName, setBillerName] = useState('');
  const [billerCode, setBillerCode] = useState('');
  const [integrationType, setIntegrationType] =
    useState<BillerIntegrationType>('REST_JSON');
  const [timeoutSeconds, setTimeoutSeconds] = useState('');
  const [callbackWaitSeconds, setCallbackWaitSeconds] = useState('');
  const [billerReason, setBillerReason] = useState('');
  const [billerFieldErrors, setBillerFieldErrors] = useState<Record<string, string>>({});
  const [billerSubmitError, setBillerSubmitError] = useState<unknown>(null);

  // Add Service Modal State
  const [serviceModalBiller, setServiceModalBiller] = useState<BillerDto | null>(null);
  const [svcCode, setSvcCode] = useState('');
  const [svcName, setSvcName] = useState('');
  const [svcCategory, setSvcCategory] = useState('ELECTRICITY');
  const [svcMinAmount, setSvcMinAmount] = useState('5.00');
  const [svcMaxAmount, setSvcMaxAmount] = useState('10000.00');
  const [svcFeeRuleId, setSvcFeeRuleId] = useState('');
  const [svcFieldErrors, setSvcFieldErrors] = useState<Record<string, string>>({});
  const [svcSubmitError, setSvcSubmitError] = useState<unknown>(null);

  const billersQuery = useQuery({
    queryKey: QUERY_KEYS.adminBillers,
    queryFn: ({ signal }) => adminApi.getAllBillers(signal),
  });

  const feeRulesQuery = useQuery({
    queryKey: QUERY_KEYS.adminFees,
    queryFn: ({ signal }) => adminApi.getFeeRules(signal),
  });

  useEffect(() => {
    if (
      expandedBillerId === null &&
      billersQuery.data &&
      billersQuery.data.length > 0
    ) {
      setExpandedBillerId(billersQuery.data[0].id);
    }
  }, [billersQuery.data, expandedBillerId]);

  useEffect(() => {
    if (!svcFeeRuleId && feeRulesQuery.data && feeRulesQuery.data.length > 0) {
      setSvcFeeRuleId(String(feeRulesQuery.data[0].id));
    }
  }, [feeRulesQuery.data, svcFeeRuleId]);

  const servicesQuery = useQuery({
    queryKey: QUERY_KEYS.billerServices(expandedBillerId ?? 0),
    queryFn: ({ signal }) => billerApi.getBillerServices(expandedBillerId!, signal),
    enabled: expandedBillerId !== null,
  });

  const invalidateBillerCaches = (billerId?: number) => {
    void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.adminBillers });
    void queryClient.invalidateQueries({ queryKey: QUERY_KEYS.billers });
    if (billerId !== undefined) {
      void queryClient.invalidateQueries({
        queryKey: QUERY_KEYS.billerServices(billerId),
      });
    }
  };

  const toggleBillerMutation = useMutation({
    mutationFn: ({ id, isActive }: { id: number; isActive: boolean }) =>
      adminApi.updateBillerStatus(id, { isActive }),
    onSuccess: (updated) => {
      invalidateBillerCaches(updated.id);
      toast.success(
        `${updated.name} is now ${updated.isActive ? 'active' : 'paused'}`,
      );
    },
    onError: (err) => {
      toast.error(err instanceof Error ? err.message : 'Could not update provider status');
    },
  });

  const saveBillerMutation = useMutation({
    mutationFn: ({
      mode,
      id,
      payload,
    }: {
      mode: 'create' | 'edit';
      id?: number;
      payload: CreateBillerRequest;
    }) =>
      mode === 'create'
        ? adminApi.createBiller(payload)
        : adminApi.updateBiller(id!, payload),
    onSuccess: (saved, vars) => {
      invalidateBillerCaches(saved.id);
      setExpandedBillerId(saved.id);
      setBillerModalMode(null);
      setEditingBiller(null);
      toast.success(
        vars.mode === 'create'
          ? `Added billing provider ${saved.name}`
          : `Updated ${saved.name}`,
      );
    },
    onError: (err) => {
      if (err instanceof ApiError && err.validationErrors) {
        setBillerFieldErrors(err.validationErrors);
      } else {
        setBillerSubmitError(err);
      }
    },
  });

  const toggleServiceMutation = useMutation({
    mutationFn: ({
      billerId,
      serviceId,
      isActive,
    }: {
      billerId: number;
      serviceId: number;
      isActive: boolean;
    }) => adminApi.updateBillerServiceStatus(billerId, serviceId, { isActive }),
    onSuccess: (updated, vars) => {
      invalidateBillerCaches(vars.billerId);
      toast.success(
        `${updated.name} is now ${updated.isActive ? 'active' : 'inactive'}`,
      );
    },
    onError: (err) => {
      toast.error(err instanceof Error ? err.message : 'Could not update service status');
    },
  });

  const createServiceMutation = useMutation({
    mutationFn: ({
      billerId,
      payload,
    }: {
      billerId: number;
      payload: CreateBillerServiceRequest;
    }) => adminApi.createBillerService(billerId, payload),
    onSuccess: (created, vars) => {
      invalidateBillerCaches(vars.billerId);
      setExpandedBillerId(vars.billerId);
      setServiceModalBiller(null);
      toast.success(`Added service "${created.name}"`);
    },
    onError: (err) => {
      if (err instanceof ApiError && err.validationErrors) {
        setSvcFieldErrors(err.validationErrors);
      } else {
        setSvcSubmitError(err);
      }
    },
  });

  const openCreateBillerModal = () => {
    setEditingBiller(null);
    setBillerName('');
    setBillerCode('');
    setIntegrationType('REST_JSON');
    setTimeoutSeconds('');
    setCallbackWaitSeconds('');
    setBillerReason('');
    setBillerFieldErrors({});
    setBillerSubmitError(null);
    setBillerModalMode('create');
  };

  const openEditBillerModal = (biller: BillerDto) => {
    setEditingBiller(biller);
    setBillerName(biller.name);
    setBillerCode(biller.code);
    setIntegrationType(biller.integrationType);
    setTimeoutSeconds(biller.timeoutSeconds ? String(biller.timeoutSeconds) : '');
    setCallbackWaitSeconds(
      biller.callbackWaitSeconds ? String(biller.callbackWaitSeconds) : '',
    );
    setBillerReason('');
    setBillerFieldErrors({});
    setBillerSubmitError(null);
    setBillerModalMode('edit');
  };

  const openCreateServiceModal = (biller: BillerDto) => {
    setServiceModalBiller(biller);
    setSvcCode('');
    setSvcName('');
    setSvcCategory('ELECTRICITY');
    setSvcMinAmount('5.00');
    setSvcMaxAmount('10000.00');
    if (feeRulesQuery.data && feeRulesQuery.data.length > 0) {
      setSvcFeeRuleId(String(feeRulesQuery.data[0].id));
    }
    setSvcFieldErrors({});
    setSvcSubmitError(null);
  };

  const handleSaveBiller = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setBillerSubmitError(null);

    const nextErrors: Record<string, string> = {};
    const cleanName = billerName.trim();
    const cleanCode = billerCode.trim().toUpperCase();

    if (!cleanName) {
      nextErrors.name = 'Please enter a provider name.';
    } else if (cleanName.length > 100) {
      nextErrors.name = 'Name must not exceed 100 characters.';
    }

    if (!cleanCode) {
      nextErrors.code = 'Please enter a unique provider code.';
    } else if (cleanCode.length > 30) {
      nextErrors.code = 'Code must not exceed 30 characters.';
    }

    let parsedTimeout: number | null = null;
    if (timeoutSeconds.trim() !== '') {
      const t = Number(timeoutSeconds.trim());
      if (!Number.isInteger(t) || t <= 0) {
        nextErrors.timeoutSeconds = 'Timeout must be a positive whole number of seconds.';
      } else {
        parsedTimeout = t;
      }
    }

    let parsedCallbackWait: number | null = null;
    if (callbackWaitSeconds.trim() !== '') {
      const cw = Number(callbackWaitSeconds.trim());
      if (!Number.isInteger(cw) || cw <= 0) {
        nextErrors.callbackWaitSeconds =
          'Callback wait must be a positive whole number of seconds.';
      } else {
        parsedCallbackWait = cw;
      }
    }

    if (billerReason.trim().length > 500) {
      nextErrors.reason = 'Audit note must not exceed 500 characters.';
    }

    if (Object.keys(nextErrors).length > 0) {
      setBillerFieldErrors(nextErrors);
      return;
    }

    setBillerFieldErrors({});
    saveBillerMutation.mutate({
      mode: billerModalMode!,
      id: editingBiller?.id,
      payload: {
        name: cleanName,
        code: cleanCode,
        integrationType,
        timeoutSeconds: parsedTimeout,
        callbackWaitSeconds: parsedCallbackWait,
        reason: billerReason.trim() || null,
      },
    });
  };

  const handleSaveService = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    if (!serviceModalBiller) return;
    setSvcSubmitError(null);

    const nextErrors: Record<string, string> = {};
    const cleanCode = svcCode.trim().toUpperCase();
    const cleanName = svcName.trim();
    const cleanCat = svcCategory.trim().toUpperCase();
    const minNum = Number(svcMinAmount);
    const maxNum = Number(svcMaxAmount);
    const feeIdNum = Number(svcFeeRuleId);

    if (!cleanCode) nextErrors.code = 'Please enter a service code.';
    else if (cleanCode.length > 50) nextErrors.code = 'Maximum 50 characters.';

    if (!cleanName) nextErrors.name = 'Please enter a display name.';
    else if (cleanName.length > 100) nextErrors.name = 'Maximum 100 characters.';

    if (!cleanCat) nextErrors.category = 'Please choose or enter a category.';
    else if (cleanCat.length > 30) nextErrors.category = 'Maximum 30 characters.';

    if (!svcMinAmount.trim() || !Number.isFinite(minNum) || minNum <= 0) {
      nextErrors.minAmount = 'Minimum amount must be greater than EGP 0.00.';
    }

    if (!svcMaxAmount.trim() || !Number.isFinite(maxNum) || maxNum <= 0) {
      nextErrors.maxAmount = 'Maximum amount must be greater than EGP 0.00.';
    } else if (Number.isFinite(minNum) && maxNum < minNum) {
      nextErrors.maxAmount = 'Maximum amount must be at least the minimum amount.';
    }

    if (!svcFeeRuleId.trim() || !Number.isInteger(feeIdNum) || feeIdNum <= 0) {
      nextErrors.feeRuleId = 'Please select a valid fee schedule.';
    }

    if (Object.keys(nextErrors).length > 0) {
      setSvcFieldErrors(nextErrors);
      return;
    }

    setSvcFieldErrors({});
    createServiceMutation.mutate({
      billerId: serviceModalBiller.id,
      payload: {
        code: cleanCode,
        name: cleanName,
        category: cleanCat,
        minAmount: Math.round(minNum * 100) / 100,
        maxAmount: Math.round(maxNum * 100) / 100,
        feeRuleId: feeIdNum,
      },
    });
  };

  return (
    <div className="space-y-6">
      {/* Page Header */}
      <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
        <div className="space-y-1 min-w-0">
          <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
            Billers &amp; Services
          </h1>
          <p className="text-sm text-[var(--color-ink-secondary)]">
            Manage utility and telecom providers, configure service payment limits, and control live availability.
          </p>
        </div>

        <Button
          variant="primary"
          onClick={openCreateBillerModal}
          leftIcon={<Plus className="h-4 w-4" />}
          className="self-start sm:self-auto shrink-0"
        >
          Add Biller
        </Button>
      </div>

      {/* Billers List */}
      {billersQuery.isLoading ? (
        <div className="space-y-4 animate-pulse">
          {[1, 2, 3].map((n) => (
            <div
              key={n}
              className="h-28 rounded-xl bg-[var(--color-bg-surface)] border border-[var(--color-border-hairline)]"
            />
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
      ) : (billersQuery.data?.length ?? 0) === 0 ? (
        <Card>
          <CardContent className="py-12 text-center space-y-3">
            <div className="mx-auto flex h-11 w-11 items-center justify-center rounded-xl bg-[var(--color-brand-accent-subtle)] text-[var(--color-brand-accent)]">
              <Building2 className="h-5 w-5" aria-hidden="true" />
            </div>
            <div className="space-y-1">
              <p className="text-sm font-semibold text-[var(--color-ink-primary)]">
                No billing providers configured yet
              </p>
              <p className="text-xs text-[var(--color-ink-secondary)]">
                Add your first utility or telecom provider to begin offering bill payments.
              </p>
            </div>
            <Button variant="primary" size="sm" onClick={openCreateBillerModal}>
              Add First Biller
            </Button>
          </CardContent>
        </Card>
      ) : (
        <div className="space-y-4">
          {billersQuery.data!.map((biller) => {
            const isExpanded = expandedBillerId === biller.id;
            const isToggling =
              toggleBillerMutation.isPending &&
              toggleBillerMutation.variables?.id === biller.id;

            return (
              <Card
                key={biller.id}
                className={cn(
                  isExpanded && 'border-[var(--color-brand-accent-border)]',
                )}
              >
                {/* Biller Summary Header */}
                <div className="p-5 sm:px-6 flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
                  <div className="min-w-0 space-y-1.5">
                    <div className="flex flex-wrap items-center gap-2">
                      <h2 className="text-base font-semibold text-[var(--color-ink-primary)]">
                        {biller.name}
                      </h2>
                      <span className="rounded-md border border-[var(--color-border-hairline)] bg-[var(--color-bg-subtle)] px-2 py-0.5 text-[11px] font-money font-medium text-[var(--color-ink-secondary)]">
                        {biller.code}
                      </span>
                      <span className="rounded-md border border-[var(--color-brand-accent-border)] bg-[var(--color-brand-accent-subtle)] px-2 py-0.5 text-[11px] font-medium text-[var(--color-brand-accent)]">
                        {getIntegrationModeLabel(biller.integrationType)}
                      </span>
                    </div>

                    <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-[var(--color-ink-muted)]">
                      <span>Added {formatDateTime(biller.createdAt)}</span>
                      {biller.timeoutSeconds !== null && (
                        <span>Timeout: {biller.timeoutSeconds}s</span>
                      )}
                      {biller.callbackWaitSeconds !== null && (
                        <span>Callback window: {biller.callbackWaitSeconds}s</span>
                      )}
                    </div>
                  </div>

                  {/* Biller Controls */}
                  <div className="flex flex-wrap items-center justify-between sm:justify-end gap-3 shrink-0">
                    <div className="flex items-center gap-2">
                      <span
                        className={cn(
                          'text-xs font-medium',
                          biller.isActive
                            ? 'text-[var(--color-ink-primary)]'
                            : 'text-[var(--color-ink-muted)]',
                        )}
                      >
                        {biller.isActive ? 'Active' : 'Paused'}
                      </span>
                      <AvailabilitySwitch
                        checked={biller.isActive}
                        disabled={isToggling}
                        label={`Toggle ${biller.name} availability`}
                        onToggle={() =>
                          toggleBillerMutation.mutate({
                            id: biller.id,
                            isActive: !biller.isActive,
                          })
                        }
                      />
                    </div>

                    <div className="flex items-center gap-2">
                      <Button
                        variant="outline"
                        size="sm"
                        onClick={() => openEditBillerModal(biller)}
                        leftIcon={<Pencil className="h-3.5 w-3.5" />}
                      >
                        Edit
                      </Button>

                      <Button
                        variant="ghost"
                        size="sm"
                        onClick={() =>
                          setExpandedBillerId(isExpanded ? null : biller.id)
                        }
                        rightIcon={
                          isExpanded ? (
                            <ChevronUp className="h-3.5 w-3.5" />
                          ) : (
                            <ChevronDown className="h-3.5 w-3.5" />
                          )
                        }
                      >
                        Services
                      </Button>
                    </div>
                  </div>
                </div>

                {/* Expanded Biller Services Drawer */}
                {isExpanded && (
                  <div className="border-t border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] px-5 py-4 sm:px-6 space-y-4 rounded-b-xl">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <h3 className="text-xs font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-secondary)]">
                          Configured Services
                        </h3>
                        <p className="text-xs text-[var(--color-ink-muted)]">
                          Manage service limits and customer availability for {biller.name}.
                        </p>
                      </div>

                      <Button
                        variant="secondary"
                        size="sm"
                        onClick={() => openCreateServiceModal(biller)}
                        leftIcon={<Plus className="h-3.5 w-3.5" />}
                      >
                        Add Service
                      </Button>
                    </div>

                    {servicesQuery.isLoading ? (
                      <div className="space-y-2 animate-pulse">
                        <div className="h-14 rounded-lg bg-[var(--color-bg-surface)]" />
                        <div className="h-14 rounded-lg bg-[var(--color-bg-surface)]" />
                      </div>
                    ) : servicesQuery.isError ? (
                      <ErrorBanner error={servicesQuery.error} />
                    ) : (servicesQuery.data?.services.length ?? 0) === 0 ? (
                      <div className="rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] p-5 text-center space-y-2">
                        <p className="text-xs font-medium text-[var(--color-ink-primary)]">
                          No services configured for {biller.name} yet
                        </p>
                        <p className="text-xs text-[var(--color-ink-secondary)]">
                          Add a billing service to define minimum/maximum EGP amounts and its fee schedule.
                        </p>
                      </div>
                    ) : (
                      <div className="divide-y divide-[var(--color-border-hairline)] rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)]">
                        {servicesQuery.data!.services.map((svc) => {
                          const svcToggling =
                            toggleServiceMutation.isPending &&
                            toggleServiceMutation.variables?.serviceId === svc.id;

                          return (
                            <div
                              key={svc.id}
                              className="flex flex-col gap-3 p-4 sm:flex-row sm:items-center sm:justify-between"
                            >
                              <div className="min-w-0 space-y-1">
                                <div className="flex flex-wrap items-center gap-2">
                                  <span className="text-sm font-medium text-[var(--color-ink-primary)]">
                                    {svc.name}
                                  </span>
                                  <span className="rounded bg-[var(--color-bg-subtle)] px-2 py-0.5 text-[11px] font-medium text-[var(--color-ink-secondary)]">
                                    {formatServiceCategory(svc.category)}
                                  </span>
                                </div>
                                <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-[var(--color-ink-muted)]">
                                  <span className="font-money">
                                    Allowed: EGP {formatMoneyNumber(svc.minAmount)} – EGP{' '}
                                    {formatMoneyNumber(svc.maxAmount)}
                                  </span>
                                  {svc.inputFields.length > 0 && (
                                    <span>
                                      Inputs:{' '}
                                      {svc.inputFields
                                        .slice()
                                        .sort((a, b) => a.displayOrder - b.displayOrder)
                                        .map((f) => f.label)
                                        .join(', ')}
                                    </span>
                                  )}
                                </div>
                              </div>

                              <div className="flex items-center justify-between sm:justify-end gap-2.5 shrink-0">
                                <span
                                  className={cn(
                                    'text-xs font-medium',
                                    svc.isActive
                                      ? 'text-[var(--color-ink-primary)]'
                                      : 'text-[var(--color-ink-muted)]',
                                  )}
                                >
                                  {svc.isActive ? 'Enabled' : 'Disabled'}
                                </span>
                                <AvailabilitySwitch
                                  checked={svc.isActive}
                                  disabled={svcToggling}
                                  label={`Toggle ${svc.name} availability`}
                                  onToggle={() =>
                                    toggleServiceMutation.mutate({
                                      billerId: biller.id,
                                      serviceId: svc.id,
                                      isActive: !svc.isActive,
                                    })
                                  }
                                />
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </div>
                )}
              </Card>
            );
          })}
        </div>
      )}

      {/* Add / Edit Biller Modal */}
      {billerModalMode !== null && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 overflow-y-auto"
          role="dialog"
          aria-modal="true"
          aria-labelledby="biller-modal-title"
        >
          <div
            className="fixed inset-0 bg-[#0F172A]/40 backdrop-blur-[1px]"
            onClick={() => setBillerModalMode(null)}
          />
          <Card elevated className="relative z-10 w-full max-w-lg my-8">
            <CardHeader className="flex flex-row items-start justify-between border-b border-[var(--color-border-hairline)] pb-4">
              <div className="space-y-1 pr-4">
                <CardTitle id="biller-modal-title" className="text-base">
                  {billerModalMode === 'create'
                    ? 'Add Billing Provider'
                    : `Edit ${editingBiller?.name ?? 'Provider'}`}
                </CardTitle>
                <CardDescription>
                  Configure provider identity, settlement integration mode, and timeout windows.
                </CardDescription>
              </div>
              <button
                type="button"
                onClick={() => setBillerModalMode(null)}
                aria-label="Close modal"
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] cursor-pointer"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </CardHeader>

            <CardContent className="pt-5">
              <form onSubmit={handleSaveBiller} noValidate className="space-y-4">
                {billerSubmitError !== null && (
                  <ErrorBanner error={billerSubmitError} />
                )}

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <Input
                    label="Provider name"
                    placeholder="e.g. ElectroCo"
                    value={billerName}
                    onChange={(e) => {
                      setBillerName(e.target.value);
                      if (billerFieldErrors.name) {
                        setBillerFieldErrors((p) => ({ ...p, name: '' }));
                      }
                    }}
                    error={billerFieldErrors.name}
                  />

                  <Input
                    label="Provider code"
                    monospace
                    placeholder="e.g. ELECTROCO"
                    value={billerCode}
                    onChange={(e) => {
                      setBillerCode(e.target.value.toUpperCase());
                      if (billerFieldErrors.code) {
                        setBillerFieldErrors((p) => ({ ...p, code: '' }));
                      }
                    }}
                    error={billerFieldErrors.code}
                  />
                </div>

                {/* Integration Type Selector */}
                <div className="space-y-2">
                  <label className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                    Settlement integration mode
                  </label>
                  <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
                    {INTEGRATION_OPTIONS.map((opt) => {
                      const active = integrationType === opt.value;
                      return (
                        <button
                          key={opt.value}
                          type="button"
                          onClick={() => setIntegrationType(opt.value)}
                          className={cn(
                            'flex flex-col items-start gap-1 rounded-lg border p-3 text-left transition-colors cursor-pointer',
                            active
                              ? 'bg-[var(--color-brand-accent-subtle)] border-[var(--color-brand-accent)]'
                              : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)]',
                          )}
                        >
                          <span
                            className={cn(
                              'text-xs font-semibold',
                              active
                                ? 'text-[var(--color-brand-accent)]'
                                : 'text-[var(--color-ink-primary)]',
                            )}
                          >
                            {opt.label}
                          </span>
                          <span className="text-[11px] text-[var(--color-ink-secondary)] leading-snug">
                            {opt.hint}
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <Input
                    label="Request timeout in seconds (optional)"
                    type="number"
                    inputMode="numeric"
                    min="1"
                    monospace
                    placeholder="e.g. 10"
                    value={timeoutSeconds}
                    onChange={(e) => {
                      setTimeoutSeconds(e.target.value);
                      if (billerFieldErrors.timeoutSeconds) {
                        setBillerFieldErrors((p) => ({ ...p, timeoutSeconds: '' }));
                      }
                    }}
                    error={billerFieldErrors.timeoutSeconds}
                  />

                  <Input
                    label="Callback wait in seconds (optional)"
                    type="number"
                    inputMode="numeric"
                    min="1"
                    monospace
                    placeholder="e.g. 60"
                    value={callbackWaitSeconds}
                    onChange={(e) => {
                      setCallbackWaitSeconds(e.target.value);
                      if (billerFieldErrors.callbackWaitSeconds) {
                        setBillerFieldErrors((p) => ({
                          ...p,
                          callbackWaitSeconds: '',
                        }));
                      }
                    }}
                    error={billerFieldErrors.callbackWaitSeconds}
                  />
                </div>

                <Input
                  label="Audit note (optional)"
                  placeholder="Reason for adding or updating this provider"
                  value={billerReason}
                  onChange={(e) => {
                    setBillerReason(e.target.value);
                    if (billerFieldErrors.reason) {
                      setBillerFieldErrors((p) => ({ ...p, reason: '' }));
                    }
                  }}
                  error={billerFieldErrors.reason}
                />

                <div className="flex flex-col-reverse gap-2.5 sm:flex-row sm:justify-end pt-2">
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => setBillerModalMode(null)}
                  >
                    Cancel
                  </Button>
                  <Button
                    type="submit"
                    variant="primary"
                    loading={saveBillerMutation.isPending}
                  >
                    {billerModalMode === 'create' ? 'Create Provider' : 'Save Changes'}
                  </Button>
                </div>
              </form>
            </CardContent>
          </Card>
        </div>
      )}

      {/* Add Service Modal */}
      {serviceModalBiller !== null && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center p-4 overflow-y-auto"
          role="dialog"
          aria-modal="true"
          aria-labelledby="service-modal-title"
        >
          <div
            className="fixed inset-0 bg-[#0F172A]/40 backdrop-blur-[1px]"
            onClick={() => setServiceModalBiller(null)}
          />
          <Card elevated className="relative z-10 w-full max-w-lg my-8">
            <CardHeader className="flex flex-row items-start justify-between border-b border-[var(--color-border-hairline)] pb-4">
              <div className="space-y-1 pr-4">
                <CardTitle id="service-modal-title" className="text-base">
                  Add Service to {serviceModalBiller.name}
                </CardTitle>
                <CardDescription>
                  Define service naming, category, allowed EGP payment bounds, and fee schedule.
                </CardDescription>
              </div>
              <button
                type="button"
                onClick={() => setServiceModalBiller(null)}
                aria-label="Close modal"
                className="flex h-8 w-8 shrink-0 items-center justify-center rounded-lg text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] cursor-pointer"
              >
                <X className="h-4 w-4" aria-hidden="true" />
              </button>
            </CardHeader>

            <CardContent className="pt-5">
              <form onSubmit={handleSaveService} noValidate className="space-y-4">
                {svcSubmitError !== null && <ErrorBanner error={svcSubmitError} />}

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <Input
                    label="Service name"
                    placeholder="e.g. Electricity Bill"
                    value={svcName}
                    onChange={(e) => {
                      setSvcName(e.target.value);
                      if (svcFieldErrors.name) {
                        setSvcFieldErrors((p) => ({ ...p, name: '' }));
                      }
                    }}
                    error={svcFieldErrors.name}
                  />

                  <Input
                    label="Service code"
                    monospace
                    placeholder="e.g. ELEC_BILL"
                    value={svcCode}
                    onChange={(e) => {
                      setSvcCode(e.target.value.toUpperCase());
                      if (svcFieldErrors.code) {
                        setSvcFieldErrors((p) => ({ ...p, code: '' }));
                      }
                    }}
                    error={svcFieldErrors.code}
                  />
                </div>

                <div className="space-y-2">
                  <div className="flex flex-wrap items-center justify-between gap-2">
                    <label className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                      Category
                    </label>
                    <div className="flex flex-wrap gap-1">
                      {CATEGORY_PRESETS.map((cat) => (
                        <button
                          key={cat}
                          type="button"
                          onClick={() => {
                            setSvcCategory(cat);
                            if (svcFieldErrors.category) {
                              setSvcFieldErrors((p) => ({ ...p, category: '' }));
                            }
                          }}
                          className={cn(
                            'rounded border px-2 py-0.5 text-[11px] font-medium transition-colors cursor-pointer',
                            svcCategory.toUpperCase() === cat
                              ? 'bg-[var(--color-brand-accent-subtle)] border-[var(--color-brand-accent)] text-[var(--color-brand-accent)]'
                              : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] text-[var(--color-ink-secondary)]',
                          )}
                        >
                          {formatServiceCategory(cat)}
                        </button>
                      ))}
                    </div>
                  </div>
                  <Input
                    aria-label="Service category"
                    placeholder="e.g. ELECTRICITY"
                    value={svcCategory}
                    onChange={(e) => {
                      setSvcCategory(e.target.value.toUpperCase());
                      if (svcFieldErrors.category) {
                        setSvcFieldErrors((p) => ({ ...p, category: '' }));
                      }
                    }}
                    error={svcFieldErrors.category}
                  />
                </div>

                <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
                  <Input
                    label="Minimum amount"
                    currencyPrefix="EGP"
                    type="number"
                    inputMode="decimal"
                    min="0.01"
                    step="0.01"
                    value={svcMinAmount}
                    onChange={(e) => {
                      setSvcMinAmount(e.target.value);
                      if (svcFieldErrors.minAmount) {
                        setSvcFieldErrors((p) => ({ ...p, minAmount: '' }));
                      }
                    }}
                    error={svcFieldErrors.minAmount}
                  />

                  <Input
                    label="Maximum amount"
                    currencyPrefix="EGP"
                    type="number"
                    inputMode="decimal"
                    min="0.01"
                    step="0.01"
                    value={svcMaxAmount}
                    onChange={(e) => {
                      setSvcMaxAmount(e.target.value);
                      if (svcFieldErrors.maxAmount) {
                        setSvcFieldErrors((p) => ({ ...p, maxAmount: '' }));
                      }
                    }}
                    error={svcFieldErrors.maxAmount}
                  />
                </div>

                {/* Fee Schedule Selector */}
                <div className="space-y-1.5">
                  <label
                    htmlFor="service-fee-rule"
                    className="text-[13px] font-medium text-[var(--color-ink-primary)]"
                  >
                    Fee schedule
                  </label>
                  {(feeRulesQuery.data?.length ?? 0) > 0 ? (
                    <select
                      id="service-fee-rule"
                      value={svcFeeRuleId}
                      onChange={(e) => {
                        setSvcFeeRuleId(e.target.value);
                        if (svcFieldErrors.feeRuleId) {
                          setSvcFieldErrors((p) => ({ ...p, feeRuleId: '' }));
                        }
                      }}
                      className="h-10 w-full rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-3 text-sm text-[var(--color-ink-primary)] focus:border-[var(--color-brand-accent)] focus:outline-none focus:ring-3 focus:ring-[var(--color-brand-accent)]/20"
                    >
                      {feeRulesQuery.data!.map((rule) => (
                        <option key={rule.id} value={String(rule.id)}>
                          {rule.name} ({getFeeRuleTypeLabel(rule.ruleType)})
                        </option>
                      ))}
                    </select>
                  ) : (
                    <Input
                      id="service-fee-rule"
                      type="number"
                      inputMode="numeric"
                      min="1"
                      monospace
                      placeholder="Enter Fee Schedule ID (e.g. 1)"
                      value={svcFeeRuleId}
                      onChange={(e) => setSvcFeeRuleId(e.target.value)}
                    />
                  )}
                  {svcFieldErrors.feeRuleId && (
                    <p role="alert" className="text-xs text-[var(--color-status-danger-fg)]">
                      {svcFieldErrors.feeRuleId}
                    </p>
                  )}
                </div>

                <div className="flex flex-col-reverse gap-2.5 sm:flex-row sm:justify-end pt-2">
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => setServiceModalBiller(null)}
                  >
                    Cancel
                  </Button>
                  <Button
                    type="submit"
                    variant="primary"
                    loading={createServiceMutation.isPending}
                  >
                    Add Service
                  </Button>
                </div>
              </form>
            </CardContent>
          </Card>
        </div>
      )}
    </div>
  );
}
