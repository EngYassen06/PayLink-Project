/* =====================================================================
   PayLink - indexes.sql                                   (MySQL edition)
   Run order : 1) schema.sql   2) indexes.sql   3) seed.sql
   Why this is a separate file
     * schema.sql = correctness (what the database GUARANTEES). indexes.sql = performance
       (how fast it answers). Dropping or rebuilding an index never changes what data is
       legal, so the two can be reviewed, tuned and re-run independently.
     * Indexes are the part most likely to change after load testing (NFR: 100 payments/s);
       keeping them apart keeps those changes out of the constraint history.
     * Every index that EXISTS BECAUSE OF a constraint (PRIMARY KEY, UNIQUE, the two UX_ functional
       unique indexes) stays in schema.sql; this file holds only extra, non-constraint indexes.

   What is indexed
     1. Foreign-key columns. InnoDB creates a missing FK index automatically (named after the
        constraint) and silently drops it again when a usable index is created later - so running this
        file after schema.sql replaces those anonymous indexes with the named, query-shaped ones below.
        They are listed explicitly so the index set is visible, reviewable and independent of that
        implicit behaviour.
     2. A small number of lookup paths named by the brief (balance, history, retry worker, outbox,
        notification retry, reconciliation, settlement matching).
   Nothing here decides an open question: the daily-limit / velocity index covers the columns involved
   whatever the final definition is (calendar vs rolling day, bill vs bill + fee) and carries both amounts.

   MySQL differences from the SQL Server edition (notes section 8)
     * No filtered indexes: sparse nullable FK columns get an ordinary index (NULLs are indexed; harmless).
       Queue-style lookups lead with the status column instead of "WHERE status = 'PENDING'".
     * No INCLUDE columns: covering columns are appended as trailing key columns.
   ===================================================================== */

USE paylink;

/* ---------------- Accounts & Wallet ---------------- */

/* account lookup of "is this user blocked right now?" (fraud-check chain) */
CREATE INDEX IX_account_block_user ON account_block (user_id, blocked_at DESC, blocked_until, unblocked_at);

CREATE INDEX IX_account_block_blocked_by ON account_block (blocked_by);

CREATE INDEX IX_account_block_unblocked_by ON account_block (unblocked_by);

CREATE INDEX IX_top_up_wallet ON top_up (wallet_id, created_at DESC);

CREATE INDEX IX_top_up_agent ON top_up (agent_id);

/* balance = SUM(deltas) per wallet (FR-5); covering, so the sum never touches the table */
CREATE INDEX IX_ledger_entry_wallet ON ledger_entry (wallet_id, created_at DESC, available_delta, held_delta, entry_type);

CREATE INDEX IX_ledger_entry_payment ON ledger_entry (payment_id);

/* Ledger rows of one top-up are found through UQ_ledger_entry_top_up (UNIQUE constraint created in
   schema.sql because it enforces the approved 0..1 cardinality; notes IA-9). No extra index here. */

/* ---------------- Fees, billers, promotions ---------------- */

CREATE INDEX IX_biller_service_fee_rule ON biller_service (fee_rule_id);
/* (biller_id, ...) is already the left edge of UQ_biller_service_biller_code. */

/* active promotion lookup per biller; no rule about inclusivity is implied */
CREATE INDEX IX_promotion_biller ON promotion (biller_id, starts_at, ends_at, is_enabled);

/* ---------------- Payments ---------------- */

/* history screens, daily-limit and velocity checks. trailing key columns carry both amounts and the
   status so the check can be answered whichever definition the team picks. (customer_id, idempotency_key)
   is already unique-indexed, but cannot serve a date-ordered scan. */
CREATE INDEX IX_payment_customer_created ON payment (customer_id, created_at DESC, status, bill_amount, fee_amount);

CREATE INDEX IX_payment_agent_created ON payment (agent_id, created_at DESC);

/* CFK1 (wallet_id, customer_id): InnoDB needs an index starting with exactly these columns, in this order */
CREATE INDEX IX_payment_wallet_customer ON payment (wallet_id, customer_id);
CREATE INDEX IX_payment_service ON payment (service_id, created_at DESC);
CREATE INDEX IX_payment_promotion ON payment (promotion_id);

/* retry / re-query worker: "which waiting payments are due?" */
CREATE INDEX IX_payment_next_action ON payment (next_action_at, payment_id);

/* operational lists per status (support screens, reconciliation of Unknown payments) */
CREATE INDEX IX_payment_status ON payment (status, created_at DESC);

/* CFK2 (payment_id, service_id): the PK (payment_id, field_id) cannot serve it, so it gets its own index */
CREATE INDEX IX_payment_input_value_payment_service ON payment_input_value (payment_id, service_id);

/* CFK3 (field_id, service_id) */
CREATE INDEX IX_payment_input_value_field_service ON payment_input_value (field_id, service_id);

CREATE INDEX IX_payment_status_history_changed_by ON payment_status_history (changed_by);

/* ---------------- Integrations ---------------- */

CREATE INDEX IX_biller_interaction_biller ON biller_interaction (biller_id, occurred_at DESC);

CREATE INDEX IX_biller_interaction_payment ON biller_interaction (payment_id, occurred_at DESC);

/* CFK4: all deliveries of one callback event */
CREATE INDEX IX_biller_interaction_callback_event ON biller_interaction (biller_id, callback_event_key);

/* outbox publisher polls only unpublished rows (payment_id is covered by UQ_outbox_event_payment_type) */
CREATE INDEX IX_outbox_event_pending ON outbox_event (status, created_at, outbox_id);

/* ---------------- Notifications & operations ---------------- */

CREATE INDEX IX_notification_user ON notification (user_id, created_at DESC);

/* notification retry worker (payment_id is covered by the left edge of the UQ) */
CREATE INDEX IX_notification_pending ON notification (status, created_at, notification_id);

CREATE INDEX IX_audit_log_actor ON audit_log (actor_user_id, created_at DESC);

/* "show me the history of this entity" - audit review screens */
CREATE INDEX IX_audit_log_entity ON audit_log (entity_type, entity_id, created_at DESC);

CREATE INDEX IX_system_config_updated_by ON system_config (updated_by);

/* ---------------- Settlement & reconciliation ---------------- */

CREATE INDEX IX_settlement_record_file ON settlement_record (settlement_file_id);

/* CFK5 and the matching step "payment_reference = ?" */
CREATE INDEX IX_settlement_record_payment_reference ON settlement_record (payment_reference);

CREATE INDEX IX_settlement_record_payment ON settlement_record (payment_id, payment_reference);

CREATE INDEX IX_reconciliation_difference_file ON reconciliation_difference (settlement_file_id);

CREATE INDEX IX_reconciliation_difference_record ON reconciliation_difference (settlement_record_id);

CREATE INDEX IX_reconciliation_difference_payment ON reconciliation_difference (payment_id);

CREATE INDEX IX_reconciliation_difference_reviewed_by ON reconciliation_difference (reviewed_by);

/* support queue: unresolved differences */
CREATE INDEX IX_reconciliation_difference_open ON reconciliation_difference (review_status, created_at, difference_id);
