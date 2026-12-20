import { useState, type FormEvent } from 'react';
import { useMutation } from '@tanstack/react-query';
import {
  CheckCircle2,
  Lock,
  ShieldAlert,
  Unlock,
  UserCheck,
} from 'lucide-react';
import { toast } from 'sonner';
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
import { useAuth } from '@/context/AuthContext';
import { ApiError, supportApi } from '@/lib/api';
import { cn } from '@/lib/cn';
import { formatDateTime } from '@/lib/format';

interface SessionActionRecord {
  id: string;
  userId: number;
  action: 'KYC_VERIFIED' | 'BLOCKED' | 'UNBLOCKED';
  summary: string;
  timestamp: string;
}

export function SupportUsersPage() {
  const { user } = useAuth();

  const [userIdInput, setUserIdInput] = useState('');
  const [userIdError, setUserIdError] = useState('');

  // KYC section error/state
  const [kycError, setKycError] = useState<unknown>(null);

  // Block / Unblock section fields & errors
  const [blockReason, setBlockReason] = useState('');
  const [blockedUntilLocal, setBlockedUntilLocal] = useState('');
  const [blockFieldErrors, setBlockFieldErrors] = useState<Record<string, string>>({});
  const [restrictionError, setRestrictionError] = useState<unknown>(null);

  // Session confirmation history
  const [recentActions, setRecentActions] = useState<SessionActionRecord[]>([]);

  const parseTargetUserId = (): number | null => {
    const trimmed = userIdInput.trim();
    if (!trimmed) {
      setUserIdError('Please enter a numeric User ID first.');
      return null;
    }
    const parsed = Number(trimmed);
    if (!Number.isInteger(parsed) || parsed <= 0) {
      setUserIdError('User ID must be a positive whole number.');
      return null;
    }
    setUserIdError('');
    return parsed;
  };

  const pushAction = (
    targetUserId: number,
    action: SessionActionRecord['action'],
    summary: string,
  ) => {
    setRecentActions((prev) => [
      {
        id: `${Date.now()}-${Math.random()}`,
        userId: targetUserId,
        action,
        summary,
        timestamp: new Date().toISOString(),
      },
      ...prev.slice(0, 5),
    ]);
  };

  const kycMutation = useMutation({
    mutationFn: (targetUserId: number) => supportApi.verifyUserKyc(targetUserId),
    onSuccess: (res, targetUserId) => {
      setKycError(null);
      const msg = res?.message || `Customer #${targetUserId} verified`;
      toast.success(msg);
      pushAction(targetUserId, 'KYC_VERIFIED', msg);
    },
    onError: (err) => {
      setKycError(err);
    },
  });

  const blockMutation = useMutation({
    mutationFn: ({
      targetUserId,
      reason,
      blockedUntil,
    }: {
      targetUserId: number;
      reason: string;
      blockedUntil?: string;
    }) =>
      supportApi.blockUser(targetUserId, {
        reason,
        ...(blockedUntil ? { blockedUntil } : {}),
      }),
    onSuccess: (res, vars) => {
      setRestrictionError(null);
      setBlockFieldErrors({});
      const msg = res?.message || `Account #${vars.targetUserId} restricted`;
      toast.success(msg);
      pushAction(
        vars.targetUserId,
        'BLOCKED',
        vars.blockedUntil
          ? `${msg} until ${formatDateTime(vars.blockedUntil)}`
          : `${msg} (indefinite until unblocked)`,
      );
      setBlockReason('');
      setBlockedUntilLocal('');
    },
    onError: (err) => {
      if (err instanceof ApiError && err.validationErrors) {
        setBlockFieldErrors(err.validationErrors);
      } else {
        setRestrictionError(err);
      }
    },
  });

  const unblockMutation = useMutation({
    mutationFn: (targetUserId: number) => supportApi.unblockUser(targetUserId),
    onSuccess: (res, targetUserId) => {
      setRestrictionError(null);
      const msg = res?.message || `Account #${targetUserId} restriction removed`;
      toast.success(msg);
      pushAction(targetUserId, 'UNBLOCKED', msg);
    },
    onError: (err) => {
      setRestrictionError(err);
    },
  });

  const handleVerifyKyc = () => {
    setKycError(null);
    const targetId = parseTargetUserId();
    if (!targetId) return;
    kycMutation.mutate(targetId);
  };

  const handleBlockSubmit = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setRestrictionError(null);

    const targetId = parseTargetUserId();
    const nextErrors: Record<string, string> = {};

    const trimmedReason = blockReason.trim();
    if (!trimmedReason) {
      nextErrors.reason = 'Please provide a clear reason for restricting this account.';
    } else if (trimmedReason.length > 500) {
      nextErrors.reason = 'Reason must not exceed 500 characters.';
    }

    let isoBlockedUntil: string | undefined;
    if (blockedUntilLocal.trim() !== '') {
      const parsedDate = new Date(blockedUntilLocal);
      if (Number.isNaN(parsedDate.getTime())) {
        nextErrors.blockedUntil = 'Please select a valid future date and time.';
      } else if (parsedDate.getTime() <= Date.now()) {
        nextErrors.blockedUntil = 'Expiration date and time must be in the future.';
      } else {
        isoBlockedUntil = parsedDate.toISOString();
      }
    }

    if (Object.keys(nextErrors).length > 0) {
      setBlockFieldErrors(nextErrors);
      return;
    }

    setBlockFieldErrors({});
    if (!targetId) return;

    blockMutation.mutate({
      targetUserId: targetId,
      reason: trimmedReason,
      blockedUntil: isoBlockedUntil,
    });
  };

  const handleUnblock = () => {
    setRestrictionError(null);
    const targetId = parseTargetUserId();
    if (!targetId) return;
    unblockMutation.mutate(targetId);
  };

  const validPreviewId =
    Number.isInteger(Number(userIdInput.trim())) && Number(userIdInput.trim()) > 0
      ? Number(userIdInput.trim())
      : null;

  return (
    <div className="space-y-6">
      {/* Page Header */}
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
          User Controls
        </h1>
        <p className="text-sm text-[var(--color-ink-secondary)]">
          Verify customer identity and manage temporary or indefinite account payment restrictions by User ID.
        </p>
      </div>

      {/* Target User ID Selector Card */}
      <Card>
        <CardContent className="pt-5 pb-5">
          <div className="flex flex-col gap-4 sm:flex-row sm:items-start sm:justify-between">
            <div className="max-w-sm w-full">
              <Input
                label="Target User ID"
                type="text"
                inputMode="numeric"
                monospace
                placeholder="Enter numeric User ID (e.g. 10)"
                helperText="All verification and restriction actions below apply to this account ID."
                value={userIdInput}
                onChange={(e) => {
                  setUserIdInput(e.target.value);
                  if (userIdError) setUserIdError('');
                }}
                error={userIdError}
              />
            </div>

            {user?.role === 'SUPPORT' && (
              <div className="rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] px-3.5 py-2.5 text-xs text-[var(--color-ink-secondary)] max-w-md">
                <span className="font-medium text-[var(--color-ink-primary)]">
                  Role Safeguard:
                </span>{' '}
                Support specialists can manage customer and agent accounts. Administrator accounts and your own account cannot be restricted.
              </div>
            )}
          </div>
        </CardContent>
      </Card>

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-12 items-start">
        {/* Left: KYC Verification Card */}
        <div className="lg:col-span-5 space-y-6">
          <Card>
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <div className="flex items-center justify-between gap-2">
                <CardTitle>Identity Verification (KYC)</CardTitle>
                <span className="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-[var(--color-brand-accent-subtle)] text-[var(--color-brand-accent)]">
                  <UserCheck className="h-4 w-4" aria-hidden="true" />
                </span>
              </div>
              <CardDescription>
                Approve a customer&apos;s identity review to elevate their daily spending limit to verified tier allowances.
              </CardDescription>
            </CardHeader>

            <CardContent className="pt-5 space-y-4">
              {kycError !== null && <ErrorBanner error={kycError} />}

              <div className="rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-3.5 text-xs text-[var(--color-ink-secondary)] leading-relaxed">
                Confirm government ID and mobile ownership checks are complete before marking the customer as verified.
              </div>

              <Button
                type="button"
                variant="primary"
                fullWidth
                onClick={handleVerifyKyc}
                loading={kycMutation.isPending}
                leftIcon={<UserCheck className="h-4 w-4" />}
              >
                {validPreviewId
                  ? `Verify Identity for User #${validPreviewId}`
                  : 'Verify Customer Identity'}
              </Button>
            </CardContent>
          </Card>

          {/* Session Activity Confirmation Log */}
          {recentActions.length > 0 && (
            <Card>
              <CardHeader className="border-b border-[var(--color-border-hairline)] pb-3">
                <CardTitle className="text-sm">Confirmed Actions This Session</CardTitle>
              </CardHeader>
              <CardContent className="pt-4 space-y-2.5">
                {recentActions.map((act) => (
                  <div
                    key={act.id}
                    className="flex items-start gap-2.5 rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-3 text-xs"
                  >
                    <CheckCircle2
                      className={cn(
                        'mt-0.5 h-4 w-4 shrink-0',
                        act.action === 'BLOCKED'
                          ? 'text-[var(--color-status-danger-fg)]'
                          : 'text-[var(--color-status-completed-fg)]',
                      )}
                      aria-hidden="true"
                    />
                    <div className="min-w-0 flex-1 space-y-0.5">
                      <p className="font-medium text-[var(--color-ink-primary)]">
                        User #{act.userId} — {act.summary}
                      </p>
                      <p className="text-[11px] text-[var(--color-ink-muted)]">
                        {formatDateTime(act.timestamp)}
                      </p>
                    </div>
                  </div>
                ))}
              </CardContent>
            </Card>
          )}
        </div>

        {/* Right: Account Block & Unblock Controls */}
        <Card className="lg:col-span-7">
          <CardHeader className="border-b border-[var(--color-border-hairline)]">
            <div className="flex items-center justify-between gap-2">
              <div className="space-y-1">
                <CardTitle>Account Payment Restrictions</CardTitle>
                <CardDescription>
                  Temporarily or indefinitely pause outgoing payments on an account under security review, or lift an active restriction.
                </CardDescription>
              </div>
              <span className="inline-flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-[var(--color-status-danger-bg)] text-[var(--color-status-danger-fg)]">
                <ShieldAlert className="h-4 w-4" aria-hidden="true" />
              </span>
            </div>
          </CardHeader>

          <CardContent className="pt-5 space-y-6">
            {restrictionError !== null && <ErrorBanner error={restrictionError} />}

            <form onSubmit={handleBlockSubmit} noValidate className="space-y-4">
              {/* Reason Textarea with Live 500-char Counter */}
              <div className="space-y-1.5">
                <div className="flex items-center justify-between gap-2">
                  <label
                    htmlFor="block-reason"
                    className="text-[13px] font-medium text-[var(--color-ink-primary)]"
                  >
                    Restriction reason
                  </label>
                  <span
                    className={cn(
                      'text-xs font-money',
                      blockReason.length > 500
                        ? 'text-[var(--color-status-danger-fg)] font-semibold'
                        : 'text-[var(--color-ink-muted)]',
                    )}
                  >
                    {blockReason.length}/500
                  </span>
                </div>

                <textarea
                  id="block-reason"
                  rows={3}
                  maxLength={500}
                  placeholder="Describe the security or compliance reason for restricting payments…"
                  value={blockReason}
                  onChange={(e) => {
                    setBlockReason(e.target.value);
                    if (blockFieldErrors.reason) {
                      setBlockFieldErrors((prev) => ({ ...prev, reason: '' }));
                    }
                  }}
                  aria-invalid={Boolean(blockFieldErrors.reason)}
                  className={cn(
                    'w-full rounded-lg bg-[var(--color-bg-surface)] px-3 py-2.5 text-sm text-[var(--color-ink-primary)] placeholder:text-[var(--color-ink-muted)] border transition-all focus:outline-none',
                    blockFieldErrors.reason
                      ? 'border-[var(--color-status-danger-fg)] focus:ring-3 focus:ring-[var(--color-status-danger-fg)]/15'
                      : 'border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)] focus:border-[var(--color-brand-accent)] focus:ring-3 focus:ring-[var(--color-brand-accent)]/20',
                  )}
                />
                {blockFieldErrors.reason ? (
                  <p role="alert" className="text-xs text-[var(--color-status-danger-fg)]">
                    {blockFieldErrors.reason}
                  </p>
                ) : (
                  <p className="text-xs text-[var(--color-ink-muted)]">
                    Recorded in the compliance audit log (maximum 500 characters).
                  </p>
                )}
              </div>

              {/* Optional Future Expiration Picker */}
              <Input
                label="Restriction expires at (optional)"
                type="datetime-local"
                value={blockedUntilLocal}
                onChange={(e) => {
                  setBlockedUntilLocal(e.target.value);
                  if (blockFieldErrors.blockedUntil) {
                    setBlockFieldErrors((prev) => ({ ...prev, blockedUntil: '' }));
                  }
                }}
                error={blockFieldErrors.blockedUntil}
                helperText="Leave empty for an indefinite hold until manually unblocked. Must be a future date and time."
              />

              <div className="pt-1">
                <Button
                  type="submit"
                  variant="destructive"
                  fullWidth
                  loading={blockMutation.isPending}
                  disabled={unblockMutation.isPending}
                  leftIcon={<Lock className="h-4 w-4" />}
                >
                  {validPreviewId
                    ? `Restrict Account #${validPreviewId}`
                    : 'Restrict User Account'}
                </Button>
              </div>
            </form>

            {/* Unblock Section */}
            <div className="border-t border-[var(--color-border-hairline)] pt-5 flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
              <div className="space-y-0.5">
                <p className="text-[13px] font-semibold text-[var(--color-ink-primary)]">
                  Lift active restriction
                </p>
                <p className="text-xs text-[var(--color-ink-secondary)]">
                  Immediately restores payment access for the target account.
                </p>
              </div>

              <Button
                type="button"
                variant="outline"
                onClick={handleUnblock}
                loading={unblockMutation.isPending}
                disabled={blockMutation.isPending}
                leftIcon={<Unlock className="h-4 w-4" />}
                className="shrink-0"
              >
                {validPreviewId ? `Unblock User #${validPreviewId}` : 'Unblock Account'}
              </Button>
            </div>
          </CardContent>
        </Card>
      </div>
    </div>
  );
}
