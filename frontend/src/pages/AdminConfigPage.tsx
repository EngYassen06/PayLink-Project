import { useMemo, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Check, RefreshCw, RotateCcw, Search, SlidersHorizontal } from 'lucide-react';
import { toast } from 'sonner';
import type { SystemConfigResponse } from '@/types/api';
import {
  Button,
  Card,
  CardDescription,
  CardHeader,
  CardTitle,
  ErrorBanner,
} from '@/components/ui';
import { adminApi, QUERY_KEYS } from '@/lib/api';
import { cn } from '@/lib/cn';
import { formatConfigKeyTitle, formatDateTime } from '@/lib/format';

export function AdminConfigPage() {
  const queryClient = useQueryClient();

  const [searchTerm, setSearchTerm] = useState('');
  const [draftValues, setDraftValues] = useState<Record<string, string>>({});
  const [rowErrors, setRowErrors] = useState<Record<string, string>>({});

  const configQuery = useQuery({
    queryKey: QUERY_KEYS.adminConfig,
    queryFn: ({ signal }) => adminApi.getConfigs(signal),
  });

  const updateMutation = useMutation({
    mutationFn: ({
      configKey,
      configValue,
    }: {
      configKey: string;
      configValue: string;
    }) => adminApi.updateConfig(configKey, { configValue }),
    onSuccess: (updated) => {
      queryClient.setQueryData<SystemConfigResponse[]>(
        QUERY_KEYS.adminConfig,
        (old) =>
          old
            ? old.map((item) =>
                item.configKey === updated.configKey ? updated : item,
              )
            : [updated],
      );
      setDraftValues((prev) => {
        const copy = { ...prev };
        delete copy[updated.configKey];
        return copy;
      });
      setRowErrors((prev) => {
        const copy = { ...prev };
        delete copy[updated.configKey];
        return copy;
      });
      toast.success(`Saved "${formatConfigKeyTitle(updated.configKey)}"`);
    },
    onError: (err, vars) => {
      const msg =
        err instanceof Error ? err.message : 'Unable to save this setting.';
      setRowErrors((prev) => ({ ...prev, [vars.configKey]: msg }));
      toast.error(msg);
    },
  });

  const filteredConfigs = useMemo(() => {
    const list = configQuery.data ?? [];
    const term = searchTerm.trim().toLowerCase();
    if (!term) return list;
    return list.filter(
      (cfg) =>
        cfg.configKey.toLowerCase().includes(term) ||
        (cfg.description ?? '').toLowerCase().includes(term) ||
        cfg.valueType.toLowerCase().includes(term),
    );
  }, [configQuery.data, searchTerm]);

  const handleSaveRow = (cfg: SystemConfigResponse) => {
    const rawDraft = draftValues[cfg.configKey] ?? cfg.configValue;
    const trimmed = rawDraft.trim();
    if (!trimmed) {
      setRowErrors((prev) => ({
        ...prev,
        [cfg.configKey]: 'Value cannot be empty.',
      }));
      return;
    }
    if (trimmed.length > 500) {
      setRowErrors((prev) => ({
        ...prev,
        [cfg.configKey]: 'Maximum 500 characters.',
      }));
      return;
    }
    const vt = cfg.valueType.toUpperCase();
    if ((vt === 'DECIMAL' || vt === 'NUMBER') && !Number.isFinite(Number(trimmed))) {
      setRowErrors((prev) => ({
        ...prev,
        [cfg.configKey]: 'Please enter a valid numeric value.',
      }));
      return;
    }
    if ((vt === 'INTEGER' || vt === 'INT') && !Number.isInteger(Number(trimmed))) {
      setRowErrors((prev) => ({
        ...prev,
        [cfg.configKey]: 'Please enter a whole number.',
      }));
      return;
    }

    setRowErrors((prev) => {
      const copy = { ...prev };
      delete copy[cfg.configKey];
      return copy;
    });
    updateMutation.mutate({
      configKey: cfg.configKey,
      configValue: trimmed,
    });
  };

  return (
    <div className="space-y-6">
      {/* Page Header */}
      <div className="space-y-1">
        <h1 className="text-2xl font-semibold tracking-[-0.02em] text-[var(--color-ink-primary)]">
          System Config
        </h1>
        <p className="text-sm text-[var(--color-ink-secondary)]">
          Adjust platform spending limits, fraud velocity thresholds, and runtime controls in real time.
        </p>
      </div>

      <Card>
        <CardHeader className="border-b border-[var(--color-border-hairline)] pb-4">
          <div className="flex flex-col gap-3 sm:flex-row sm:items-center sm:justify-between">
            <div className="space-y-0.5">
              <CardTitle>Runtime Parameters</CardTitle>
              <CardDescription>
                Edit any parameter value inline and save changes per row.
              </CardDescription>
            </div>

            <div className="relative w-full sm:w-72">
              <Search
                className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[var(--color-ink-muted)]"
                aria-hidden="true"
              />
              <input
                type="search"
                aria-label="Filter configuration settings"
                placeholder="Filter settings…"
                value={searchTerm}
                onChange={(e) => setSearchTerm(e.target.value)}
                className="h-9 w-full rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-canvas)] pl-9 pr-3 text-xs text-[var(--color-ink-primary)] placeholder:text-[var(--color-ink-muted)] focus:border-[var(--color-brand-accent)] focus:bg-[var(--color-bg-surface)] focus:outline-none focus:ring-3 focus:ring-[var(--color-brand-accent)]/20"
              />
            </div>
          </div>
        </CardHeader>

        {configQuery.isLoading ? (
          <div className="p-6 space-y-3 animate-pulse">
            {[1, 2, 3, 4].map((i) => (
              <div key={i} className="h-16 w-full rounded-lg bg-[var(--color-bg-subtle)]" />
            ))}
          </div>
        ) : configQuery.isError ? (
          <div className="p-6 space-y-3">
            <ErrorBanner error={configQuery.error} />
            <Button
              variant="outline"
              size="sm"
              onClick={() => void configQuery.refetch()}
              leftIcon={<RefreshCw className="h-3.5 w-3.5" />}
            >
              Retry loading settings
            </Button>
          </div>
        ) : filteredConfigs.length === 0 ? (
          <div className="py-12 px-6 text-center space-y-2">
            <SlidersHorizontal
              className="mx-auto h-6 w-6 text-[var(--color-ink-muted)]"
              aria-hidden="true"
            />
            <p className="text-sm font-medium text-[var(--color-ink-primary)]">
              No matching configuration parameters
            </p>
            <p className="text-xs text-[var(--color-ink-secondary)]">
              Try clearing your filter query above.
            </p>
          </div>
        ) : (
          <div className="divide-y divide-[var(--color-border-hairline)]">
            {filteredConfigs.map((cfg) => {
              const currentVal = draftValues[cfg.configKey] ?? cfg.configValue;
              const isModified = currentVal.trim() !== cfg.configValue;
              const isSavingThis =
                updateMutation.isPending &&
                updateMutation.variables?.configKey === cfg.configKey;
              const rowErr = rowErrors[cfg.configKey];

              return (
                <div
                  key={cfg.configKey}
                  className={cn(
                    'p-5 sm:px-6 flex flex-col gap-4 lg:flex-row lg:items-center lg:justify-between transition-colors',
                    isModified && 'bg-[var(--color-brand-accent-subtle)]/35',
                  )}
                >
                  {/* Setting Metadata */}
                  <div className="min-w-0 flex-1 space-y-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <span className="text-sm font-semibold text-[var(--color-ink-primary)]">
                        {formatConfigKeyTitle(cfg.configKey)}
                      </span>
                      <span className="rounded border border-[var(--color-border-hairline)] bg-[var(--color-bg-subtle)] px-1.5 py-0.5 text-[10px] font-money font-medium text-[var(--color-ink-secondary)]">
                        {cfg.valueType}
                      </span>
                      <span className="text-xs font-money text-[var(--color-ink-muted)] break-all">
                        {cfg.configKey}
                      </span>
                    </div>

                    {cfg.description && (
                      <p className="text-xs text-[var(--color-ink-secondary)] leading-relaxed">
                        {cfg.description}
                      </p>
                    )}

                    {cfg.updatedAt && (
                      <p className="text-[11px] text-[var(--color-ink-muted)]">
                        Last updated {formatDateTime(cfg.updatedAt)}
                        {cfg.updatedBy !== null ? ` by Admin #${cfg.updatedBy}` : ''}
                      </p>
                    )}
                  </div>

                  {/* Inline Value Editor + Save Action */}
                  <div className="flex flex-col gap-1.5 sm:w-auto lg:w-[340px] shrink-0">
                    <div className="flex items-center gap-2">
                      <input
                        type="text"
                        aria-label={`Value for ${cfg.configKey}`}
                        value={currentVal}
                        onChange={(e) => {
                          const next = e.target.value;
                          setDraftValues((prev) => ({
                            ...prev,
                            [cfg.configKey]: next,
                          }));
                          if (rowErr) {
                            setRowErrors((prev) => {
                              const copy = { ...prev };
                              delete copy[cfg.configKey];
                              return copy;
                            });
                          }
                        }}
                        className={cn(
                          'h-9 flex-1 min-w-0 rounded-lg bg-[var(--color-bg-surface)] px-3 text-sm font-money text-[var(--color-ink-primary)] border transition-all focus:outline-none',
                          rowErr
                            ? 'border-[var(--color-status-danger-fg)] focus:ring-3 focus:ring-[var(--color-status-danger-fg)]/15'
                            : isModified
                              ? 'border-[var(--color-brand-accent)] focus:ring-3 focus:ring-[var(--color-brand-accent)]/20'
                              : 'border-[var(--color-border-hairline)] hover:border-[var(--color-border-strong)] focus:border-[var(--color-brand-accent)] focus:ring-3 focus:ring-[var(--color-brand-accent)]/20',
                        )}
                      />

                      {isModified && (
                        <button
                          type="button"
                          onClick={() =>
                            setDraftValues((prev) => {
                              const copy = { ...prev };
                              delete copy[cfg.configKey];
                              return copy;
                            })
                          }
                          title="Revert unsaved edit"
                          aria-label="Revert unsaved edit"
                          className="flex h-9 w-9 shrink-0 items-center justify-center rounded-lg border border-[var(--color-border-hairline)] bg-[var(--color-bg-surface)] text-[var(--color-ink-secondary)] hover:bg-[var(--color-bg-subtle)] cursor-pointer"
                        >
                          <RotateCcw className="h-3.5 w-3.5" aria-hidden="true" />
                        </button>
                      )}

                      <Button
                        type="button"
                        variant={isModified ? 'secondary' : 'outline'}
                        size="sm"
                        className="h-9 shrink-0"
                        disabled={!isModified || isSavingThis}
                        loading={isSavingThis}
                        onClick={() => handleSaveRow(cfg)}
                        leftIcon={<Check className="h-3.5 w-3.5" />}
                      >
                        Save
                      </Button>
                    </div>

                    {rowErr && (
                      <p role="alert" className="text-xs text-[var(--color-status-danger-fg)]">
                        {rowErr}
                      </p>
                    )}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </Card>
    </div>
  );
}
