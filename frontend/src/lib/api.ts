import type {
  AgentCashTopUpRequest,
  ApiErrorResponse,
  AuthResponse,
  BillerDto,
  BillerServiceDto,
  BillerServiceResponse,
  BillInquiryRequest,
  BillInquiryResponse,
  BlockUserRequest,
  CreateBillerRequest,
  CreateBillerServiceRequest,
  FeeRule,
  FeeUpdateRequest,
  LedgerEntryResponse,
  LoginRequest,
  MessageResponse,
  PaymentLookupResponse,
  PaymentRequest,
  PaymentResponse,
  Promotion,
  PromotionCreateRequest,
  ReconciliationReportResponse,
  RegisterRequest,
  RunReconciliationRequest,
  SystemConfigResponse,
  TopUpRequest,
  UpdateBillerStatusRequest,
  UpdateServiceStatusRequest,
  UpdateSystemConfigRequest,
  WalletSummaryResponse,
} from '@/types/api';

const AUTH_STORAGE_KEY = 'paylink_auth_session';

type UnauthorizedListener = () => void;
const unauthorizedListeners = new Set<UnauthorizedListener>();

export function subscribeUnauthorized(listener: UnauthorizedListener): () => void {
  unauthorizedListeners.add(listener);
  return () => {
    unauthorizedListeners.delete(listener);
  };
}

export function getStoredAuth(): AuthResponse | null {
  try {
    const raw = localStorage.getItem(AUTH_STORAGE_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<AuthResponse>;
    if (
      typeof parsed.token === 'string' &&
      parsed.token.length > 0 &&
      typeof parsed.email === 'string' &&
      typeof parsed.fullName === 'string' &&
      typeof parsed.role === 'string'
    ) {
      return parsed as AuthResponse;
    }
    return null;
  } catch {
    return null;
  }
}

export function setStoredAuth(auth: AuthResponse): void {
  localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify(auth));
}

export function clearStoredAuth(): void {
  localStorage.removeItem(AUTH_STORAGE_KEY);
}

export function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (ch) => {
    const r = (Math.random() * 16) | 0;
    const v = ch === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

export class ApiError extends Error {
  public readonly status: number;
  public readonly error: string;
  public readonly path: string;
  public readonly timestamp: string;
  public readonly validationErrors: Record<string, string> | null;

  constructor(params: {
    status: number;
    error: string;
    message: string;
    path?: string;
    timestamp?: string;
    validationErrors?: Record<string, string> | null;
  }) {
    super(params.message);
    this.name = 'ApiError';
    this.status = params.status;
    this.error = params.error;
    this.path = params.path ?? '';
    this.timestamp = params.timestamp ?? new Date().toISOString();
    this.validationErrors = params.validationErrors ?? null;
  }

  get isValidationError(): boolean {
    return this.status === 400 && this.validationErrors !== null;
  }

  get isUnprocessable(): boolean {
    return this.status === 422;
  }
}

export interface ApiRequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  headers?: Record<string, string>;
  signal?: AbortSignal;
  skipAuth?: boolean;
  skipAuthRedirect?: boolean;
  responseType?: 'json' | 'text';
}

const AUTH_EXEMPT_PATHS = new Set(['/api/auth/login', '/api/auth/register']);

function handleSessionExpired(): void {
  clearStoredAuth();
  unauthorizedListeners.forEach((listener) => listener());
  if (typeof window !== 'undefined' && window.location.pathname !== '/login') {
    window.location.replace('/login');
  }
}

export async function apiRequest<T>(
  path: string,
  options: ApiRequestOptions = {},
): Promise<T> {
  const {
    method = 'GET',
    body,
    headers: customHeaders = {},
    signal,
    skipAuth = false,
    skipAuthRedirect = false,
    responseType = 'json',
  } = options;

  const headers: Record<string, string> = {
    Accept: responseType === 'text' ? 'text/plain, */*' : 'application/json',
    ...customHeaders,
  };

  if (body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }

  if (!skipAuth) {
    const auth = getStoredAuth();
    if (auth?.token) {
      headers['Authorization'] = `Bearer ${auth.token}`;
    }
  }

  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
      signal,
    });
  } catch {
    throw new ApiError({
      status: 0,
      error: 'Network Error',
      message: 'Unable to reach PayLink right now. Please check your connection and try again.',
      path,
    });
  }

  if (!response.ok) {
    let parsedError: Partial<ApiErrorResponse> | null = null;
    try {
      parsedError = (await response.json()) as Partial<ApiErrorResponse>;
    } catch {
      parsedError = null;
    }

    const isAuthRequest = AUTH_EXEMPT_PATHS.has(path);
    if (response.status === 401 && !isAuthRequest && !skipAuthRedirect) {
      handleSessionExpired();
    }

    throw new ApiError({
      status: parsedError?.status ?? response.status,
      error: parsedError?.error ?? response.statusText ?? 'Request Failed',
      message:
        parsedError?.message ??
        'We could not complete your request. Please try again.',
      path: parsedError?.path ?? path,
      timestamp: parsedError?.timestamp,
      validationErrors: parsedError?.validationErrors ?? null,
    });
  }

  if (response.status === 204) {
    return undefined as T;
  }

  if (responseType === 'text') {
    return (await response.text()) as T;
  }

  return (await response.json()) as T;
}

