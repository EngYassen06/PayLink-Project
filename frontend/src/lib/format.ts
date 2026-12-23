import type {
  BillerIntegrationType,
  FeeRuleType,
  LedgerEntryType,
  PaymentStatus,
  ReconciliationDifferenceType,
  ReconciliationFileStatus,
  UserRole,
} from '@/types/api';
import { ApiError } from '@/lib/api';

const MONEY_FORMATTER = new Intl.NumberFormat('en-US', {
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});

export function formatMoneyNumber(amount: number): string {
  return MONEY_FORMATTER.format(amount);
}

export function formatDateTime(isoString: string): string {
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) return isoString;
  return new Intl.DateTimeFormat('en-US', {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
  }).format(date);
}

export function formatDateTimeWithSeconds(isoString: string): string {
  const date = new Date(isoString);
  if (Number.isNaN(date.getTime())) return isoString;
  return new Intl.DateTimeFormat('en-US', {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  }).format(date);
}

export function getRoleDisplayName(role: UserRole): string {
  switch (role) {
    case 'CUSTOMER':
      return 'Customer';
    case 'AGENT':
      return 'Agent';
    case 'SUPPORT':
      return 'Support';
    case 'ADMIN':
      return 'Administrator';
  }
}

export function getLedgerEntryLabel(type: LedgerEntryType): string {
  switch (type) {
    case 'TOPUP':
      return 'Wallet Top-Up';
    case 'HOLD':
      return 'Funds Hold';
    case 'HOLD_RELEASE':
      return 'Hold Released';
    case 'CHARGE':
      return 'Bill Payment';
    case 'FEE_INCOME':
      return 'Service Fee';
    case 'COMMISSION':
      return 'Agent Commission';
  }
}

export function getPaymentStatusLabel(
  status: PaymentStatus,
  detailed = false,
): string {
  if (!detailed) {
    switch (status) {
      case 'Completed':
        return 'Paid';
      case 'SentToBiller':
      case 'FundsHeld':
      case 'Initiated':
      case 'Unknown':
        return 'Processing';
      case 'Refunded':
        return 'Refunded';
      case 'Failed':
      case 'Rejected':
        return 'Failed';
    }
  }

  switch (status) {
    case 'Completed':
      return 'Completed';
    case 'SentToBiller':
      return 'Sent to Biller';
    case 'FundsHeld':
      return 'Funds Held';
    case 'Initiated':
      return 'Initiated';
    case 'Unknown':
      return 'Pending Review';
    case 'Refunded':
      return 'Refunded';
    case 'Failed':
      return 'Failed';
    case 'Rejected':
      return 'Rejected';
  }
}

export function isTerminalPaymentStatus(status: PaymentStatus): boolean {
  return (
    status === 'Completed' ||
    status === 'Failed' ||
    status === 'Refunded' ||
    status === 'Rejected' ||
    status === 'Unknown'
  );
}

export function formatServiceCategory(category: string): string {
  if (!category) return 'Service';
  return category
    .toLowerCase()
    .replace(/_/g, ' ')
    .replace(/\b\w/g, (ch) => ch.toUpperCase());
}

export function getIntegrationModeLabel(type: BillerIntegrationType): string {
  switch (type) {
    case 'REST_JSON':
      return 'Instant JSON API';
    case 'SOAP_XML':
      return 'Instant XML Gateway';
    case 'ASYNC_REST':
      return 'Async Webhook';
    case 'BATCH_CSV':
      return 'Batch Settlement';
  }
}

export function getFeeRuleTypeLabel(type: FeeRuleType): string {
  switch (type) {
    case 'FIXED':
      return 'Fixed Fee';
    case 'PERCENTAGE':
      return 'Percentage Rate';
    case 'TIERED':
      return 'Tiered Schedule';
  }
}

export function formatStatusTrigger(trigger: string): string {
  if (!trigger) return 'Status updated';
  return trigger
    .toLowerCase()
    .replace(/_/g, ' ')
    .replace(/\b\w/g, (ch) => ch.toUpperCase());
}

export function getReconciliationFileStatusLabel(status: ReconciliationFileStatus): string {
  switch (status) {
    case 'MATCHED':
      return 'All Matched';
    case 'DISCREPANCIES_FOUND':
      return 'Discrepancies Found';
    case 'PROCESSING':
      return 'Processing';
  }
}

