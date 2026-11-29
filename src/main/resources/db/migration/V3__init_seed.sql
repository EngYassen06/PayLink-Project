/* =====================================================================
   PayLink - seed.sql                                      (MySQL edition)
   Run order : after schema.sql and indexes.sql.
   Re-runnable: every INSERT is guarded (WHERE NOT EXISTS), nothing is updated or deleted.

   NOT seeded on purpose (no fake or demo data): users, customer/agent wallets, payments,
   ledger entries, top-ups, notifications, settlement files, promotions, biller interactions.
   The first ADMIN user must be created through the application's own registration/bootstrap
   path (it needs a real password hash).

   The file has two parts. Do not confuse them:
     PART A - MANDATORY STRUCTURAL DATA : the application cannot work without it and it is not
              meant to be edited through the admin screens.
     PART B - CONFIGURABLE SEED DATA    : initial values taken from the project brief (sections
              2.4, 2.5, 2.6). They are DEFAULTS an admin may edit later (FR-6, FR-24). Loading
              a value here does NOT decide how it is applied; every semantic that the team has
              not confirmed is listed in database-design-notes.md, section 9
              ("Implementation Assumptions - Pending Confirmation").
   ===================================================================== */

SET NAMES utf8mb4 COLLATE utf8mb4_0900_bin;
USE paylink;

START TRANSACTION;

/* =====================================================================
   PART A - MANDATORY STRUCTURAL DATA
   ===================================================================== */

/* A1. The single PLATFORM wallet (holds PayLink's fee income).
   user_id stays NULL: CK_wallet_type_user requires it for PLATFORM, and the functional unique index
   UX_wallet_single_platform guarantees there is never a second one (MySQL allows many NULLs in
   UQ_wallet_user_id, so that constraint alone could not). The NOT EXISTS guard keeps re-runs harmless. */
INSERT INTO wallet (user_id, wallet_type, currency)
SELECT NULL, 'PLATFORM', 'EGP' FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM wallet WHERE wallet_type = 'PLATFORM');

/* =====================================================================
   PART B - CONFIGURABLE SEED DATA (values from the brief)
   ===================================================================== */

/* ---------------------------------------------------------------------
   B1. system_config  (brief 2.5 "put them in configuration, not in code")
   - updated_by is NULL = seeded by migration (approved team decision).
   - config_value is text; value_type says how the application must parse it.
   - Rates are FRACTIONS (0.40 = 40 %), same convention as the rate columns.
   - Only the NUMBERS are stored. How a number is applied (bill vs bill + fee, calendar vs
     rolling day, what "more than 5" counts, whether offsets are cumulative, ...) is NOT
     encoded in a key name, default or constraint.
   --------------------------------------------------------------------- */
INSERT INTO system_config (config_key, updated_by, config_value, value_type, description)
SELECT v.config_key, NULL, v.config_value, v.value_type, v.description
FROM (
SELECT 'payment.global_min_amount', '5', 'DECIMAL', 'Global minimum single payment, EGP (brief 2.5). Service ranges must be narrower or equal.'
UNION ALL SELECT 'payment.global_max_amount', '10000', 'DECIMAL', 'Global maximum single payment, EGP (brief 2.5). Service ranges must be narrower or equal.'
UNION ALL SELECT 'limit.daily.basic', '5000', 'DECIMAL', 'Daily payment limit, EGP, BASIC accounts (brief 2.5). Day definition and amount basis: open question.'
UNION ALL SELECT 'limit.daily.verified', '30000', 'DECIMAL', 'Daily payment limit, EGP, VERIFIED accounts (brief 2.5). Day definition and amount basis: open question.'
UNION ALL SELECT 'commission.agent_rate', '0.40', 'DECIMAL', 'Agent commission as a fraction of the service fee (brief 2.5: 40 %). Rounding: open question.'
UNION ALL SELECT 'velocity.max_payments', '5', 'INTEGER', 'Velocity rule threshold (brief 2.5: "more than 5 payments"). Counting rules: open question.'
UNION ALL SELECT 'velocity.window_seconds', '60', 'INTEGER', 'Velocity rule window in seconds (brief 2.5). Window semantics: open question.'
UNION ALL SELECT 'velocity.block_minutes', '10', 'INTEGER', 'Duration of an automatic velocity block in minutes (brief 2.5). Early lifting: open question.'
UNION ALL SELECT 'biller.default_timeout_seconds', '10', 'INTEGER', 'Biller timeout in seconds for live billers (brief 2.5). Used when biller.timeout_seconds IS NULL.'
UNION ALL SELECT 'retry.unknown.offsets_minutes', '1,5,15', 'STRING', 'Re-query schedule for Unknown payments (brief 2.5: after 1, 5 and 15 minutes). Cumulative vs from-last-attempt: open question.'
UNION ALL SELECT 'retry.unknown.max_attempts', '3', 'INTEGER', 'Maximum re-queries of an Unknown payment (brief 2.5). Attempt-counting convention: open question.'
UNION ALL SELECT 'notification.max_retries', '3', 'INTEGER', 'Retries of a failed SMS/email before UNDELIVERED (brief 2.5). Counting convention: open question.'
) AS v (config_key, config_value, value_type, description)
WHERE NOT EXISTS (SELECT 1 FROM system_config c WHERE c.config_key = v.config_key);

/* ---------------------------------------------------------------------
   B2. fee_rule + fee_tier  (brief 2.5 / FR-16)
   - FIXED       : 2.50 EGP, shared by electricity and water.
   - PERCENTAGE  : 1.5 % (stored as 0.015), minimum fee 1 EGP. Rounding: open question - nothing here rounds.
   - TIERED      : 2 EGP up to 200, 4 EGP above. upper_bound is an INCLUSIVE edge in this seed
                   ("up to 200" read literally); tier-edge semantics are listed as an assumption.
   --------------------------------------------------------------------- */
