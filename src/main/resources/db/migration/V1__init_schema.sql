/* =====================================================================
   PayLink - schema.sql                                    (MySQL edition)
   Target      : MySQL 8.0.17 or later (8.0 / 8.4 LTS), InnoDB, utf8mb4.
                 Needs: CHECK enforcement (8.0.16), functional unique indexes (8.0.13),
                 expression DEFAULTs (8.0.13), NO PAD binary collation utf8mb4_0900_bin (8.0.17).
                 MariaDB is NOT a supported target (different collations / functional-index syntax).
   Baseline    : approved Logical ERD (paylink-erd.puml) = Database Design v4
   Contents    : 24 tables, PK / FK / composite FK / UNIQUE / CHECK / DEFAULT constraints,
                 2 functional unique indexes and 10 append-only triggers.
   Run order   : 1) schema.sql   2) indexes.sql   3) seed.sql
   Preconditions: connect with a user that may CREATE DATABASE, CREATE TRIGGER and REFERENCES.
                  The sql_mode must keep MySQL's default STRICT_TRANS_TABLES (do not run with
                  ANSI_QUOTES or without strict mode).
   Atomicity   : MySQL DDL is NOT transactional - each CREATE TABLE commits by itself, so this script
                 cannot be rolled back as a whole. Run it once on an empty database; if it stops
                 half-way run   DROP DATABASE paylink;   and start again.
   Verification: this MySQL edition was executed on MySQL 8.0 (see notes section 10).

   Constraint tags used in comments
     [BRIEF]  rule stated in the project brief
     [V4]     rule approved in Database Design v4 / the ERD
     [Q-xx]   the constraint touches an open question; it follows the approved v4 text
              and is a separate named constraint so it can be altered (see
              database-design-notes.md, section 9)

   Naming      : PK_<table> (documentary: MySQL always calls a primary key PRIMARY),
                 FK_<child>_<parent>[_<role>], UQ_<table>_<columns>, UX_<table>_<rule> (functional
                 unique index), CK_<table>_<rule>, TR_<table>_no_update / _no_delete.  IX_* live in
                 indexes.sql.  All names are <= 64 characters (MySQL limit).
   No ON DELETE / ON UPDATE actions are used anywhere (RESTRICT / NO ACTION): financial history
   must never disappear through a cascading delete.
   Collation   : tables default to utf8mb4_0900_bin (exact, case-sensitive: codes, statuses, keys,
                 references). users.email alone is utf8mb4_0900_ai_ci (IA-7).
   ===================================================================== */

SET NAMES utf8mb4 COLLATE utf8mb4_0900_bin;

CREATE DATABASE IF NOT EXISTS paylink
    DEFAULT CHARACTER SET utf8mb4 DEFAULT COLLATE utf8mb4_0900_bin;
USE paylink;

/* ---------------------------------------------------------------------
   GROUP 1 - ACCOUNTS & WALLET
   --------------------------------------------------------------------- */

