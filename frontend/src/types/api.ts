// Strict TypeScript API contract types verified against PayLink backend DTOs, enums, and openapi.json.

// ============================================================================
// Shared Enums & Union Types
// ============================================================================

export type UserRole = 'CUSTOMER' | 'AGENT' | 'SUPPORT' | 'ADMIN';

export type PaymentStatus =
  | 'Initiated'
  | 'FundsHeld'
  | 'SentToBiller'
  | 'Unknown'
  | 'Completed'
  | 'Failed'
  | 'Refunded'
  | 'Rejected';

export type LedgerEntryType =
  | 'TOPUP'
  | 'HOLD'
  | 'HOLD_RELEASE'
  | 'CHARGE'
  | 'FEE_INCOME'
  | 'COMMISSION';

export type TopUpMethod = 'SIMULATED_CARD' | 'AGENT_CASH';

export type BillerIntegrationType =
  | 'REST_JSON'
  | 'SOAP_XML'
  | 'ASYNC_REST'
  | 'BATCH_CSV';

export type FeeRuleType = 'FIXED' | 'PERCENTAGE' | 'TIERED';

export type ReconciliationFileStatus =
  | 'PROCESSING'
  | 'MATCHED'
  | 'DISCREPANCIES_FOUND';

export type ReconciliationDifferenceType =
  | 'AMOUNT_MISMATCH'
  | 'STATUS_MISMATCH'
  | 'MISSING_IN_PAYLINK'
  | 'MISSING_IN_SETTLEMENT'
  | 'DUPLICATE_ENTRY';

// ============================================================================
// Standard Error Response (GlobalExceptionHandler -> ErrorResponse)
// ============================================================================

export interface ApiErrorResponse {
  timestamp: string;
  status: number;
  error: string;
  message: string;
  path: string;
  validationErrors: Record<string, string> | null;
}

export interface MessageResponse {
  message: string;
}

// ============================================================================
// 1. Auth
// ============================================================================