INSERT INTO fee_rule (name, rule_type, fixed_amount, percentage_rate, min_fee)
SELECT v.name, v.rule_type, v.fixed_amount, v.percentage_rate, v.min_fee
FROM (
  SELECT 'Fixed 2.50 EGP' AS name, 'FIXED' AS rule_type, 2.50 AS fixed_amount, NULL AS percentage_rate, NULL AS min_fee
  UNION ALL SELECT 'Percentage 1.5% (minimum 1 EGP)', 'PERCENTAGE', NULL, 0.015, 1.00
  UNION ALL SELECT 'Tiered 2 EGP / 4 EGP', 'TIERED', NULL, NULL, NULL
) AS v
WHERE NOT EXISTS (SELECT 1 FROM fee_rule r WHERE r.name = v.name);

INSERT INTO fee_tier (fee_rule_id, upper_bound, fee_amount)
SELECT r.fee_rule_id, t.upper_bound, t.fee_amount
FROM fee_rule AS r
JOIN (
  SELECT 200.00 AS upper_bound, 2.00 AS fee_amount
  UNION ALL SELECT NULL, 4.00
) AS t ON 1 = 1
WHERE r.name = 'Tiered 2 EGP / 4 EGP'
  AND NOT EXISTS (SELECT 1 FROM fee_tier x WHERE x.fee_rule_id = r.fee_rule_id);

/* ---------------------------------------------------------------------
   B3. biller  (brief 2.4)
   - NetCo is seeded INACTIVE: the brief's Phase-1 deliverable is "at least three mock billers
     (ElectroCo, AquaCo, TopUpNet)"; the team decides when NetCo goes live.
   - timeout_seconds NULL = use biller.default_timeout_seconds; callback_wait_seconds NULL
     (TopUpNet callback timeout is an open question - no value invented).
   --------------------------------------------------------------------- */
INSERT INTO biller (code, name, integration_type, is_active, timeout_seconds, callback_wait_seconds)
SELECT v.code, v.name, v.integration_type, v.is_active, NULL, NULL
FROM (
  SELECT 'ELECTROCO' AS code, 'ElectroCo' AS name, 'REST_JSON' AS integration_type, 1 AS is_active
  UNION ALL SELECT 'AQUACO',    'AquaCo',   'SOAP_XML',   1
  UNION ALL SELECT 'TOPUPNET',  'TopUpNet', 'ASYNC_REST', 1
  UNION ALL SELECT 'NETCO',     'NetCo',    'BATCH_CSV',  0
) AS v
WHERE NOT EXISTS (SELECT 1 FROM biller b WHERE b.code = v.code);

/* ---------------------------------------------------------------------
   B4. biller_service  (brief 2.4 / 2.5)
   - min/max = the GLOBAL range (5..10,000) as the starting point. They are valid (the service
     range must lie inside the global one) and do not narrow anything on the team's behalf.
   --------------------------------------------------------------------- */
INSERT INTO biller_service (biller_id, fee_rule_id, code, name, category, min_amount, max_amount, is_active)
SELECT b.biller_id, r.fee_rule_id, v.code, v.name, v.category, 5.00, 10000.00, v.is_active
FROM (
  SELECT 'ELECTROCO' AS biller_code, 'ELECTRICITY_BILL' AS code, 'Electricity bill' AS name, 'ELECTRICITY' AS category,
         'Fixed 2.50 EGP' AS fee_rule_name, 1 AS is_active
  UNION ALL SELECT 'AQUACO',   'WATER_BILL',    'Water bill',    'WATER',    'Fixed 2.50 EGP',                  1
  UNION ALL SELECT 'TOPUPNET', 'MOBILE_TOPUP',  'Mobile top-up', 'MOBILE',   'Percentage 1.5% (minimum 1 EGP)', 1
  UNION ALL SELECT 'NETCO',    'INTERNET_BILL', 'Internet bill', 'INTERNET', 'Tiered 2 EGP / 4 EGP',            0
) AS v
JOIN biller   AS b ON b.code = v.biller_code
JOIN fee_rule AS r ON r.name = v.fee_rule_name
WHERE NOT EXISTS (SELECT 1 FROM biller_service s WHERE s.biller_id = b.biller_id AND s.code = v.code);

/* ---------------------------------------------------------------------
   B5. service_input_field
   Only the two inputs the brief itself names are seeded: "meter number" (electricity inquiry,
   2.4) and "phone number" (mobile top-up, brief section on Biller Catalog). The inputs of the
   water and internet services are NOT defined by the brief and are left for the team (no
   invented field names or validation patterns). validation_pattern stays NULL.
   --------------------------------------------------------------------- */
INSERT INTO service_input_field (service_id, field_key, label, data_type, is_required, validation_pattern, display_order, is_active)
SELECT s.service_id, v.field_key, v.label, v.data_type, 1, NULL, 1, 1
FROM (
  SELECT 'ELECTRICITY_BILL' AS service_code, 'meter_number' AS field_key, 'Meter number' AS label, 'TEXT' AS data_type
  UNION ALL SELECT 'MOBILE_TOPUP', 'phone_number', 'Phone number', 'TEXT'
) AS v
JOIN biller_service AS s ON s.code = v.service_code
WHERE NOT EXISTS (SELECT 1 FROM service_input_field f WHERE f.service_id = s.service_id AND f.field_key = v.field_key);

COMMIT;