export const QUERY_KEYS = {
  wallet: ['wallet', 'me'] as const,
  ledger: ['wallet', 'ledger'] as const,
  billers: ['billers', 'active'] as const,
  billerServices: (billerId: number) => ['billers', billerId, 'services'] as const,
  payments: ['payments', 'list'] as const,
  paymentDetail: (reference: string) => ['payments', 'detail', reference] as const,
  supportPaymentLookup: (reference: string) => ['support', 'payments', reference] as const,
  adminBillers: ['admin', 'billers'] as const,
  adminFees: ['admin', 'fees'] as const,
  adminConfig: ['admin', 'config'] as const,
  reconciliationReports: (billerId?: number, settlementDate?: string) =>
    ['reconciliation', 'reports', billerId ?? 'all', settlementDate ?? 'all'] as const,
};

export const authApi = {
  login: (payload: LoginRequest) =>
    apiRequest<AuthResponse>('/api/auth/login', {
      method: 'POST',
      body: payload,
      skipAuth: true,
      skipAuthRedirect: true,
    }),

  register: (payload: RegisterRequest) =>
    apiRequest<AuthResponse>('/api/auth/register', {
      method: 'POST',
      body: payload,
      skipAuth: true,
      skipAuthRedirect: true,
    }),
};

export const healthApi = {
  check: (signal?: AbortSignal) =>
    apiRequest<string>('/health', {
      method: 'GET',
      responseType: 'text',
      skipAuth: true,
      skipAuthRedirect: true,
      signal,
    }),
};

export const walletApi = {
  getMyWallet: (signal?: AbortSignal) =>
    apiRequest<WalletSummaryResponse>('/api/wallets/me', {
      method: 'GET',
      signal,
    }),

  getMyLedger: (signal?: AbortSignal) =>
    apiRequest<LedgerEntryResponse[]>('/api/wallets/me/ledger', {
      method: 'GET',
      signal,
    }),

  topUpMyWallet: (amount: number) => {
    const payload: TopUpRequest = {
      amount,
      method: 'SIMULATED_CARD',
      agentId: null,
    };
    return apiRequest<WalletSummaryResponse>('/api/wallets/me/top-up', {
      method: 'POST',
      body: payload,
    });
  },

  agentTopUpCustomer: (customerId: number, amount: number) => {
    const payload: AgentCashTopUpRequest = { amount };
    return apiRequest<WalletSummaryResponse>(
      `/api/agent/customers/${encodeURIComponent(String(customerId))}/top-up`,
      {
        method: 'POST',
        body: payload,
      },
    );
  },
};

export const billerApi = {
  getActiveBillers: (signal?: AbortSignal) =>
    apiRequest<BillerDto[]>('/api/billers', {
      method: 'GET',
      signal,
    }),

  getBillerServices: (billerId: number, signal?: AbortSignal) =>
    apiRequest<BillerServiceDto>(`/api/billers/${encodeURIComponent(String(billerId))}/services`, {
      method: 'GET',
      signal,
    }),

  inquireBill: (payload: BillInquiryRequest) =>
    apiRequest<BillInquiryResponse>('/api/bills/inquiry', {
      method: 'POST',
      body: payload,
    }),
};

export const paymentApi = {
  createPayment: (payload: PaymentRequest, idempotencyKey: string) =>
    apiRequest<PaymentResponse>('/api/payments', {
      method: 'POST',
      headers: {
        'Idempotency-Key': idempotencyKey,
      },
      body: payload,
    }),

  getPayments: (signal?: AbortSignal) =>
    apiRequest<PaymentResponse[]>('/api/payments', {
      method: 'GET',
      signal,
    }),

  getPaymentByReference: (paymentReference: string, signal?: AbortSignal) =>
    apiRequest<PaymentResponse>(
      `/api/payments/${encodeURIComponent(paymentReference)}`,
      {
        method: 'GET',
        signal,
      },
    ),
};