export interface RegisterRequest {
  fullName: string;
  email: string;
  phone: string;
  password: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface AuthResponse {
  token: string;
  email: string;
  fullName: string;
  role: UserRole;
}

// ============================================================================
// 2. Wallet & Ledger
// ============================================================================

export interface TopUpRequest {
  amount: number;
  method: TopUpMethod;
  agentId?: number | null;
}

export interface AgentCashTopUpRequest {
  amount: number;
}

export interface WalletSummaryResponse {
  walletId: number;
  userId: number;
  currency: string;
  availableBalance: number;
  heldBalance: number;
}

export interface LedgerEntryResponse {
  entryId: number;
  entryType: LedgerEntryType;
  availableDelta: number;
  heldDelta: number;
  paymentId: number | null;
  topUpId: number | null;
  createdAt: string;
}

// ============================================================================
// 3. Biller Catalog & Bill Inquiry
// ============================================================================

export interface BillerDto {
  id: number;
  code: string;
  name: string;
  integrationType: BillerIntegrationType;
  isActive: boolean;
  timeoutSeconds: number | null;
  callbackWaitSeconds: number | null;
  createdAt: string;
}

export interface ServiceInputFieldDto {
  id: number;
  fieldKey: string;
  label: string;
  dataType: string;
  required: boolean;
  validationPattern: string | null;
  displayOrder: number;
}

export interface ServiceDto {
  id: number;
  name: string;
  category: string;
  minAmount: number;
  maxAmount: number;
  isActive: boolean;
  inputFields: ServiceInputFieldDto[];
}

export interface BillerServiceDto {
  billerId: number;
  billerCode: string;
  billerName: string;
  services: ServiceDto[];
}

export interface BillInquiryRequest {
  billerId: number;
  serviceId: number;
  inputValues?: Record<string, string>;
  amount?: number;
}

export interface BillInquiryResponse {
  billerCode: string;
  serviceId: number;
  customerName: string | null;
  billerReference: string | null;
  billAmount: number;
  feeAmount: number;
  totalAmount: number;
  currency: string;
  promotionApplied: boolean;
}

export interface CreateBillerRequest {
  name: string;
  code: string;
  integrationType: BillerIntegrationType;
  timeoutSeconds?: number | null;
  callbackWaitSeconds?: number | null;
  reason?: string | null;
}

export interface UpdateBillerStatusRequest {
  isActive: boolean;
}

export interface CreateBillerServiceRequest {
  code: string;
  name: string;
  category: string;
  minAmount: number;
  maxAmount: number;
  feeRuleId: number;
}

export interface UpdateServiceStatusRequest {
  isActive: boolean;
}

export interface BillerServiceResponse {
  id: number;
  code: string;
  name: string;
  category: string;
  minAmount: number;
  maxAmount: number;
  isActive: boolean;
}

// ============================================================================
// 4. Payments & Callbacks
// ============================================================================

export interface PaymentRequest {
  serviceId: number;
  billAmount: number;
  promotionId?: number | null;
  inputValues?: Record<string, string>;
  agentId?: number | null;
  customerId?: number | null;
}

export interface PaymentResponse {
  paymentReference: string;
  status: PaymentStatus;
  amount: number;
  fee: number;
  totalAmount: number;
  message: string | null;
  createdAt: string;
}

export interface TopUpNetCallbackResponse {
  paymentReference: string;
  status: PaymentStatus;
  duplicate: boolean;
  message: string;
}

// ============================================================================
// 5. Support & KYC
// ============================================================================

export interface PaymentStatusHistoryResponse {
  fromStatus: PaymentStatus | null;
  toStatus: PaymentStatus;
  trigger: string;
  changedBy: string | null;
  changedAt: string;
}

export interface PaymentLookupResponse {
  payment: PaymentResponse;
  statusHistory: PaymentStatusHistoryResponse[];
}

export interface BlockUserRequest {
  reason: string;
  blockedUntil?: string | null;
}

// ============================================================================
// 6. Admin Config, Fees, Promotions & Reconciliation
// ============================================================================

export interface SystemConfigResponse {
  configKey: string;
  configValue: string;
  valueType: string;
  description: string | null;
  updatedBy: number | null;
  updatedAt: string | null;
}

export interface UpdateSystemConfigRequest {
  configValue: string;
}

export interface TierRequest {
  upperBound: number | null;
  feeAmount: number;
}

export interface FeeUpdateRequest {
  id: number;
  fixedAmount?: number | null;
  percentageRate?: number | null;
  minFee?: number | null;
  tiers?: TierRequest[] | null;
  reason?: string | null;
}

export interface FeeRule {
  id: number;
  name: string;
  ruleType: FeeRuleType;
  fixedAmount: number | null;
  percentageRate: number | null;
  minFee: number | null;
  createdAt: string;
}

export interface PromotionCreateRequest {
  billerId: number;
  name: string;
  startsAt: string;
  endsAt: string;
  isEnabled?: boolean | null;
  reason?: string | null;
}

export interface Promotion {
  id: number;
  biller: BillerDto;
  name: string;
  startsAt: string;
  endsAt: string;
  isEnabled: boolean;
  createdAt: string;
}

export interface SettlementRecordItemRequest {
  paymentReference: string;
  reportedAmount: number;
  reportedStatus: string;
}

export interface RunReconciliationRequest {
  billerId: number;
  settlementDate: string;
  fileName: string;
  records: SettlementRecordItemRequest[];
}

export interface ReconciliationDifferenceDto {
  differenceId: number;
  settlementRecordId: number | null;
  paymentId: number | null;
  paymentReference: string | null;
  differenceType: ReconciliationDifferenceType;
  detail: string;
  reviewStatus: string;
  createdAt: string;
}

export interface ReconciliationReportResponse {
  settlementFileId: number;
  billerId: number;
  billerCode: string;
  settlementDate: string;
  fileName: string;
  status: ReconciliationFileStatus;
  receivedAt: string;
  totalRecords: number;
  matchedCount: number;
  differenceCount: number;
  discrepancies: ReconciliationDifferenceDto[];
}