CREATE TABLE users (
    user_id             INT           NOT NULL AUTO_INCREMENT,
    full_name           VARCHAR(150) NOT NULL,
    phone               VARCHAR(20)   NOT NULL,
    email               VARCHAR(254)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,   -- case-insensitive on purpose (IA-7)
    password_hash       VARCHAR(255)  NOT NULL,
    role                VARCHAR(10)   NOT NULL,
    verification_level  VARCHAR(10)   NULL,
    created_at          DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_users PRIMARY KEY (user_id),
    CONSTRAINT UQ_users_phone UNIQUE (phone),                      -- [V4] NOT NULL, so NULL handling is irrelevant
    CONSTRAINT UQ_users_email UNIQUE (email),                      -- [V4] NOT NULL (A19); unique ignoring case/accents (IA-7)
    CONSTRAINT CK_users_role CHECK (role IN ('CUSTOMER','AGENT','ADMIN','SUPPORT')),                 -- [BRIEF]
    CONSTRAINT CK_users_verification_level_domain
        CHECK (verification_level IS NULL OR verification_level IN ('BASIC','VERIFIED')),            -- [BRIEF]
    CONSTRAINT CK_users_verification_level_role                    -- [V4] level exists exactly for customers
        CHECK ((role = 'CUSTOMER' AND verification_level IS NOT NULL)
            OR (role <> 'CUSTOMER' AND verification_level IS NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE wallet (
    wallet_id    INT          NOT NULL AUTO_INCREMENT,
    user_id      INT          NULL,                                -- NULL only for the PLATFORM wallet
    wallet_type  VARCHAR(10)  NOT NULL,
    currency     CHAR(3)      NOT NULL
        DEFAULT ('EGP'),
    created_at   DATETIME(3) NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_wallet PRIMARY KEY (wallet_id),
    /* [V4] UNIQUE on a NULLABLE column. MySQL (InnoDB) treats NULLs as DISTINCT inside a UNIQUE
       index, so this constraint allows ANY number of rows with user_id IS NULL. It still gives the
       approved 0..1 relationship: a user owns at most one wallet. "At most one PLATFORM wallet"
       therefore needs its own guard: UX_wallet_single_platform below (notes IA-12, section 8). */
    CONSTRAINT UQ_wallet_user_id UNIQUE (user_id),
    /* [V4] FK target for the composite FK payment(wallet_id, customer_id) -> wallet(wallet_id, user_id). */
    CONSTRAINT UQ_wallet_wallet_id_user_id UNIQUE (wallet_id, user_id),
    CONSTRAINT FK_wallet_users FOREIGN KEY (user_id) REFERENCES users (user_id),
    CONSTRAINT CK_wallet_type CHECK (wallet_type IN ('CUSTOMER','AGENT','PLATFORM')),                -- [V4]
    CONSTRAINT CK_wallet_type_user                                  -- [V4] PLATFORM <=> no user
        CHECK ((wallet_type = 'PLATFORM' AND user_id IS NULL)
            OR (wallet_type <> 'PLATFORM' AND user_id IS NOT NULL)),
    CONSTRAINT CK_wallet_currency CHECK (currency = 'EGP'),                                          -- [BRIEF] EGP only
    /* [V4] one PLATFORM wallet. Functional unique index (MySQL 8.0.13+): the expression is 1 for a
       PLATFORM row and NULL for every other row; NULLs never collide, so only a second PLATFORM row fails.
       It is an index, not a column: the ERD attribute list is unchanged. */
    UNIQUE INDEX UX_wallet_single_platform ((CASE WHEN wallet_type = 'PLATFORM' THEN 1 END))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE account_block (
    block_id       INT           NOT NULL AUTO_INCREMENT,
    user_id        INT           NOT NULL,
    blocked_by     INT           NULL,                              -- NULL = automatic (VELOCITY) block
    unblocked_by   INT           NULL,
    block_type     VARCHAR(10)   NOT NULL,
    reason         VARCHAR(500) NOT NULL,
    blocked_at     DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    blocked_until  DATETIME(3)  NULL,                              -- NULL = until manually lifted
    unblocked_at   DATETIME(3)  NULL,
    CONSTRAINT PK_account_block PRIMARY KEY (block_id),
    CONSTRAINT FK_account_block_user FOREIGN KEY (user_id) REFERENCES users (user_id),
    CONSTRAINT FK_account_block_blocked_by FOREIGN KEY (blocked_by) REFERENCES users (user_id),
    CONSTRAINT FK_account_block_unblocked_by FOREIGN KEY (unblocked_by) REFERENCES users (user_id),
    CONSTRAINT CK_account_block_type CHECK (block_type IN ('MANUAL','VELOCITY')),                    -- [V4]
    CONSTRAINT CK_account_block_type_actor                          -- [V4] manual => human actor, velocity => none
        CHECK ((block_type = 'MANUAL' AND blocked_by IS NOT NULL)
            OR (block_type = 'VELOCITY' AND blocked_by IS NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE top_up (
    top_up_id          BIGINT        NOT NULL AUTO_INCREMENT,
    wallet_id          INT           NOT NULL,                      -- the credited (customer) wallet
    agent_id           INT           NULL,                          -- processing agent, AGENT_CASH only
    method             VARCHAR(15)   NOT NULL,
    amount             DECIMAL(18,2) NOT NULL,
    status             VARCHAR(10)   NOT NULL,
    gateway_reference  VARCHAR(100)  NULL,                          -- simulated token only, never card data
    created_at         DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_top_up PRIMARY KEY (top_up_id),
    CONSTRAINT FK_top_up_wallet FOREIGN KEY (wallet_id) REFERENCES wallet (wallet_id),
    CONSTRAINT FK_top_up_agent FOREIGN KEY (agent_id) REFERENCES users (user_id),
    CONSTRAINT CK_top_up_method CHECK (method IN ('SIMULATED_CARD','AGENT_CASH')),                   -- [BRIEF] FR-4
    CONSTRAINT CK_top_up_status CHECK (status IN ('PENDING','COMPLETED','FAILED')),                  -- [V4]
    CONSTRAINT CK_top_up_amount_positive CHECK (amount > 0),                                         -- [V4]
    CONSTRAINT CK_top_up_method_agent                               -- [V4] agent_id set exactly for agent cash
        CHECK ((method = 'AGENT_CASH' AND agent_id IS NOT NULL)
            OR (method <> 'AGENT_CASH' AND agent_id IS NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

/* ---------------------------------------------------------------------
   GROUP 3 (created early because biller_service depends on it) - FEES & PROMOTIONS
   --------------------------------------------------------------------- */

CREATE TABLE fee_rule (
    fee_rule_id      INT           NOT NULL AUTO_INCREMENT,
    name             VARCHAR(100) NOT NULL,
    rule_type        VARCHAR(12)   NOT NULL,
    fixed_amount     DECIMAL(18,2) NULL,
    percentage_rate  DECIMAL(9,6)  NULL,        -- stored as a FRACTION (0.015 = 1.5 %), see notes IA-2
    min_fee          DECIMAL(18,2) NULL,
    created_at       DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_fee_rule PRIMARY KEY (fee_rule_id),
    CONSTRAINT CK_fee_rule_type CHECK (rule_type IN ('FIXED','PERCENTAGE','TIERED')),                -- [BRIEF] 2.6
    CONSTRAINT CK_fee_rule_type_columns                             -- [V4] which columns belong to which rule type
        CHECK ((rule_type = 'FIXED'      AND fixed_amount IS NOT NULL AND percentage_rate IS NULL AND min_fee IS NULL)
            OR (rule_type = 'PERCENTAGE' AND percentage_rate IS NOT NULL AND fixed_amount IS NULL)
            OR (rule_type = 'TIERED'     AND fixed_amount IS NULL AND percentage_rate IS NULL AND min_fee IS NULL)),
    CONSTRAINT CK_fee_rule_non_negative
        CHECK ((fixed_amount IS NULL OR fixed_amount >= 0)
           AND (percentage_rate IS NULL OR percentage_rate >= 0)
           AND (min_fee IS NULL OR min_fee >= 0))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE fee_tier (
    tier_id      INT           NOT NULL AUTO_INCREMENT,
    fee_rule_id  INT           NOT NULL,
    upper_bound  DECIMAL(18,2) NULL,           -- INCLUSIVE upper edge; NULL = open-ended top band
    fee_amount   DECIMAL(18,2) NOT NULL,
    created_at   DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_fee_tier PRIMARY KEY (tier_id),
    CONSTRAINT FK_fee_tier_fee_rule FOREIGN KEY (fee_rule_id) REFERENCES fee_rule (fee_rule_id),
    /* [V4] UNIQUE on a NULLABLE column. MySQL treats NULLs as distinct, so this constraint only stops
       two bands with the same non-NULL upper_bound. "At most one open-ended band per rule" is the second
       guard UX_fee_tier_single_open_band. That the open band EXISTS is an application rule. */
    CONSTRAINT UQ_fee_tier_rule_upper_bound UNIQUE (fee_rule_id, upper_bound),
    UNIQUE INDEX UX_fee_tier_single_open_band ((CASE WHEN upper_bound IS NULL THEN fee_rule_id END)),
    CONSTRAINT CK_fee_tier_upper_bound_positive CHECK (upper_bound IS NULL OR upper_bound > 0),     -- [V4]
    CONSTRAINT CK_fee_tier_fee_non_negative CHECK (fee_amount >= 0)                                  -- [V4]
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE biller (
    biller_id              INT           NOT NULL AUTO_INCREMENT,
    code                   VARCHAR(30)   NOT NULL,
    name                   VARCHAR(100) NOT NULL,
    integration_type       VARCHAR(15)   NOT NULL,
    is_active              BOOLEAN           NOT NULL,
    timeout_seconds        INT           NULL,        -- NULL = use the configured default
    callback_wait_seconds  INT           NULL,        -- asynchronous billers only; value not defined by the brief (Q21)
    created_at             DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_biller PRIMARY KEY (biller_id),
    CONSTRAINT UQ_biller_code UNIQUE (code),
    CONSTRAINT CK_biller_integration_type
        CHECK (integration_type IN ('REST_JSON','SOAP_XML','ASYNC_REST','BATCH_CSV')),               -- [V4]
    CONSTRAINT CK_biller_timeout_positive
        CHECK ((timeout_seconds IS NULL OR timeout_seconds > 0)
           AND (callback_wait_seconds IS NULL OR callback_wait_seconds > 0))                         -- [V4]
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE biller_service (
    service_id   INT           NOT NULL AUTO_INCREMENT,
    biller_id    INT           NOT NULL,
    fee_rule_id  INT           NOT NULL,
    code         VARCHAR(50)   NOT NULL,
    name         VARCHAR(100) NOT NULL,
    category     VARCHAR(30)   NOT NULL,
    min_amount   DECIMAL(18,2) NOT NULL,
    max_amount   DECIMAL(18,2) NOT NULL,
    is_active    BOOLEAN           NOT NULL,
    created_at   DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_biller_service PRIMARY KEY (service_id),
    CONSTRAINT FK_biller_service_biller FOREIGN KEY (biller_id) REFERENCES biller (biller_id),
    CONSTRAINT FK_biller_service_fee_rule FOREIGN KEY (fee_rule_id) REFERENCES fee_rule (fee_rule_id),
    CONSTRAINT UQ_biller_service_biller_code UNIQUE (biller_id, code),                               -- [V4]
    /* [V4] Structural only. "Service range must lie inside the global 5..10,000 range" lives in
       system_config (text values) and is validated by the application (notes, section 7). */
    CONSTRAINT CK_biller_service_amount_range CHECK (min_amount > 0 AND min_amount <= max_amount)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE service_input_field (
    field_id            INT           NOT NULL AUTO_INCREMENT,
    service_id          INT           NOT NULL,
    field_key           VARCHAR(50)   NOT NULL,
    label               VARCHAR(100) NOT NULL,
    data_type           VARCHAR(20)   NOT NULL,
    is_required         BOOLEAN           NOT NULL,
    validation_pattern  VARCHAR(255)  NULL,
    display_order       INT           NOT NULL,
    is_active           BOOLEAN           NOT NULL,
    created_at          DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_service_input_field PRIMARY KEY (field_id),
    CONSTRAINT FK_service_input_field_service FOREIGN KEY (service_id) REFERENCES biller_service (service_id),
    CONSTRAINT UQ_service_input_field_service_key UNIQUE (service_id, field_key),                    -- [V4]
    /* [V4] FK target for the composite FK payment_input_value(field_id, service_id) -> here (CFK3). */
    CONSTRAINT UQ_service_input_field_field_service UNIQUE (field_id, service_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE promotion (
    promotion_id  INT           NOT NULL AUTO_INCREMENT,
    biller_id     INT           NOT NULL,
    name          VARCHAR(100) NOT NULL,
    starts_at     DATETIME(3)  NOT NULL,
    ends_at       DATETIME(3)  NOT NULL,
    is_enabled    BOOLEAN           NOT NULL,
    created_at    DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_promotion PRIMARY KEY (promotion_id),
    CONSTRAINT FK_promotion_biller FOREIGN KEY (biller_id) REFERENCES biller (biller_id),
    /* [V4] ordering only. v4 wrote ends_at > starts_at; >= is used because promotion start/end
       inclusivity is an open question (a one-day promotion stored as date-only start = end would be
       legal under an inclusive reading). Notes IA-11. */
    CONSTRAINT CK_promotion_window CHECK (ends_at >= starts_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

/* ---------------------------------------------------------------------
   GROUP 2 - PAYMENTS & BILLERS
   --------------------------------------------------------------------- */

CREATE TABLE payment (
    payment_id          BIGINT        NOT NULL AUTO_INCREMENT,
    customer_id         INT           NOT NULL,
    agent_id            INT           NULL,                         -- NULL = self-service payment
    wallet_id           INT           NOT NULL,
    service_id          INT           NOT NULL,
    promotion_id        INT           NULL,                         -- set only if a promotion zeroed the fee
    payment_reference   VARCHAR(40)   CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,   -- exact, case-sensitive match
    idempotency_key     VARCHAR(64)   CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    bill_amount         DECIMAL(18,2) NOT NULL,
    fee_amount          DECIMAL(19,4) NOT NULL,                     -- snapshot of the fee applied; 4 decimals so the DB never rounds (Q7, IA-1)
    status              VARCHAR(12)   NOT NULL,
    failure_code        VARCHAR(50)   NULL,
    failure_message     VARCHAR(500) NULL,
    biller_reference    VARCHAR(100)  NULL,                         -- informational only; not used for matching (TD-3)
    commission_rate     DECIMAL(9,6)  NULL,                         -- snapshot, fraction (0.40 = 40 %)
    commission_amount   DECIMAL(19,4) NULL,                         -- snapshot; 4 decimals so the DB never rounds (commission rounding open, IA-1)
    retry_count         INT           NOT NULL
        DEFAULT (0),
    next_action_at      DATETIME(3)  NULL,
    created_at          DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    updated_at          DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),   -- insert default only; the application sets it on every UPDATE
    CONSTRAINT PK_payment PRIMARY KEY (payment_id),

    CONSTRAINT FK_payment_customer FOREIGN KEY (customer_id) REFERENCES users (user_id),
    CONSTRAINT FK_payment_agent FOREIGN KEY (agent_id) REFERENCES users (user_id),
    /* CFK1 [V4] a payment can only use a wallet that belongs to its own customer. A PLATFORM wallet
       (user_id NULL) can never match. */
    CONSTRAINT FK_payment_wallet_customer FOREIGN KEY (wallet_id, customer_id)
        REFERENCES wallet (wallet_id, user_id),
    CONSTRAINT FK_payment_service FOREIGN KEY (service_id) REFERENCES biller_service (service_id),
    CONSTRAINT FK_payment_promotion FOREIGN KEY (promotion_id) REFERENCES promotion (promotion_id),

    CONSTRAINT UQ_payment_reference UNIQUE (payment_reference),                                     -- [BRIEF] unique reference
    CONSTRAINT UQ_payment_customer_idempotency UNIQUE (customer_id, idempotency_key),               -- [BRIEF] idempotency (A4)
    CONSTRAINT UQ_payment_payment_service UNIQUE (payment_id, service_id),                          -- FK target for CFK2
    CONSTRAINT UQ_payment_payment_reference UNIQUE (payment_id, payment_reference),                 -- FK target for CFK5

    CONSTRAINT CK_payment_status CHECK (status IN
        ('Initiated','FundsHeld','SentToBiller','Completed','Failed','Unknown','Rejected','Refunded')),  -- [BRIEF] 2.5
    CONSTRAINT CK_payment_bill_amount_positive CHECK (bill_amount > 0),                              -- [V4]
    CONSTRAINT CK_payment_fee_non_negative CHECK (fee_amount >= 0),                                  -- [V4]
    CONSTRAINT CK_payment_agent_not_customer CHECK (agent_id IS NULL OR agent_id <> customer_id),    -- [V4]
    CONSTRAINT CK_payment_commission_snapshot                       -- [V4] snapshots only for agent payments, amount needs rate
        CHECK ((agent_id IS NOT NULL OR (commission_rate IS NULL AND commission_amount IS NULL))
           AND (commission_amount IS NULL OR commission_rate IS NOT NULL)),
    CONSTRAINT CK_payment_commission_non_negative
        CHECK ((commission_rate IS NULL OR commission_rate >= 0)
           AND (commission_amount IS NULL OR commission_amount >= 0)),
    CONSTRAINT CK_payment_retry_count_non_negative CHECK (retry_count >= 0)                          -- [V4] no upper bound (Q20)
    /* Two checks that v4 section 4.3 lists are deliberately NOT created here, because each would
       hard-code an answer to an open question (notes IA-8, section 7.5):
         - next_action_at only in SentToBiller/Unknown  -> depends on Q13 (NetCo), Q14/Q21 (TopUpNet wait)
         - failure_code required for Rejected/Failed/Refunded -> depends on Q1 and Q23
       The application enforces both today; each becomes one ALTER ... ADD CONSTRAINT once decided. */
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE ledger_entry (
    entry_id         BIGINT        NOT NULL AUTO_INCREMENT,
    wallet_id        INT           NOT NULL,
    payment_id       BIGINT        NULL,
    top_up_id        BIGINT        NULL,
    entry_type       VARCHAR(20)   NOT NULL,
    available_delta  DECIMAL(19,4) NOT NULL,      -- signed; 4 decimals so computed amounts are never rounded by the DB (IA-1)
    held_delta       DECIMAL(19,4) NOT NULL,      -- signed
    posting_key      VARCHAR(100)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,   -- built by the application (A18)
    created_at       DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_ledger_entry PRIMARY KEY (entry_id),
    CONSTRAINT FK_ledger_entry_wallet FOREIGN KEY (wallet_id) REFERENCES wallet (wallet_id),
    CONSTRAINT FK_ledger_entry_payment FOREIGN KEY (payment_id) REFERENCES payment (payment_id),
    CONSTRAINT FK_ledger_entry_top_up FOREIGN KEY (top_up_id) REFERENCES top_up (top_up_id),
    /* [V4] one NOT NULL key per ledger row instead of UNIQUE over nullable payment_id/top_up_id:
       prevents duplicate postings and behaves identically on every DBMS. */
    CONSTRAINT UQ_ledger_entry_posting_key UNIQUE (posting_key),
    /* [V4] top_up -> ledger_entry is 0..1 (a top-up produces at most one TOPUP row). On MySQL a plain
       UNIQUE over the nullable top_up_id is exactly right: payment rows (NULL) never collide. (On SQL
       Server this needed a filtered index - see notes section 8.) Notes IA-9. */
    CONSTRAINT UQ_ledger_entry_top_up UNIQUE (top_up_id),
    /* [Q1] REFUND is deliberately NOT in this list: whether a Completed payment can be refunded is
       open. Adding it later is an ALTER of this constraint and CK_ledger_entry_sign_rules. */
    CONSTRAINT CK_ledger_entry_type CHECK (entry_type IN
        ('TOPUP','HOLD','HOLD_RELEASE','CHARGE','FEE_INCOME','COMMISSION')),
    CONSTRAINT CK_ledger_entry_one_source                           -- [V4] a payment entry XOR a top-up entry
        CHECK ((payment_id IS NOT NULL AND top_up_id IS NULL)
            OR (payment_id IS NULL AND top_up_id IS NOT NULL)),
    CONSTRAINT CK_ledger_entry_topup_source                         -- [V4] TOPUP <=> top_up_id
        CHECK ((entry_type = 'TOPUP' AND top_up_id IS NOT NULL)
            OR (entry_type <> 'TOPUP' AND top_up_id IS NULL)),
    /* [V4] Sign rules of ONE row. Nothing here requires a payment's rows to net to zero
       (A10/A11: top-up sources and biller payouts are outside the ledger). T = bill + fee. */
    CONSTRAINT CK_ledger_entry_sign_rules
        CHECK ((entry_type = 'TOPUP'        AND available_delta > 0 AND held_delta = 0)
            OR (entry_type = 'HOLD'         AND held_delta > 0     AND available_delta = -held_delta)
            OR (entry_type = 'HOLD_RELEASE' AND held_delta < 0     AND available_delta = -held_delta)
            OR (entry_type = 'CHARGE'       AND available_delta = 0 AND held_delta < 0)
            OR (entry_type = 'FEE_INCOME'   AND available_delta > 0 AND held_delta = 0)
            OR (entry_type = 'COMMISSION'   AND held_delta = 0     AND available_delta <> 0))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE payment_input_value (
    payment_id  BIGINT        NOT NULL,
    field_id    INT           NOT NULL,
    service_id  INT           NOT NULL,                             -- carried only to make both composite FKs possible
    `value`     VARCHAR(255) NOT NULL,                         -- back-quoted for safety: VALUE is a keyword
    created_at  DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_payment_input_value PRIMARY KEY (payment_id, field_id),
    /* CFK2 [V4] the value belongs to a payment of THIS service. */
    CONSTRAINT FK_payment_input_value_payment_service FOREIGN KEY (payment_id, service_id)
        REFERENCES payment (payment_id, service_id),
    /* CFK3 [V4] the field belongs to the SAME service. Together with CFK2: a payment can only
       carry inputs for fields of the service it pays. */
    CONSTRAINT FK_payment_input_value_field_service FOREIGN KEY (field_id, service_id)
        REFERENCES service_input_field (field_id, service_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE payment_status_history (
    history_id   BIGINT       NOT NULL AUTO_INCREMENT,
    payment_id   BIGINT       NOT NULL,
    changed_by   INT          NULL,                                 -- NULL = the system
    from_status  VARCHAR(12)  NULL,                                 -- NULL only for the first row
    to_status    VARCHAR(12)  NOT NULL,
    `trigger`    VARCHAR(40)  NOT NULL,                             -- TRIGGER is a reserved word in MySQL: always back-quoted
    changed_at   DATETIME(3) NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_payment_status_history PRIMARY KEY (history_id),
    CONSTRAINT FK_payment_status_history_payment FOREIGN KEY (payment_id) REFERENCES payment (payment_id),
    CONSTRAINT FK_payment_status_history_changed_by FOREIGN KEY (changed_by) REFERENCES users (user_id),
    CONSTRAINT UQ_payment_status_history_payment_to UNIQUE (payment_id, to_status),                  -- [V4] approved ERD; assumes no status is entered twice (notes IA-6)
    CONSTRAINT CK_payment_status_history_from CHECK (from_status IS NULL OR from_status IN
        ('Initiated','FundsHeld','SentToBiller','Completed','Failed','Unknown','Rejected','Refunded')),
    CONSTRAINT CK_payment_status_history_to CHECK (to_status IN
        ('Initiated','FundsHeld','SentToBiller','Completed','Failed','Unknown','Rejected','Refunded')),
    /* [BRIEF 2.5 / FR-11][Q1][Q15][Q23] Only the two rules that are true under EVERY open reading:
       the first row of a payment has no from_status and is 'Initiated', and a row records a real change.
       v4 section 4.3 also listed a CHECK over the brief's 9 allowed (from,to) pairs. It is deliberately
       NOT created: it would reject Completed->Refunded (Q1), FundsHeld->Failed or Rejected->Refunded
       (Q15/Q23) and so decide those questions in the database. The application validates transitions
       (notes IA-8, section 7.1); the one-statement CHECK is kept ready in notes section 7.1. */
    CONSTRAINT CK_payment_status_history_initial CHECK ((from_status IS NULL AND to_status = 'Initiated') OR (from_status IS NOT NULL AND to_status <> 'Initiated')),
    CONSTRAINT CK_payment_status_history_changed CHECK (from_status IS NULL OR from_status <> to_status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

/* ---------------------------------------------------------------------
   GROUP 4 - INTEGRATIONS & CALLBACKS
   --------------------------------------------------------------------- */

CREATE TABLE callback_event (
    biller_id          INT          NOT NULL,
    event_key          VARCHAR(200) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    key_source         VARCHAR(20)  NOT NULL,
    first_received_at  DATETIME(3) NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    /* [V4] The primary key IS the deduplication guard: the first INSERT of (biller_id, event_key)
       wins, a second one raises a unique-violation (handled by the application, see notes 7.4).
       Both key columns are NOT NULL, so NULL handling is irrelevant here. Comparison is exact
       (utf8mb4_0900_bin is a NO PAD collation: case- and trailing-space-sensitive). */
    CONSTRAINT PK_callback_event PRIMARY KEY (biller_id, event_key),
    CONSTRAINT FK_callback_event_biller FOREIGN KEY (biller_id) REFERENCES biller (biller_id),
    CONSTRAINT CK_callback_event_key_source CHECK (key_source IN ('BILLER_EVENT_ID','DERIVED'))      -- [V4]
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE biller_interaction (
    interaction_id      BIGINT        NOT NULL AUTO_INCREMENT,
    biller_id           INT           NOT NULL,
    payment_id          BIGINT        NULL,                         -- NULL for unmatched callbacks
    kind                VARCHAR(15)   NOT NULL,
    outcome             VARCHAR(25)   NOT NULL,
    biller_error_code   VARCHAR(50)   NULL,
    external_event_id   VARCHAR(200)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,       -- raw value exactly as received
    callback_event_key  VARCHAR(200)  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL,       -- set only for callbacks
    raw_payload         MEDIUMTEXT NULL,
    occurred_at         DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_biller_interaction PRIMARY KEY (interaction_id),
    CONSTRAINT FK_biller_interaction_biller FOREIGN KEY (biller_id) REFERENCES biller (biller_id),
    CONSTRAINT FK_biller_interaction_payment FOREIGN KEY (payment_id) REFERENCES payment (payment_id),
    /* CFK4 [V4] a callback row points at its event AND the biller must match. MySQL (MATCH SIMPLE) skips
       the check when callback_event_key is NULL (non-callback rows). */
    CONSTRAINT FK_biller_interaction_callback_event FOREIGN KEY (biller_id, callback_event_key)
        REFERENCES callback_event (biller_id, event_key),
    /* Deliberately NO unique constraint: this table is an append-only LOG; every delivery,
       including duplicates, must be insertable (hard case 6). */
    CONSTRAINT CK_biller_interaction_kind CHECK (kind IN ('PAYMENT_REQUEST','STATUS_QUERY','CALLBACK')),   -- [V4]
    CONSTRAINT CK_biller_interaction_outcome CHECK (outcome IN
        ('CONFIRMED','REFUSED','TIMEOUT','ACCEPTED','DUPLICATE_IGNORED','IGNORED_FINAL_STATE','UNMATCHED')), -- [V4]
    CONSTRAINT CK_biller_interaction_key_only_callback CHECK (callback_event_key IS NULL OR kind = 'CALLBACK'),  -- [V4]
    CONSTRAINT CK_biller_interaction_duplicate_has_key
        CHECK (outcome <> 'DUPLICATE_IGNORED' OR callback_event_key IS NOT NULL)                     -- [V4]
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE outbox_event (
    outbox_id     BIGINT        NOT NULL AUTO_INCREMENT,
    payment_id    BIGINT        NOT NULL,
    event_type    VARCHAR(25)   NOT NULL,
    status        VARCHAR(10)   NOT NULL
        DEFAULT ('PENDING'),
    published_at  DATETIME(3)  NULL,
    payload       MEDIUMTEXT NULL,
    created_at    DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_outbox_event PRIMARY KEY (outbox_id),
    CONSTRAINT FK_outbox_event_payment FOREIGN KEY (payment_id) REFERENCES payment (payment_id),
    CONSTRAINT UQ_outbox_event_payment_type UNIQUE (payment_id, event_type),                         -- [V4] (A17)
    CONSTRAINT CK_outbox_event_type CHECK (event_type IN
        ('PAYMENT_FUNDS_HELD','PAYMENT_COMPLETED','PAYMENT_FAILED')),                                -- [V4][Q1][Q23]
    CONSTRAINT CK_outbox_event_status CHECK (status IN ('PENDING','PUBLISHED'))                      -- [V4]
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

/* ---------------------------------------------------------------------
   GROUP 5 - NOTIFICATIONS & OPERATIONS
   --------------------------------------------------------------------- */

CREATE TABLE notification (
    notification_id  BIGINT       NOT NULL AUTO_INCREMENT,
    user_id          INT          NOT NULL,
    payment_id       BIGINT       NOT NULL,                         -- payment notifications only (A23)
    channel          VARCHAR(5)   NOT NULL,
    event_type       VARCHAR(40)  NOT NULL,                         -- open list (templates/events undefined): no CHECK
    status           VARCHAR(12)  NOT NULL
        DEFAULT ('PENDING'),
    created_at       DATETIME(3) NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_notification PRIMARY KEY (notification_id),
    CONSTRAINT FK_notification_user FOREIGN KEY (user_id) REFERENCES users (user_id),
    CONSTRAINT FK_notification_payment FOREIGN KEY (payment_id) REFERENCES payment (payment_id),
    CONSTRAINT UQ_notification_payment_user_event_channel
        UNIQUE (payment_id, user_id, event_type, channel),                                           -- [V4] at-least-once outbox delivery
    CONSTRAINT CK_notification_channel CHECK (channel IN ('SMS','EMAIL','PUSH')),                    -- [BRIEF]
    CONSTRAINT CK_notification_status CHECK (status IN ('PENDING','SENT','UNDELIVERED'))             -- [V4]
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE notification_attempt (
    attempt_id       BIGINT        NOT NULL AUTO_INCREMENT,
    notification_id  BIGINT        NOT NULL,
    attempt_number   INT           NOT NULL,                        -- counting convention open (Q11): no range CHECK
    attempted_at     DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    outcome          VARCHAR(30)   NOT NULL,
    error_detail     VARCHAR(500) NULL,
    CONSTRAINT PK_notification_attempt PRIMARY KEY (attempt_id),
    CONSTRAINT FK_notification_attempt_notification FOREIGN KEY (notification_id)
        REFERENCES notification (notification_id),
    CONSTRAINT UQ_notification_attempt_number UNIQUE (notification_id, attempt_number)               -- [V4]
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE audit_log (
    audit_id       BIGINT         NOT NULL AUTO_INCREMENT,
    actor_user_id  INT            NULL,                             -- NULL = SYSTEM
    actor_type     VARCHAR(6)     NOT NULL,
    action         VARCHAR(60)    NOT NULL,
    entity_type    VARCHAR(60)    NOT NULL,
    entity_id      VARCHAR(100)   NOT NULL,                         -- text: audited keys are BIGINT, INT or VARCHAR (system_config)
    reason         VARCHAR(500)  NOT NULL,
    old_value      VARCHAR(2000) NULL,
    new_value      VARCHAR(2000) NULL,
    created_at     DATETIME(3)   NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_audit_log PRIMARY KEY (audit_id),
    CONSTRAINT FK_audit_log_actor FOREIGN KEY (actor_user_id) REFERENCES users (user_id),
    /* (entity_type, entity_id) is a polymorphic reference: deliberately NOT a foreign key [V4]. */
    CONSTRAINT CK_audit_log_actor_type CHECK (actor_type IN ('USER','SYSTEM')),                      -- [V4]
    CONSTRAINT CK_audit_log_actor_consistent                        -- [V4] "NULL actor means SYSTEM"
        CHECK ((actor_type = 'USER' AND actor_user_id IS NOT NULL)
            OR (actor_type = 'SYSTEM' AND actor_user_id IS NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE system_config (
    config_key    VARCHAR(100)  NOT NULL,
    updated_by    INT           NULL,                               -- NULL = seeded by migration (team decision)
    config_value  VARCHAR(500) NOT NULL,
    value_type    VARCHAR(20)   NOT NULL,
    description   VARCHAR(500) NOT NULL,
    updated_at    DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    created_at    DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_system_config PRIMARY KEY (config_key),
    CONSTRAINT FK_system_config_updated_by FOREIGN KEY (updated_by) REFERENCES users (user_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

/* ---------------------------------------------------------------------
   GROUP 6 - SETTLEMENT & RECONCILIATION
   --------------------------------------------------------------------- */

CREATE TABLE settlement_file (
    settlement_file_id  INT          NOT NULL AUTO_INCREMENT,
    biller_id           INT          NOT NULL,
    settlement_date     DATE         NOT NULL,                      -- calendar date as reported; time zone not resolved (Q12)
    file_name           VARCHAR(260) NOT NULL,
    received_at         DATETIME(3) NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    status              VARCHAR(30)  NOT NULL,                      -- values not defined by the brief: no CHECK
    CONSTRAINT PK_settlement_file PRIMARY KEY (settlement_file_id),
    CONSTRAINT FK_settlement_file_biller FOREIGN KEY (biller_id) REFERENCES biller (biller_id),
    CONSTRAINT UQ_settlement_file_biller_file_name UNIQUE (biller_id, file_name)                     -- [V4] same file loaded once
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE settlement_record (
    record_id           BIGINT        NOT NULL AUTO_INCREMENT,
    settlement_file_id  INT           NOT NULL,
    payment_id          BIGINT        NULL,                         -- NULL = no PayLink payment matches (TD-3)
    payment_reference   VARCHAR(40)   CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,   -- exact PayLink reference returned by the biller
    reported_amount     DECIMAL(18,2) NOT NULL,
    reported_status     VARCHAR(30)   NOT NULL,                     -- biller vocabulary: no CHECK
    created_at          DATETIME(3)  NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_settlement_record PRIMARY KEY (record_id),
    CONSTRAINT FK_settlement_record_file FOREIGN KEY (settlement_file_id)
        REFERENCES settlement_file (settlement_file_id),
    /* CFK5 [V4/TD-3] when matched, payment_id and payment_reference must identify the SAME payment.
       MySQL (MATCH SIMPLE) skips the check while payment_id IS NULL, so unmatched lines still load.
       There is intentionally NO foreign key on payment_reference alone. */
    CONSTRAINT FK_settlement_record_payment_reference FOREIGN KEY (payment_id, payment_reference)
        REFERENCES payment (payment_id, payment_reference)
    /* No UNIQUE here: duplicate lines inside a file must be loadable and flagged (v4 4.2). */
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

CREATE TABLE reconciliation_difference (
    difference_id         BIGINT         NOT NULL AUTO_INCREMENT,
    settlement_file_id    INT            NOT NULL,
    settlement_record_id  BIGINT         NULL,                      -- NULL when the payment is missing from the file
    payment_id            BIGINT         NULL,                      -- NULL when the record has no PayLink payment
    reviewed_by           INT            NULL,
    difference_type       VARCHAR(25)    NOT NULL,
    detail                VARCHAR(1000) NOT NULL,
    review_status         VARCHAR(10)    NOT NULL
        DEFAULT ('OPEN'),
    review_note           VARCHAR(1000) NULL,
    reviewed_at           DATETIME(3)   NULL,
    created_at            DATETIME(3)   NOT NULL
        DEFAULT (UTC_TIMESTAMP(3)),
    CONSTRAINT PK_reconciliation_difference PRIMARY KEY (difference_id),
    CONSTRAINT FK_reconciliation_difference_file FOREIGN KEY (settlement_file_id)
        REFERENCES settlement_file (settlement_file_id),
    CONSTRAINT FK_reconciliation_difference_record FOREIGN KEY (settlement_record_id)
        REFERENCES settlement_record (record_id),
    CONSTRAINT FK_reconciliation_difference_payment FOREIGN KEY (payment_id)
        REFERENCES payment (payment_id),
    CONSTRAINT FK_reconciliation_difference_reviewed_by FOREIGN KEY (reviewed_by)
        REFERENCES users (user_id),
    CONSTRAINT CK_reconciliation_difference_type CHECK (difference_type IN
        ('STATUS_MISMATCH','AMOUNT_MISMATCH','MISSING_IN_SETTLEMENT','MISSING_IN_PAYLINK')),         -- [V4]
    CONSTRAINT CK_reconciliation_difference_review_status CHECK (review_status IN ('OPEN','RESOLVED')),  -- [V4]
    CONSTRAINT CK_reconciliation_difference_has_reference                                             -- [V4]
        CHECK (settlement_record_id IS NOT NULL OR payment_id IS NOT NULL)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_bin;

/* ---------------------------------------------------------------------
   APPEND-ONLY GUARDS (v4 section 4.4: "INSERT only; permissions or triggers - team choice").
   Triggers were chosen because they also bind an application account that has been granted
   UPDATE/DELETE, and need no knowledge of the application's account name (notes IA-10).
   MySQL triggers fire for one event each, so there are two per table (10 in total). Each body is a
   single SIGNAL statement, so no DELIMITER change is needed and any client or driver can run this file.
   They only block UPDATE/DELETE; they do NOT implement the payment state machine.
   Limits: TRUNCATE / DROP are DDL and do not fire triggers - never grant those to the application account.
   To switch one off for a one-off repair:  DROP TRIGGER TR_<table>_no_update;  (re-create it afterwards).
   If binary logging is on and CREATE TRIGGER fails with error 1419, the creating account needs
   SET_USER_ID/SUPER or the server needs log_bin_trust_function_creators = 1 (a server setting, not changed here).
   --------------------------------------------------------------------- */
CREATE TRIGGER TR_ledger_entry_no_update BEFORE UPDATE ON ledger_entry
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'ledger_entry is append-only: post a compensating entry instead';
CREATE TRIGGER TR_ledger_entry_no_delete BEFORE DELETE ON ledger_entry
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'ledger_entry is append-only: post a compensating entry instead';

CREATE TRIGGER TR_payment_status_history_no_update BEFORE UPDATE ON payment_status_history
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment_status_history is append-only: UPDATE not allowed';
CREATE TRIGGER TR_payment_status_history_no_delete BEFORE DELETE ON payment_status_history
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'payment_status_history is append-only: DELETE not allowed';

CREATE TRIGGER TR_audit_log_no_update BEFORE UPDATE ON audit_log
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_log is append-only: UPDATE not allowed';
CREATE TRIGGER TR_audit_log_no_delete BEFORE DELETE ON audit_log
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'audit_log is append-only: DELETE not allowed';

CREATE TRIGGER TR_biller_interaction_no_update BEFORE UPDATE ON biller_interaction
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'biller_interaction is append-only: insert each row once with its final outcome';
CREATE TRIGGER TR_biller_interaction_no_delete BEFORE DELETE ON biller_interaction
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'biller_interaction is append-only: DELETE not allowed';

CREATE TRIGGER TR_callback_event_no_update BEFORE UPDATE ON callback_event
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'callback_event is append-only: UPDATE not allowed';
CREATE TRIGGER TR_callback_event_no_delete BEFORE DELETE ON callback_event
    FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'callback_event is append-only: DELETE not allowed';