export function getReconciliationDiffLabel(type: ReconciliationDifferenceType): string {
  switch (type) {
    case 'AMOUNT_MISMATCH':
      return 'Amount Mismatch';
    case 'STATUS_MISMATCH':
      return 'Status Mismatch';
    case 'MISSING_IN_PAYLINK':
      return 'Missing in PayLink';
    case 'MISSING_IN_SETTLEMENT':
      return 'Missing in Settlement';
    case 'DUPLICATE_ENTRY':
      return 'Duplicate Entry';
  }
}

export function formatConfigKeyTitle(configKey: string): string {
  return configKey
    .replace(/[._-]+/g, ' ')
    .replace(/\b\w/g, (ch) => ch.toUpperCase());
}

export function getUserInitials(fullName: string): string {
  const parts = fullName.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return 'PL';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export interface FriendlyErrorDisplay {
  tone: 'danger' | 'warning';
  tag?: string;
  title: string;
  description: string;
}

export function describeApiError(error: unknown): FriendlyErrorDisplay {
  if (!(error instanceof ApiError)) {
    return {
      tone: 'danger',
      title: 'Something went wrong',
      description: 'An unexpected issue occurred. Please try again in a moment.',
    };
  }

  if (error.status === 0) {
    return {
      tone: 'warning',
      title: 'Connection interrupted',
      description: error.message,
    };
  }

  if (error.status === 401) {
    return {
      tone: 'danger',
      title: 'Invalid email or password',
      description:
        error.message && error.message !== 'Unauthorized'
          ? error.message
          : 'Please check your credentials and try signing in again.',
    };
  }

  if (error.status === 403) {
    return {
      tone: 'danger',
      title: 'Permission required',
      description:
        error.message && error.message !== 'Forbidden'
          ? error.message
          : 'Your role does not have permission to perform this action.',
    };
  }

  if (error.status === 404) {
    return {
      tone: 'warning',
      title: 'Record not found',
      description:
        error.message ||
        'We could not find a matching record. Please double-check the details and try again.',
    };
  }

  if (error.status === 409) {
    return {
      tone: 'warning',
      tag: 'Duplicate',
      title: 'Duplicate or conflicting record',
      description:
        error.message ||
        'This file or record has already been submitted. Please review the details and try again.',
    };
  }

  if (error.status === 422) {
    const code = error.error.trim();
    switch (code) {
      case 'DAILY_LIMIT_EXCEEDED':
        return {
          tone: 'danger',
          tag: 'Daily Limit',
          title: 'Daily spending limit reached',
          description:
            error.message ||
            'This payment exceeds your daily transaction allowance. Verify your identity with Support to unlock higher limits.',
        };
      case 'VELOCITY_LIMIT_EXCEEDED':
        return {
          tone: 'danger',
          tag: 'Security Check',
          title: 'Too many recent payment attempts',
          description:
            error.message ||
            'For your protection, rapid consecutive payments are temporarily paused. Please wait a few minutes before retrying.',
        };
      case 'SINGLE_PAYMENT_LIMIT_EXCEEDED':
        return {
          tone: 'danger',
          tag: 'Transaction Cap',
          title: 'Amount exceeds single-payment limit',
          description:
            error.message ||
            'This amount is above the maximum allowed for a single payment.',
        };
      case 'ACCOUNT_BLOCKED':
        return {
          tone: 'danger',
          tag: 'Account Restricted',
          title: 'Account temporarily restricted',
          description:
            error.message ||
            'Payments are currently paused on this account. Please contact PayLink Support for assistance.',
        };
      case 'Insufficient Funds':
        return {
          tone: 'warning',
          tag: 'Low Balance',
          title: 'Insufficient available balance',
          description:
            error.message ||
            'Your available wallet balance is lower than the total payment amount. Top up your wallet to continue.',
        };
      default:
        return {
          tone: 'danger',
          title: 'Payment could not be processed',
          description:
            error.message ||
            'This transaction did not pass verification checks. Please review your details or contact Support.',
        };
    }
  }

  if (error.status === 400) {
    return {
      tone: 'danger',
      title: 'Please check your details',
      description:
        error.message && error.message !== 'Invalid request parameters'
          ? error.message
          : 'Some fields require your attention before continuing.',
    };
  }

  return {
    tone: 'danger',
    title: 'Request could not be completed',
    description:
      error.message || 'PayLink could not complete this request right now. Please try again.',
  };
}
