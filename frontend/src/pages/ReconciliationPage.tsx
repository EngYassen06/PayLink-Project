import { useEffect, useMemo, useRef, useState, type ChangeEvent, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowUpRight,
  CheckCircle2,
  Download,
  FileSpreadsheet,
  Plus,
  RefreshCw,
  Trash2,
  Upload,
} from 'lucide-react';
import { toast } from 'sonner';
import type {
  ReconciliationDifferenceDto,
  ReconciliationDifferenceType,
  ReconciliationFileStatus,
  SettlementRecordItemRequest,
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
import {
  ApiError,
  billerApi,
  QUERY_KEYS,
  reconciliationApi,
} from '@/lib/api';
import { cn } from '@/lib/cn';
import {
  formatDateTime,
  getReconciliationDiffLabel,
  getReconciliationFileStatusLabel,
} from '@/lib/format';

interface EditableRecordRow {
  id: string;
  paymentReference: string;
  reportedAmount: string;
  reportedStatus: string;
}

const REPORTED_STATUS_OPTIONS = [
  'COMPLETED',
  'FAILED',
  'REFUNDED',
  'PENDING',
] as const;

function getTodayIsoDate(): string {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function getFileStatusBadgeClass(status: ReconciliationFileStatus): string {
  switch (status) {
    case 'MATCHED':
      return 'bg-[var(--color-status-completed-bg)] text-[var(--color-status-completed-fg)] border-[var(--color-status-completed-bdr)]';
    case 'DISCREPANCIES_FOUND':
      return 'bg-[var(--color-status-danger-bg)] text-[var(--color-status-danger-fg)] border-[var(--color-status-danger-bdr)]';
    case 'PROCESSING':
      return 'bg-[var(--color-status-sent-bg)] text-[var(--color-status-sent-fg)] border-[var(--color-status-sent-bdr)]';
  }
}

function getDiffBadgeClass(type: ReconciliationDifferenceType): string {
  switch (type) {
    case 'AMOUNT_MISMATCH':
    case 'MISSING_IN_PAYLINK':
      return 'bg-[var(--color-status-danger-bg)] text-[var(--color-status-danger-fg)] border-[var(--color-status-danger-bdr)]';
    case 'STATUS_MISMATCH':
      return 'bg-[var(--color-status-unknown-bg)] text-[var(--color-status-unknown-fg)] border-[var(--color-status-unknown-bdr)]';
    case 'MISSING_IN_SETTLEMENT':
      return 'bg-[var(--color-status-held-bg)] text-[var(--color-status-held-fg)] border-[var(--color-status-held-bdr)]';
    case 'DUPLICATE_ENTRY':
      return 'bg-[var(--color-status-refunded-bg)] text-[var(--color-status-refunded-fg)] border-[var(--color-status-refunded-bdr)]';
  }
}

function parseAmountsFromDetail(detail: string): {
  paylinkAmount: number | null;
  settlementAmount: number | null;
} {
  const plMatch = /PayLink\s*=\s*([0-9]+(?:\.[0-9]+)?)/i.exec(detail);
  const stMatch = /Settlement\s*=\s*([0-9]+(?:\.[0-9]+)?)/i.exec(detail);
  const pl = plMatch ? Number(plMatch[1]) : null;
  const st = stMatch ? Number(stMatch[1]) : null;
  return {
    paylinkAmount: pl !== null && Number.isFinite(pl) ? pl : null,
    settlementAmount: st !== null && Number.isFinite(st) ? st : null,
  };
}

function splitCsvLine(line: string): string[] {
  const result: string[] = [];
  let current = '';
  let inQuotes = false;

  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (ch === '"') {
      if (inQuotes && line[i + 1] === '"') {
        current += '"';
        i++;
      } else {
        inQuotes = !inQuotes;
      }
    } else if (ch === ',' && !inQuotes) {
      result.push(current.trim());
      current = '';
    } else {
      current += ch;
    }
  }
  result.push(current.trim());
  return result;
}

function parseSettlementCsv(csvText: string): {
  rows: EditableRecordRow[];
  error?: string;
} {
  const lines = csvText
    .split(/\r?\n/)
    .map((l) => l.trim())
    .filter((l) => l.length > 0);

  if (lines.length === 0) {
    return { rows: [], error: 'The uploaded CSV file is empty.' };
  }

  let startIndex = 0;
  const firstCols = splitCsvLine(lines[0]).map((c) => c.toLowerCase());
  if (
    firstCols[0]?.includes('reference') ||
    firstCols[1]?.includes('amount') ||
    firstCols[2]?.includes('status')
  ) {
    startIndex = 1;
  }

  const parsedRows: EditableRecordRow[] = [];
  for (let i = startIndex; i < lines.length; i++) {
    const cols = splitCsvLine(lines[i]);
    if (cols.length < 3) {
      return {
        rows: [],
        error: `Line ${i + 1} must contain 3 columns: paymentReference, reportedAmount, reportedStatus.`,
      };
    }
    const [ref, amt, status] = cols;
    const numericAmt = Number(amt);
    if (!ref) {
      return { rows: [], error: `Line ${i + 1} is missing a payment reference.` };
    }
    if (!Number.isFinite(numericAmt) || numericAmt <= 0) {
      return {
        rows: [],
        error: `Line ${i + 1} has an invalid amount "${amt}". Must be greater than 0.`,
      };
    }
    parsedRows.push({
      id: `csv-${i}-${Date.now()}`,
      paymentReference: ref,
      reportedAmount: numericAmt.toFixed(2),
      reportedStatus: (status || 'COMPLETED').toUpperCase(),
    });
  }

  if (parsedRows.length === 0) {
    return {
      rows: [],
      error: 'No settlement rows were found below the CSV header.',
    };
  }

  return { rows: parsedRows };
}

export function ReconciliationPage() {
  const queryClient = useQueryClient();
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  // Active Billers (accessible to both SUPPORT and ADMIN via GET /api/billers)
  const billersQuery = useQuery({
    queryKey: QUERY_KEYS.billers,
    queryFn: ({ signal }) => billerApi.getActiveBillers(signal),
  });

  // Run Reconciliation Form State
  const [runBillerId, setRunBillerId] = useState('');
  const [settlementDate, setSettlementDate] = useState(() => getTodayIsoDate());
  const [fileName, setFileName] = useState('');
  const [rows, setRows] = useState<EditableRecordRow[]>([
    {
      id: 'row-initial-1',
      paymentReference: '',
      reportedAmount: '200.00',
      reportedStatus: 'COMPLETED',
    },
  ]);
  const [csvError, setCsvError] = useState('');
  const [runFieldErrors, setRunFieldErrors] = useState<Record<string, string>>({});
  const [runSubmitError, setRunSubmitError] = useState<unknown>(null);

  // Reports Filter & Selection State
  const [filterBillerId, setFilterBillerId] = useState<string>('');
  const [filterDate, setFilterDate] = useState<string>('');
  const [selectedReportId, setSelectedReportId] = useState<number | null>(null);

  useEffect(() => {
    if (!runBillerId && billersQuery.data && billersQuery.data.length > 0) {
      const first = billersQuery.data[0];
      setRunBillerId(String(first.id));
      if (!fileName) {
        setFileName(
          `${first.code.toLowerCase()}_${settlementDate.replace(/-/g, '_')}.csv`,
        );
      }
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [billersQuery.data, runBillerId]);

  const parsedFilterBiller =
    filterBillerId !== '' && Number.isInteger(Number(filterBillerId))
      ? Number(filterBillerId)
      : undefined;
  const parsedFilterDate = filterDate.trim() !== '' ? filterDate.trim() : undefined;

  const reportsQuery = useQuery({
    queryKey: QUERY_KEYS.reconciliationReports(parsedFilterBiller, parsedFilterDate),
    queryFn: ({ signal }) =>
      reconciliationApi.getReports(
        {
          billerId: parsedFilterBiller,
          settlementDate: parsedFilterDate,
        },
        signal,
      ),
  });

  useEffect(() => {
    const list = reportsQuery.data ?? [];
    if (list.length === 0) {
      setSelectedReportId(null);
      return;
    }
    if (
      selectedReportId === null ||
      !list.some((r) => r.settlementFileId === selectedReportId)
    ) {
      setSelectedReportId(list[0].settlementFileId);
    }
  }, [reportsQuery.data, selectedReportId]);

  const selectedReport = useMemo(
    () =>
      (reportsQuery.data ?? []).find(
        (r) => r.settlementFileId === selectedReportId,
      ) ?? null,
    [reportsQuery.data, selectedReportId],
  );

  const runMutation = useMutation({
    mutationFn: reconciliationApi.runReconciliation,
    onSuccess: (report) => {
      setRunSubmitError(null);
      setRunFieldErrors({});
      setCsvError('');
      void queryClient.invalidateQueries({ queryKey: ['reconciliation', 'reports'] });
      setSelectedReportId(report.settlementFileId);

      if (report.differenceCount === 0) {
        toast.success(
          `Reconciliation complete — all ${report.matchedCount} records matched`,
        );
      } else {
        toast.warning(
          `Reconciliation flagged ${report.differenceCount} ${
            report.differenceCount === 1 ? 'discrepancy' : 'discrepancies'
          }`,
        );
      }
    },
    onError: (err) => {
      if (err instanceof ApiError && err.validationErrors) {
        setRunFieldErrors(err.validationErrors);
      } else {
        setRunSubmitError(err);
      }
    },
  });

  const handleDownloadSampleCsv = () => {
    const sample = [
      'paymentReference,reportedAmount,reportedStatus',
      'PAY-37a2453b-b8a8-4af3-98ef-c34fc7884c03,232.50,COMPLETED',
      'PAY-91c04e18-3d2a-49b0-8c11-502fa901d8e4,100.00,COMPLETED',
    ].join('\n');

    const blob = new Blob([sample], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = 'sample_settlement.csv';
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    URL.revokeObjectURL(url);
  };

  const handleCsvFileUpload = async (e: ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    setCsvError('');
    setRunSubmitError(null);

    try {
      const text = await file.text();
      const parsed = parseSettlementCsv(text);
      if (parsed.error) {
        setCsvError(parsed.error);
        return;
      }
      setRows(parsed.rows);
      setFileName(file.name);
      setRunFieldErrors({});
      toast.success(`Loaded ${parsed.rows.length} rows from ${file.name}`);
    } catch {
      setCsvError('Could not read the selected CSV file.');
    } finally {
      if (fileInputRef.current) {
        fileInputRef.current.value = '';
      }
    }
  };

  const handleAddRow = () => {
    setRows((prev) => [
      ...prev,
      {
        id: `row-${Date.now()}-${Math.random()}`,
        paymentReference: '',
        reportedAmount: '100.00',
        reportedStatus: 'COMPLETED',
      },
    ]);
  };

  const handleRemoveRow = (id: string) => {
    if (rows.length <= 1) return;
    setRows((prev) => prev.filter((r) => r.id !== id));
  };

  const handleUpdateRow = (
    id: string,
    field: keyof Omit<EditableRecordRow, 'id'>,
    value: string,
  ) => {
    setRows((prev) =>
      prev.map((r) => (r.id === id ? { ...r, [field]: value } : r)),
    );
    if (runFieldErrors.records) {
      setRunFieldErrors((p) => ({ ...p, records: '' }));
    }
  };

  const handleRunReconciliation = (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault();
    setRunSubmitError(null);
    setCsvError('');

    const nextErrors: Record<string, string> = {};
    const bId = Number(runBillerId);
    if (!runBillerId || !Number.isInteger(bId) || bId <= 0) {
      nextErrors.billerId = 'Please select a billing provider.';
    }
    if (!settlementDate.trim()) {
      nextErrors.settlementDate = 'Please select a settlement date.';
    }
    const cleanFile = fileName.trim();
    if (!cleanFile) {
      nextErrors.fileName = 'Please enter a settlement file name.';
    } else if (cleanFile.length > 260) {
      nextErrors.fileName = 'File name must not exceed 260 characters.';
    }

    const compiledRecords: SettlementRecordItemRequest[] = [];
    for (let i = 0; i < rows.length; i++) {
      const r = rows[i];
      const ref = r.paymentReference.trim();
      const amt = Number(r.reportedAmount);
      const status = r.reportedStatus.trim();

      if (!ref) {
        nextErrors.records = `Row #${i + 1}: please enter a payment reference.`;
        break;
      }
      if (ref.length > 40) {
        nextErrors.records = `Row #${i + 1}: payment reference must not exceed 40 characters.`;
        break;
      }
      if (!r.reportedAmount.trim() || !Number.isFinite(amt) || amt < 0.01) {
        nextErrors.records = `Row #${i + 1}: reported amount must be at least EGP 0.01.`;
        break;
      }
      if (!status) {
        nextErrors.records = `Row #${i + 1}: please specify a reported status.`;
        break;
      }

      compiledRecords.push({
        paymentReference: ref,
        reportedAmount: Math.round(amt * 100) / 100,
        reportedStatus: status.toUpperCase(),
      });
    }

    if (compiledRecords.length === 0 && !nextErrors.records) {
      nextErrors.records = 'Add at least one settlement record before running reconciliation.';
    }

    if (Object.keys(nextErrors).length > 0) {
      setRunFieldErrors(nextErrors);
      return;
    }

    setRunFieldErrors({});
    runMutation.mutate({
      billerId: bId,
      settlementDate: settlementDate.trim(),
      fileName: cleanFile,
      records: compiledRecords,
    });
  };

  return (
    <div className="space-y-8">
      {/* Page Header */}
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
          Settlement Reconciliation
        </h1>
        <p className="text-sm text-[var(--color-ink-secondary)]">
          Compare provider settlement files against PayLink payment records to surface amount, status, missing, or duplicate discrepancies.
        </p>
      </div>

      {/* SECTION 1: RUN RECONCILIATION BATCH */}
      <Card>
        <CardHeader className="border-b border-[var(--color-border-hairline)]">
          <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            <div className="space-y-0.5">
              <CardTitle>Run Settlement Reconciliation</CardTitle>
              <CardDescription>
                Upload a provider CSV file or enter settlement rows manually below.
              </CardDescription>
            </div>

            <div className="flex flex-wrap items-center gap-2 shrink-0">
              <input
                ref={fileInputRef}
                type="file"
                accept=".csv,text/csv"
                onChange={(e) => void handleCsvFileUpload(e)}
                className="hidden"
              />
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={handleDownloadSampleCsv}
                leftIcon={<Download className="h-3.5 w-3.5" />}
              >
                Sample CSV
              </Button>
              <Button
                type="button"
                variant="secondary"
                size="sm"
                onClick={() => fileInputRef.current?.click()}
                leftIcon={<Upload className="h-3.5 w-3.5" />}
              >
                Upload CSV
              </Button>
            </div>
          </div>
        </CardHeader>

        <CardContent className="pt-5">
          <form onSubmit={handleRunReconciliation} noValidate className="space-y-5">
            {runSubmitError !== null && <ErrorBanner error={runSubmitError} />}
            {csvError && (
              <ErrorBanner
                tone="danger"
                title="CSV parsing issue"
                description={csvError}
              />
            )}

            {/* Metadata Inputs */}
            <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
              <div className="space-y-1.5">
                <label
                  htmlFor="recon-biller"
                  className="text-[13px] font-medium text-[var(--color-ink-primary)]"
                >
                  Billing provider
                </label>
                <select
                  id="recon-biller"
                  value={runBillerId}
                  onChange={(e) => {
                    const nextId = e.target.value;
                    setRunBillerId(nextId);
                    const found = (billersQuery.data ?? []).find(
                      (b) => String(b.id) === nextId,
                    );
                    if (found) {
                      setFileName(
                        `${found.code.toLowerCase()}_${settlementDate.replace(/-/g, '_')}.csv`,
                      );
                    }
                    if (runFieldErrors.billerId) {
                      setRunFieldErrors((p) => ({ ...p, billerId: '' }));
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
                {runFieldErrors.billerId && (
                  <p role="alert" className="text-xs text-[var(--color-status-danger-fg)]">
                    {runFieldErrors.billerId}
                  </p>
                )}
              </div>

              <Input
                label="Settlement date"
                type="date"
                value={settlementDate}
                onChange={(e) => {
                  setSettlementDate(e.target.value);
                  if (runFieldErrors.settlementDate) {
                    setRunFieldErrors((p) => ({ ...p, settlementDate: '' }));
                  }
                }}
                error={runFieldErrors.settlementDate}
              />

              <Input
                label="Settlement file name"
                monospace
                placeholder="elec_2026_12_20.csv"
                value={fileName}
                onChange={(e) => {
                  setFileName(e.target.value);
                  if (runFieldErrors.fileName) {
                    setRunFieldErrors((p) => ({ ...p, fileName: '' }));
                  }
                }}
                error={runFieldErrors.fileName}
              />
            </div>

            {/* Editable Settlement Rows Table */}
            <div className="space-y-2.5">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <span className="text-[13px] font-medium text-[var(--color-ink-primary)]">
                  Settlement records ({rows.length}{' '}
                  {rows.length === 1 ? 'row' : 'rows'})
                </span>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  onClick={handleAddRow}
                  leftIcon={<Plus className="h-3.5 w-3.5" />}
                >
                  Add Row
                </Button>
              </div>

              <div className="space-y-2">
                {rows.map((row, idx) => (
                  <div
                    key={row.id}
                    className="grid grid-cols-1 gap-2.5 sm:grid-cols-12 items-end rounded-xl border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-3"
                  >
                    <div className="sm:col-span-5">
                      <Input
                        label={idx === 0 ? 'Payment reference' : undefined}
                        aria-label={`Row ${idx + 1} payment reference`}
                        monospace
                        placeholder="PAY-37a2453b-b8a8-4af3-…"
                        value={row.paymentReference}
                        onChange={(e) =>
                          handleUpdateRow(row.id, 'paymentReference', e.target.value)
                        }
                      />
                    </div>

                    <div className="sm:col-span-3">
                      <Input
                        label={idx === 0 ? 'Reported amount' : undefined}
                        aria-label={`Row ${idx + 1} reported amount`}
                        currencyPrefix="EGP"
                        type="number"
                        inputMode="decimal"
                        min="0.01"
                        step="0.01"
                        value={row.reportedAmount}
                        onChange={(e) =>
                          handleUpdateRow(row.id, 'reportedAmount', e.target.value)
                        }
                      />
                    </div>

                    <div className="sm:col-span-3 space-y-1.5">
                      {idx === 0 && (
                        <span className="block text-[13px] font-medium text-[var(--color-ink-primary)]">
                          Reported status
                        </span>
                      )}
                      <select
                        aria-label={`Row ${idx + 1} reported status`}
                        value={row.reportedStatus}
                        onChange={(e) =>
                          handleUpdateRow(row.id, 'reportedStatus', e.target.value)
                        }
                        className="h-10 w-full rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-3 text-xs font-money font-medium text-[var(--color-ink-primary)] focus:border-[var(--color-brand-accent)] focus:outline-none focus:ring-3 focus:ring-[var(--color-brand-accent)]/20"
                      >
                        {REPORTED_STATUS_OPTIONS.map((st) => (
                          <option key={st} value={st}>
                            {st}
                          </option>
                        ))}
                      </select>
                    </div>

                    <div className="sm:col-span-1 flex justify-end">
                      <Button
                        type="button"
                        variant="ghost"
                        size="md"
                        disabled={rows.length <= 1}
                        aria-label={`Remove row ${idx + 1}`}
                        onClick={() => handleRemoveRow(row.id)}
                      >
                        <Trash2 className="h-4 w-4 text-[var(--color-status-danger-fg)]" />
                      </Button>
                    </div>
                  </div>
                ))}
              </div>

              {runFieldErrors.records && (
                <p role="alert" className="text-xs text-[var(--color-status-danger-fg)]">
                  {runFieldErrors.records}
                </p>
              )}
            </div>

            <div className="flex flex-col-reverse gap-3 sm:flex-row sm:items-center sm:justify-between pt-1">
              <p className="text-xs text-[var(--color-ink-muted)]">
                Each settlement file name can only be processed once per provider.
              </p>
              <Button
                type="submit"
                variant="primary"
                size="lg"
                loading={runMutation.isPending}
                leftIcon={<FileSpreadsheet className="h-4 w-4" />}
              >
                Run Reconciliation Batch
              </Button>
            </div>
          </form>
        </CardContent>
      </Card>

      {/* SECTION 2: RECONCILIATION REPORTS & DISCREPANCY BREAKDOWN */}
      <section className="space-y-4">
        <Card>
          <CardHeader className="border-b border-[var(--color-border-hairline)] pb-4">
            <div className="flex flex-col gap-4 lg:flex-row lg:items-center lg:justify-between">
              <div className="space-y-0.5">
                <CardTitle>Reconciliation Reports</CardTitle>
                <CardDescription>
                  Select any settlement batch below to inspect matched totals and flagged discrepancies.
                </CardDescription>
              </div>

              {/* Filter Bar */}
              <div className="flex flex-wrap items-center gap-2.5">
                <select
                  aria-label="Filter reports by billing provider"
                  value={filterBillerId}
                  onChange={(e) => setFilterBillerId(e.target.value)}
                  className="h-9 rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] px-3 text-xs text-[var(--color-ink-primary)] focus:border-[var(--color-brand-accent)] focus:bg-[var(--color-bg-surface)] focus:outline-none"
                >
                  <option value="">All Providers</option>
                  {(billersQuery.data ?? []).map((b) => (
                    <option key={b.id} value={String(b.id)}>
                      {b.name} ({b.code})
                    </option>
                  ))}
                </select>

                <input
                  type="date"
                  aria-label="Filter reports by settlement date"
                  value={filterDate}
                  onChange={(e) => setFilterDate(e.target.value)}
                  className="h-9 rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] px-3 text-xs font-money text-[var(--color-ink-primary)] focus:border-[var(--color-brand-accent)] focus:bg-[var(--color-bg-surface)] focus:outline-none"
                />

                {(filterBillerId || filterDate) && (
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    onClick={() => {
                      setFilterBillerId('');
                      setFilterDate('');
                    }}
                  >
                    Clear Filters
                  </Button>
                )}

                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  onClick={() => void reportsQuery.refetch()}
                  disabled={reportsQuery.isFetching}
                  leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
                >
                  Refresh
                </Button>
              </div>
            </div>
          </CardHeader>

          {reportsQuery.isLoading ? (
            <div className="p-6 space-y-3 animate-pulse">
              {[1, 2, 3].map((i) => (
                <div key={i} className="h-16 rounded-xl bg-[var(--color-bg-subtle)]" />
              ))}
            </div>
          ) : reportsQuery.isError ? (
            <div className="p-6">
              <ErrorBanner error={reportsQuery.error} />
            </div>
          ) : (reportsQuery.data?.length ?? 0) === 0 ? (
            <div className="py-12 px-6 text-center space-y-2">
              <FileSpreadsheet
                className="mx-auto h-6 w-6 text-[var(--color-ink-muted)]"
                aria-hidden="true"
              />
              <p className="text-sm font-medium text-[var(--color-ink-primary)]">
                No settlement reports found
              </p>
              <p className="text-xs text-[var(--color-ink-secondary)]">
                Run your first reconciliation batch above or clear active filters.
              </p>
            </div>
          ) : (
            <div className="grid grid-cols-1 gap-3 p-5 sm:grid-cols-2 lg:grid-cols-3">
              {reportsQuery.data!.map((rep) => {
                const isSelected = rep.settlementFileId === selectedReportId;
                return (
                  <button
                    key={rep.settlementFileId}
                    type="button"
                    onClick={() => setSelectedReportId(rep.settlementFileId)}
                    className={cn(
                      'flex flex-col justify-between gap-3 rounded-xl border p-4 text-left transition-all cursor-pointer',
                      isSelected
                        ? 'bg-[var(--color-brand-accent-subtle)]/55 border-[var(--color-brand-accent)] ring-2 ring-[var(--color-brand-accent)]/15'
                        : 'bg-[var(--color-bg-canvas)] border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)] hover:bg-[var(--color-bg-surface)]',
                    )}
                  >
                    <div className="space-y-1.5 min-w-0 w-full">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span className="text-xs font-money font-semibold text-[var(--color-ink-primary)] truncate max-w-full">
                          {rep.fileName}
                        </span>
                        <span
                          className={cn(
                            'inline-flex items-center rounded-full border px-2 py-0.5 text-[11px] font-medium shrink-0',
                            getFileStatusBadgeClass(rep.status),
                          )}
                        >
                          {getReconciliationFileStatusLabel(rep.status)}
                        </span>
                      </div>

                      <p className="text-xs text-[var(--color-ink-secondary)]">
                        {rep.billerCode} • Settlement {rep.settlementDate}
                      </p>
                    </div>

                    <div className="grid grid-cols-3 gap-2 rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] px-2.5 py-2 text-center">
                      <div>
                        <p className="text-[10px] uppercase text-[var(--color-ink-muted)]">
                          Records
                        </p>
                        <p className="text-xs font-money font-semibold text-[var(--color-ink-primary)]">
                          {rep.totalRecords}
                        </p>
                      </div>
                      <div>
                        <p className="text-[10px] uppercase text-[var(--color-ink-muted)]">
                          Matched
                        </p>
                        <p className="text-xs font-money font-semibold text-[var(--color-status-completed-fg)]">
                          {rep.matchedCount}
                        </p>
                      </div>
                      <div>
                        <p className="text-[10px] uppercase text-[var(--color-ink-muted)]">
                          Flagged
                        </p>
                        <p
                          className={cn(
                            'text-xs font-money font-semibold',
                            rep.differenceCount > 0
                              ? 'text-[var(--color-status-danger-fg)]'
                              : 'text-[var(--color-ink-muted)]',
                          )}
                        >
                          {rep.differenceCount}
                        </p>
                      </div>
                    </div>
                  </button>
                );
              })}
            </div>
          )}
        </Card>

        {/* Selected Report Discrepancy Breakdown Inspector */}
        {selectedReport && (
          <Card>
            <CardHeader className="border-b border-[var(--color-border-hairline)]">
              <div className="flex flex-wrap items-center justify-between gap-3">
                <div className="space-y-1">
                  <CardTitle className="flex flex-wrap items-center gap-2">
                    <span>Discrepancy Breakdown —</span>
                    <span className="font-money text-sm">{selectedReport.fileName}</span>
                  </CardTitle>
                  <CardDescription>
                    Processed {formatDateTime(selectedReport.receivedAt)} •{' '}
                    {selectedReport.matchedCount} of {selectedReport.totalRecords} records matched cleanly.
                  </CardDescription>
                </div>

                <span
                  className={cn(
                    'inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-medium',
                    getFileStatusBadgeClass(selectedReport.status),
                  )}
                >
                  {selectedReport.status === 'MATCHED' ? (
                    <CheckCircle2 className="h-3.5 w-3.5" aria-hidden="true" />
                  ) : (
                    <AlertTriangle className="h-3.5 w-3.5" aria-hidden="true" />
                  )}
                  {getReconciliationFileStatusLabel(selectedReport.status)}
                </span>
              </div>
            </CardHeader>

            {selectedReport.discrepancies.length === 0 ? (
              <CardContent className="py-10 text-center space-y-2">
                <div className="mx-auto flex h-10 w-10 items-center justify-center rounded-full bg-[var(--color-status-completed-bg)] text-[var(--color-status-completed-fg)] border border-[var(--color-status-completed-bdr)]">
                  <CheckCircle2 className="h-5 w-5" aria-hidden="true" />
                </div>
                <p className="text-sm font-semibold text-[var(--color-ink-primary)]">
                  Zero discrepancies detected
                </p>
                <p className="text-xs text-[var(--color-ink-secondary)]">
                  Every settlement record in {selectedReport.fileName} reconciled cleanly against PayLink payments.
                </p>
              </CardContent>
            ) : (
              <>
                {/* Desktop Discrepancies Table */}
                <div className="hidden md:block overflow-x-auto">
                  <table className="w-full border-collapse text-left">
                    <thead>
                      <tr className="border-b border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)]">
                        <th className="py-2.5 pl-6 pr-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                          Payment Reference
                        </th>
                        <th className="py-2.5 px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                          Discrepancy Type
                        </th>
                        <th className="py-2.5 px-3 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                          Diagnostic Detail
                        </th>
                        <th className="py-2.5 px-3 text-right text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                          PayLink Amount
                        </th>
                        <th className="py-2.5 px-3 text-right text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                          Reported Amount
                        </th>
                        <th className="py-2.5 pl-3 pr-6 text-right text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--color-ink-muted)]">
                          Lookup
                        </th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[var(--color-border-hairline)]">
                      {selectedReport.discrepancies.map((diff: ReconciliationDifferenceDto) => {
                        const { paylinkAmount, settlementAmount } =
                          parseAmountsFromDetail(diff.detail);

                        return (
                          <tr
                            key={diff.differenceId}
                            className="hover:bg-[var(--color-bg-canvas)]/70 transition-colors"
                          >
                            <td className="py-3.5 pl-6 pr-3 text-xs font-money font-medium text-[var(--color-ink-primary)]">
                              {diff.paymentReference || '—'}
                            </td>
                            <td className="py-3.5 px-3">
                              <span
                                className={cn(
                                  'inline-flex items-center rounded-md border px-2 py-0.5 text-xs font-medium whitespace-nowrap',
                                  getDiffBadgeClass(diff.differenceType),
                                )}
                              >
                                {getReconciliationDiffLabel(diff.differenceType)}
                              </span>
                            </td>
                            <td className="py-3.5 px-3 text-xs text-[var(--color-ink-secondary)] max-w-md">
                              {diff.detail}
                            </td>
                            <td className="py-3.5 px-3 text-right">
                              {paylinkAmount !== null ? (
                                <MoneyAmount amount={paylinkAmount} currency="EGP" />
                              ) : (
                                <span className="text-xs font-money text-[var(--color-ink-muted)]">
                                  —
                                </span>
                              )}
                            </td>
                            <td className="py-3.5 px-3 text-right">
                              {settlementAmount !== null ? (
                                <MoneyAmount
                                  amount={settlementAmount}
                                  currency="EGP"
                                  tone={
                                    diff.differenceType === 'AMOUNT_MISMATCH'
                                      ? 'danger'
                                      : 'default'
                                  }
                                />
                              ) : (
                                <span className="text-xs font-money text-[var(--color-ink-muted)]">
                                  —
                                </span>
                              )}
                            </td>
                            <td className="py-3.5 pl-3 pr-6 text-right">
                              {diff.paymentReference &&
                              diff.differenceType !== 'MISSING_IN_PAYLINK' ? (
                                <Link
                                  to={`/support/payments?ref=${encodeURIComponent(diff.paymentReference)}`}
                                  className="inline-flex items-center gap-1 text-xs font-medium text-[var(--color-brand-accent)] hover:text-[var(--color-brand-accent-hover)]"
                                >
                                  <span>Timeline</span>
                                  <ArrowUpRight className="h-3.5 w-3.5" aria-hidden="true" />
                                </Link>
                              ) : (
                                <span className="text-xs text-[var(--color-ink-muted)]">
                                  —
                                </span>
                              )}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>

                {/* Mobile Stacked Discrepancy Cards (Zero clipping at 390px) */}
                <div className="md:hidden divide-y divide-[var(--color-border-hairline)]">
                  {selectedReport.discrepancies.map((diff: ReconciliationDifferenceDto) => {
                    const { paylinkAmount, settlementAmount } =
                      parseAmountsFromDetail(diff.detail);

                    return (
                      <div key={diff.differenceId} className="p-4 space-y-2.5">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <span
                            className={cn(
                              'inline-flex items-center rounded-md border px-2 py-0.5 text-xs font-medium',
                              getDiffBadgeClass(diff.differenceType),
                            )}
                          >
                            {getReconciliationDiffLabel(diff.differenceType)}
                          </span>

                          {diff.paymentReference &&
                            diff.differenceType !== 'MISSING_IN_PAYLINK' && (
                              <Link
                                to={`/support/payments?ref=${encodeURIComponent(diff.paymentReference)}`}
                                className="inline-flex items-center gap-1 text-xs font-medium text-[var(--color-brand-accent)]"
                              >
                                <span>Timeline</span>
                                <ArrowUpRight className="h-3.5 w-3.5" />
                              </Link>
                            )}
                        </div>

                        {diff.paymentReference && (
                          <p className="font-money text-xs font-medium text-[var(--color-ink-primary)] break-all">
                            {diff.paymentReference}
                          </p>
                        )}

                        <p className="text-xs text-[var(--color-ink-secondary)] leading-relaxed">
                          {diff.detail}
                        </p>

                        {(paylinkAmount !== null || settlementAmount !== null) && (
                          <div className="grid grid-cols-2 gap-2 rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] p-2.5">
                            <div>
                              <p className="text-[10px] font-semibold uppercase text-[var(--color-ink-muted)]">
                                PayLink
                              </p>
                              {paylinkAmount !== null ? (
                                <MoneyAmount
                                  amount={paylinkAmount}
                                  currency="EGP"
                                  size="sm"
                                />
                              ) : (
                                <span className="text-xs font-money text-[var(--color-ink-muted)]">
                                  —
                                </span>
                              )}
                            </div>
                            <div className="text-right">
                              <p className="text-[10px] font-semibold uppercase text-[var(--color-ink-muted)]">
                                Reported
                              </p>
                              {settlementAmount !== null ? (
                                <MoneyAmount
                                  amount={settlementAmount}
                                  currency="EGP"
                                  size="sm"
                                  tone={
                                    diff.differenceType === 'AMOUNT_MISMATCH'
                                      ? 'danger'
                                      : 'default'
                                  }
                                />
                              ) : (
                                <span className="text-xs font-money text-[var(--color-ink-muted)]">
                                  —
                                </span>
                              )}
                            </div>
                          </div>
                        )}
                      </div>
                    );
                  })}
                </div>
              </>
            )}
          </Card>
        )}
      </section>
    </div>
  );
}