export const supportApi = {
  lookupPayment: (paymentReference: string, signal?: AbortSignal) =>
    apiRequest<PaymentLookupResponse>(
      `/api/support/payments/${encodeURIComponent(paymentReference)}`,
      {
        method: 'GET',
        signal,
      },
    ),

  verifyUserKyc: (userId: number) =>
    apiRequest<MessageResponse>(
      `/api/admin/users/${encodeURIComponent(String(userId))}/kyc`,
      {
        method: 'PATCH',
      },
    ),

  blockUser: (userId: number, payload: BlockUserRequest) =>
    apiRequest<MessageResponse>(
      `/api/support/users/${encodeURIComponent(String(userId))}/block`,
      {
        method: 'PATCH',
        body: payload,
      },
    ),

  unblockUser: (userId: number) =>
    apiRequest<MessageResponse>(
      `/api/support/users/${encodeURIComponent(String(userId))}/unblock`,
      {
        method: 'PATCH',
      },
    ),
};

export const adminApi = {
  getAllBillers: (signal?: AbortSignal) =>
    apiRequest<BillerDto[]>('/api/admin/billers', {
      method: 'GET',
      signal,
    }),

  getBillerById: (id: number, signal?: AbortSignal) =>
    apiRequest<BillerDto>(`/api/admin/billers/${encodeURIComponent(String(id))}`, {
      method: 'GET',
      signal,
    }),

  createBiller: (payload: CreateBillerRequest) =>
    apiRequest<BillerDto>('/api/admin/billers', {
      method: 'POST',
      body: payload,
    }),

  updateBiller: (id: number, payload: CreateBillerRequest) =>
    apiRequest<BillerDto>(`/api/admin/billers/${encodeURIComponent(String(id))}`, {
      method: 'PUT',
      body: payload,
    }),

  updateBillerStatus: (id: number, payload: UpdateBillerStatusRequest) =>
    apiRequest<BillerDto>(`/api/admin/billers/${encodeURIComponent(String(id))}/status`, {
      method: 'PATCH',
      body: payload,
    }),

  createBillerService: (billerId: number, payload: CreateBillerServiceRequest) =>
    apiRequest<BillerServiceResponse>(
      `/api/admin/billers/${encodeURIComponent(String(billerId))}/services`,
      {
        method: 'POST',
        body: payload,
      },
    ),

  updateBillerServiceStatus: (
    billerId: number,
    serviceId: number,
    payload: UpdateServiceStatusRequest,
  ) =>
    apiRequest<BillerServiceResponse>(
      `/api/admin/billers/${encodeURIComponent(String(billerId))}/services/${encodeURIComponent(String(serviceId))}/status`,
      {
        method: 'PATCH',
        body: payload,
      },
    ),

  getFeeRules: (signal?: AbortSignal) =>
    apiRequest<FeeRule[]>('/api/admin/fees', {
      method: 'GET',
      signal,
    }),

  updateFeeRule: (payload: FeeUpdateRequest) =>
    apiRequest<FeeRule>('/api/admin/fees', {
      method: 'PUT',
      body: payload,
    }),

  createPromotion: (payload: PromotionCreateRequest) =>
    apiRequest<Promotion>('/api/admin/promotions', {
      method: 'POST',
      body: payload,
    }),

  getConfigs: (signal?: AbortSignal) =>
    apiRequest<SystemConfigResponse[]>('/api/admin/config', {
      method: 'GET',
      signal,
    }),

  updateConfig: (configKey: string, payload: UpdateSystemConfigRequest) =>
    apiRequest<SystemConfigResponse>(
      `/api/admin/config/${encodeURIComponent(configKey)}`,
      {
        method: 'PUT',
        body: payload,
      },
    ),
};

export const reconciliationApi = {
  runReconciliation: (payload: RunReconciliationRequest) =>
    apiRequest<ReconciliationReportResponse>('/api/reconciliation/run', {
      method: 'POST',
      body: payload,
    }),

  getReports: (
    params?: { billerId?: number; settlementDate?: string },
    signal?: AbortSignal,
  ) => {
    const searchParams = new URLSearchParams();
    if (params?.billerId !== undefined) {
      searchParams.set('billerId', String(params.billerId));
    }
    if (params?.settlementDate) {
      searchParams.set('settlementDate', params.settlementDate);
    }
    const query = searchParams.toString();
    const url = query
      ? `/api/reconciliation/reports?${query}`
      : '/api/reconciliation/reports';
    return apiRequest<ReconciliationReportResponse[]>(url, {
      method: 'GET',
      signal,
    });
  },
};
