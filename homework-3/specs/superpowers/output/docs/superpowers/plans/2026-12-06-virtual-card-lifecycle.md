# Virtual Card Lifecycle Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the backend service for virtual cards: cardholder API, staff API, processor webhooks, background jobs, and a tamper-evident audit trail, as specified.

**Architecture:** One Python service with three separately deployable FastAPI apps (cardholder, staff, processor-webhook) and one worker process. The apps share a pure domain layer (`cards.domain`), an application-service layer (`cards.services`) and PostgreSQL. All external systems sit behind ports: card processor, accounts, notifications, WORM storage, export storage and auth. This plan implements those ports with fakes plus contract tests. Every state change commits together with its audit event and its outbox entries. Processor sync always pushes the card's full current intended state while holding the card's row lock.

**Tech Stack:** Python 3.12, `uv`, FastAPI, SQLAlchemy 2.0 Core (no ORM), psycopg 3, Alembic, PostgreSQL 16, pytest, testcontainers-python (Docker required for integration tests), httpx.

**Spec:** `docs/superpowers/specs/2026-12-06-virtual-card-lifecycle-design.md`. Read it alongside this plan. Section references (§) point there.

**Not in this plan (no API to integrate against yet):**
- the production `ProcessorPort` adapter (the vendor isn't chosen, spec §13);
- the production `AuthPort` adapter (existing app and IdP platform, A9);
- the production `AccountsPort` adapter (A10);
- the production `NotificationSender`, `WormStore` and `ExportStore` adapters;
- mobile, web and staff-console frontends.

Each of these is a later task against its port. The A3 capability gate runs against the vendor sandbox before production work depends on it.

## Global Constraints

- Money: integer minor units (`int`, never `float`/`Decimal` in storage) + ISO 4217 code; API form `{"amount": "<string>", "currency": "XXX"}` with **exactly** the currency's minor-unit digits; JSON numbers, exponents, leading `+`, leading zeros, whitespace → `VALIDATION_ERROR`. Values must fit signed 64-bit.
- No PAN or CVV ever enters our code, DB, logs or audit. Display tokens are never logged or persisted.
- Timestamps: UTC, ISO-8601 with millisecond precision and `Z`; server clock only (`Clock` port).
- `CARD_LIMIT_TIMEZONE` has no default; service refuses to start without it.
- Max non-closed cards per cardholder: 5 (`PENDING`, `ACTIVE`, `FROZEN` count; `CLOSED`, `FAILED` don't).
- Nickname ≤ 30 code points, Unicode letters/digits/space/`-_.'`, trimmed; staff `note` 1–1000 chars.
- Creation confirmation timeout: 10 min. Risk-reducing sync failure escalation: 15 min. WORM copy lag alert: 15 min.
- Outbox backoff: `min(2**attempts, 300)` seconds. Processor timeouts: 3 s connect / 5 s total.
- Reveal: step-up within last 5 min; ≤ 10 per card and ≤ 30 per cardholder per rolling 24 h.
- Rate limits: cardholder writes 30/min per cardholder; card creation 10 per cardholder per 24 h (failed included); staff 300/min per user.
- Idempotency keys kept 24 h, scoped per actor; webhook event dedupe kept 30 days; webhook timestamp max age 5 min.
- Pagination: `limit` 1–100, default 20, cursor-based, newest first.
- Retention: 10 years after `closed_at` (or `failed_at`); purge deletes whole chains only.
- Reconciliation: hourly; FAILED cards checked for 30 days after `failed_at`. Expiry notices at 30 and 7 days.
- Error envelope: `{"error": {"code", "message", "request_id"}}`, codes and HTTP statuses exactly as spec §9.1.

## Review Focus

1. **Two devices freeze and unfreeze the same card concurrently.** Expect the final DB state to match the processor state, with every audit event chained in commit order. Test: `test_concurrent_freeze_unfreeze_converges` in Task 9.
2. **Two create requests with different idempotency keys when the cardholder already has 4 open cards.** Expect exactly one new card. Test: `test_concurrent_creates_at_cap_allow_one` in Task 8.
3. **A daily window that spans a DST change.** In Europe/Kyiv the window on 2026-03-29 is 23 hours long. Expect the bounds to follow local midnight, not a fixed 24 hours. Test: `test_daily_window_dst_spring_forward` in Task 2.
4. **Edge-case amount strings:** `"0.00"`, `"00.10"`, `"1e3"`, `" 10.00"`, and values that overflow int64. Expect a clean `VALIDATION_ERROR`, never a 500. Test: `test_parse_rejects_malformed` and `test_parse_rejects_int64_overflow` in Task 1.
5. **The same webhook delivered to two instances at once.** Expect exactly one stored event and one transaction row, and both requests answered `200`. Test: `test_concurrent_duplicate_webhook_ingested_once` in Task 10.

---

## File Structure

```
pyproject.toml
alembic.ini
migrations/env.py
migrations/versions/0001_initial.py      # all tables + grants
src/cards/
  money.py            # Money, parse/format, currency exponents
  errors.py           # DomainError hierarchy (code + http_status)
  clock.py            # Clock protocol, SystemClock
  config.py           # Settings, load_settings
  auth.py             # ActorType, Role, ActorRef, principals, RequestMeta
  alerts.py           # Alerter protocol
  domain/limits.py    # LimitKind, Limits, validation, effective, risk, windows
  domain/card.py      # Card, Hold, enums, hold/close transitions, nickname
  domain/permissions.py
  db/schema.py        # SQLAlchemy Core tables
  repo.py             # CardRepo
  audit/hashing.py  audit/writer.py  audit/verifier.py  audit/retention.py  audit/worm.py
  outbox.py
  notifications.py
  processor/port.py  processor/events.py  processor/sync.py  processor/webhook_auth.py
  services/deps.py  services/lifecycle.py  services/fail_closed.py  services/holds.py
  services/account_events.py  services/limits.py  services/reveal.py  services/audit_query.py
  transactions/ingest.py  transactions/query.py
  api/app.py  api/errors.py  api/idempotency.py  api/pagination.py  api/serializers.py
  api/ratelimit.py  api/cardholder.py  api/staff.py  api/webhooks.py
  jobs/reconcile.py  jobs/expiry.py  jobs/exports.py
  logging_scrub.py
  worker.py
tests/support/  settings.py  factories.py  fakes.py  fake_processor.py  auth.py
tests/conftest.py
tests/unit/...   tests/integration/...   tests/api/...
```

`tests/support/fake_processor.py` lives under tests: it is a test double, never shipped.

---

### Task 1: Project scaffold, Money, errors, clock

**Files:**
- Create: `pyproject.toml`, `src/cards/__init__.py`, `src/cards/money.py`, `src/cards/errors.py`, `src/cards/clock.py`
- Test: `tests/unit/test_money.py`

**Interfaces:**
- Produces:
  - `CURRENCY_EXPONENTS: Mapping[str, int]` (at least EUR 2, USD 2, GBP 2, UAH 2, PLN 2, CHF 2, JPY 0)
  - `@dataclass(frozen=True, order=False) class Money(minor: int, currency: str)` — `__post_init__` raises `TypeError` unless `type(minor) is int`, `ValueError` for unknown currency; `__add__`, `__sub__`, `<`, `<=`, `>`, `>=` raise `ValueError` on currency mismatch; `Money.zero(currency) -> Money`
  - `class MoneyFormatError(ValueError)`; `parse_money(value: object) -> Money`; `format_money(m: Money) -> dict[str, str]`
  - `class DomainError(Exception)` with class attrs `code: str`, `http_status: int`, plus `__init__(self, message: str = "", **details)`; subclasses exactly per spec §9.1: `ValidationError` (400 `VALIDATION_ERROR`), `LimitOrderInvalid` (400), `Unauthenticated` (401), `Forbidden` (403), `StepUpRequired` (403), `NotFound` (404), `InvalidState` (409), `CardLimitReached` (409), `IdempotencyKeyReused` (409), `VersionConflict` (412), `AccountNotEligible` (422), `RateLimited` (429, has `retry_after: int`), `ProcessorUnavailable` (503)
  - `class Clock(Protocol): def now(self) -> datetime` (tz-aware UTC); `SystemClock`; `FixedClock(at: datetime)` with `advance(**timedelta_kwargs)` (in `cards/clock.py`, used by tests and tools)

- [ ] **Step 1: Create `pyproject.toml`** (package `cards`, src layout, Python `>=3.12`, deps: `fastapi`, `uvicorn`, `sqlalchemy>=2.0`, `psycopg[binary]>=3.1`, `alembic`; dev: `pytest`, `httpx`, `testcontainers[postgres]`). Configure pytest `testpaths = ["tests"]`, `pythonpath = ["src", "."]`. Run `uv sync` → succeeds.

- [ ] **Step 2: Write the failing tests**

```python
def test_parse_eur():
    assert parse_money({"amount": "150.00", "currency": "EUR"}) == Money(15000, "EUR")

def test_parse_jpy():
    assert parse_money({"amount": "150", "currency": "JPY"}) == Money(150, "JPY")

def test_parse_zero_is_syntactically_valid():
    assert parse_money({"amount": "0.00", "currency": "EUR"}) == Money(0, "EUR")

@pytest.mark.parametrize("amount", ["150", "150.0", "150.000", "1e3", "+1.00", "-1.00",
                                    " 10.00", "10.00 ", "00.10", "01.00", "", "abc", "1,00"])
def test_parse_rejects_malformed(amount):
    with pytest.raises(MoneyFormatError):
        parse_money({"amount": amount, "currency": "EUR"})

def test_parse_rejects_json_number():
    with pytest.raises(MoneyFormatError):
        parse_money({"amount": 10.5, "currency": "EUR"})

def test_parse_rejects_int64_overflow():
    with pytest.raises(MoneyFormatError):
        parse_money({"amount": "92233720368547758.08", "currency": "EUR"})

def test_parse_rejects_unknown_currency_and_shape():
    for bad in [{"amount": "1.00", "currency": "XYZ"}, {"amount": "1.00"}, "1.00", None]:
        with pytest.raises(MoneyFormatError):
            parse_money(bad)

def test_format():
    assert format_money(Money(5, "EUR")) == {"amount": "0.05", "currency": "EUR"}
    assert format_money(Money(150, "JPY")) == {"amount": "150", "currency": "JPY"}

def test_money_rejects_float_and_bool():
    for bad in [1.5, True]:
        with pytest.raises(TypeError):
            Money(bad, "EUR")

def test_arithmetic_currency_mismatch():
    with pytest.raises(ValueError):
        Money(1, "EUR") + Money(1, "USD")

def test_domain_error_codes():
    assert (NotFound.code, NotFound.http_status) == ("NOT_FOUND", 404)
    assert RateLimited("x", retry_after=7).retry_after == 7
```

- [ ] **Step 3: Run** `uv run pytest tests/unit/test_money.py -v` → FAIL (import errors).

- [ ] **Step 4: Implement** `money.py`, `errors.py` and `clock.py`. Parse with the regex `^(0|[1-9]\d*)\.\d{e}$` (or `^(0|[1-9]\d*)$` when `e == 0`) against the raw string; never call `float()`.

- [ ] **Step 5: Run** the same command → PASS.

- [ ] **Step 6: Commit** `git add -A && git commit -m "feat: scaffold project with exact Money type and domain errors"`

---

### Task 2: Settings and limits domain

**Files:**
- Create: `src/cards/config.py`, `src/cards/domain/__init__.py`, `src/cards/domain/limits.py`, `tests/support/__init__.py`, `tests/support/settings.py`
- Test: `tests/unit/test_config.py`, `tests/unit/test_limits.py`

**Interfaces:**
- Consumes: `Money`, `parse_money`, `ValidationError`, `LimitOrderInvalid` (Task 1)
- Produces:
  - `class LimitKind(StrEnum): PER_TRANSACTION = "per_transaction"; DAILY = "daily"; MONTHLY = "monthly"`
  - `@dataclass(frozen=True) class Limits(per_transaction: Money | None = None, daily: Money | None = None, monthly: Money | None = None)` with `get(kind) -> Money | None`
  - `Ceilings = Mapping[str, Mapping[LimitKind, Money]]`
  - `validate_limits(limits: Limits, currency: str, ceilings: Ceilings) -> None`
  - `effective_limits(limits: Limits, currency: str, ceilings: Ceilings) -> dict[LimitKind, Money]`
  - `is_risk_increasing(old: Limits, new: Limits, currency: str, ceilings: Ceilings) -> bool`
  - `window_bounds(kind: Literal[LimitKind.DAILY, LimitKind.MONTHLY], at: datetime, tz: ZoneInfo) -> tuple[datetime, datetime]` — half-open `[start, end)` in UTC
  - `class ConfigError(Exception)`; `@dataclass(frozen=True) class Settings(limit_timezone: ZoneInfo, ceilings: Ceilings, max_open_cards: int = 5)`; `load_settings(env: Mapping[str, str]) -> Settings`
  - `tests/support/settings.py`: `TEST_ENV: dict[str, str]` with `CARD_LIMIT_TIMEZONE="Europe/Kyiv"` and `CARD_LIMIT_CEILINGS` for EUR and USD = per_transaction `10000.00`, daily `20000.00`, monthly `50000.00`; `TEST_SETTINGS = load_settings(TEST_ENV)`

Env format: `CARD_LIMIT_CEILINGS` is JSON `{"EUR": {"per_transaction": "10000.00", "daily": "20000.00", "monthly": "50000.00"}, ...}`. Every currency must define all three kinds. `CARD_MAX_OPEN_CARDS` is optional and defaults to 5.

- [ ] **Step 1: Write the failing tests**

```python
# test_config.py
def test_missing_timezone_refuses():
    env = {k: v for k, v in TEST_ENV.items() if k != "CARD_LIMIT_TIMEZONE"}
    with pytest.raises(ConfigError): load_settings(env)

def test_invalid_timezone_refuses():
    with pytest.raises(ConfigError): load_settings({**TEST_ENV, "CARD_LIMIT_TIMEZONE": "Mars/Base"})

def test_ceiling_missing_kind_refuses():
    with pytest.raises(ConfigError):
        load_settings({**TEST_ENV, "CARD_LIMIT_CEILINGS": '{"EUR": {"daily": "1.00"}}'})

def test_defaults():
    s = load_settings(TEST_ENV)
    assert s.max_open_cards == 5
    assert s.ceilings["EUR"][LimitKind.DAILY] == Money(2_000_000, "EUR")

# test_limits.py  (C = TEST_SETTINGS.ceilings, eur = lambda s: parse_money({"amount": s, "currency": "EUR"}))
def test_all_none_valid(): validate_limits(Limits(), "EUR", C)
def test_currency_mismatch():
    with pytest.raises(ValidationError): validate_limits(Limits(daily=Money(100, "USD")), "EUR", C)
def test_zero_rejected():
    with pytest.raises(ValidationError): validate_limits(Limits(daily=eur("0.00")), "EUR", C)
def test_above_ceiling_rejected():
    with pytest.raises(ValidationError): validate_limits(Limits(per_transaction=eur("10000.01")), "EUR", C)
def test_order_per_tx_over_daily():
    with pytest.raises(LimitOrderInvalid):
        validate_limits(Limits(per_transaction=eur("500.00"), daily=eur("300.00")), "EUR", C)
def test_order_checked_across_gap():
    with pytest.raises(LimitOrderInvalid):
        validate_limits(Limits(per_transaction=eur("500.00"), monthly=eur("300.00")), "EUR", C)
def test_effective_substitutes_ceiling():
    eff = effective_limits(Limits(monthly=eur("1500.00")), "EUR", C)
    assert eff == {LimitKind.PER_TRANSACTION: eur("10000.00"), LimitKind.DAILY: eur("20000.00"),
                   LimitKind.MONTHLY: eur("1500.00")}
def test_risk_direction():
    a = Limits(monthly=eur("1500.00"))
    assert not is_risk_increasing(a, Limits(monthly=eur("1000.00")), "EUR", C)
    assert not is_risk_increasing(Limits(), Limits(daily=eur("50.00")), "EUR", C)
    assert is_risk_increasing(a, Limits(), "EUR", C)
    mixed = Limits(per_transaction=eur("100.00"), monthly=eur("2000.00"))
    assert is_risk_increasing(Limits(per_transaction=eur("200.00"), monthly=eur("1500.00")), mixed, "EUR", C)
def test_daily_window_dst_spring_forward():
    start, end = window_bounds(LimitKind.DAILY, datetime(2026, 3, 29, 10, tzinfo=UTC), ZoneInfo("Europe/Kyiv"))
    assert start == datetime(2026, 3, 28, 22, tzinfo=UTC)
    assert end == datetime(2026, 3, 29, 21, tzinfo=UTC)
def test_monthly_window():
    start, end = window_bounds(LimitKind.MONTHLY, datetime(2026, 12, 6, 12, tzinfo=UTC), ZoneInfo("Europe/Kyiv"))
    assert (start, end) == (datetime(2026, 11, 30, 22, tzinfo=UTC), datetime(2026, 12, 31, 22, tzinfo=UTC))
```

- [ ] **Step 2: Run** `uv run pytest tests/unit/test_config.py tests/unit/test_limits.py -v` → FAIL.

- [ ] **Step 3: Implement** `config.py` and `domain/limits.py`. The ordering check compares only the pairs where both values are set: (per_tx ≤ daily), (per_tx ≤ monthly), (daily ≤ monthly). Risk compares the *effective* values per kind; the change is risk-increasing if any kind goes up. Window bounds: build local midnight with `datetime(y, m, d, tzinfo=tz)` and convert to UTC. Never add `timedelta(days=1)` to an aware local datetime.

- [ ] **Step 4: Run** the same command → PASS.

- [ ] **Step 5: Commit** `git commit -am "feat: settings and spending-limit rules"` (add new files first).

---

### Task 3: Card domain, actors and permissions

**Files:**
- Create: `src/cards/auth.py`, `src/cards/domain/card.py`, `src/cards/domain/permissions.py`
- Test: `tests/unit/test_card_domain.py`, `tests/unit/test_permissions.py`

**Interfaces:**
- Consumes: `Limits` (Task 2), `InvalidState`, `ValidationError` (Task 1)
- Produces (`cards/auth.py`):
  - `class ActorType(StrEnum): CARDHOLDER, STAFF, SYSTEM, PROCESSOR`
  - `class Role(StrEnum): SUPPORT_AGENT, FRAUD_ANALYST, COMPLIANCE_OFFICER`
  - `@dataclass(frozen=True) class ActorRef(type: ActorType, id: str, roles: frozenset[Role] = frozenset())`
  - `@dataclass(frozen=True) class CardholderPrincipal(cardholder_id: str, step_up_at: datetime | None)` with `actor() -> ActorRef`
  - `@dataclass(frozen=True) class StaffPrincipal(user_id: str, roles: frozenset[Role])` with `actor() -> ActorRef`
  - `SYSTEM_ACTOR = lambda name: ActorRef(ActorType.SYSTEM, name)`; `PROCESSOR_ACTOR = ActorRef(ActorType.PROCESSOR, "processor")`
  - `class Channel(StrEnum): IOS, ANDROID, WEB, STAFF_CONSOLE, INTERNAL, PROCESSOR_WEBHOOK`
  - `@dataclass(frozen=True) class RequestMeta(channel: Channel, request_id: str, idempotency_key: str | None = None, source_ip: str | None = None, device_id: str | None = None, user_agent: str | None = None)`; `INTERNAL_META(request_id) -> RequestMeta`
- Produces (`cards/domain/card.py`):
  - Enums `CardStatus` (PENDING, ACTIVE, FROZEN, CLOSED, FAILED), `HoldType` (CARDHOLDER, SUPPORT, FRAUD, ACCOUNT), `ClosedReason` (CARDHOLDER_REQUEST, ACCOUNT_CLOSED, EXPIRED, PROCESSOR_TERMINATED), `SyncState` (IN_SYNC, PENDING, FAILED), `HoldChange` (ADDED, UPDATED, NOOP)
  - `@dataclass class Hold(type: HoldType, placed_by: ActorRef, placed_at: datetime, reason_code: str | None = None, note: str | None = None, notify_customer: bool = True)`
  - `@dataclass class Card(id, cardholder_id, account_id, currency, status: CardStatus, limits: Limits, created_at: datetime, processor_card_ref: str | None = None, last4: str | None = None, expiry_month: int | None = None, expiry_year: int | None = None, nickname: str | None = None, holds: dict[HoldType, Hold] = {}, processor_sync: SyncState = SyncState.IN_SYNC, closed_reason: ClosedReason | None = None, activated_at=None, closed_at=None, failed_at=None, version: int = 0)` (use `field(default_factory=dict)`)
  - `place_hold(card: Card, hold: Hold) -> HoldChange`; `remove_hold(card: Card, hold_type: HoldType) -> bool`; `activate(card, ref, last4, exp_month, exp_year, at) -> None`; `fail(card, at) -> None`; `close(card: Card, reason: ClosedReason, at: datetime) -> bool`; `assert_mutable(card) -> None` (raises `InvalidState` unless ACTIVE/FROZEN)
  - `cardholder_freeze_view(card) -> tuple[list[str], bool]` → (`frozen_by`, `can_unfreeze`)
  - `normalize_nickname(raw: str | None) -> str | None`
- Produces (`cards/domain/permissions.py`):
  - `class StaffAction(StrEnum): VIEW_CARD, VIEW_PROCESSOR_REF, VIEW_HOLD_DETAILS, VIEW_TRANSACTIONS, VIEW_CARD_AUDIT, VIEW_OTHERS_READ_EVENTS, SEARCH_AUDIT, EXPORT_AUDIT`
  - `staff_can(roles: frozenset[Role], action: StaffAction) -> bool`
  - `can_place_hold(actor: ActorRef, hold_type: HoldType) -> bool`; `can_remove_hold(actor: ActorRef, hold_type: HoldType) -> bool`

- [ ] **Step 1: Write the failing tests** (factory `card(**kw)` builds an ACTIVE EUR card; `h(t)` builds a Hold)

```python
def test_first_hold_freezes():
    c = card(); assert place_hold(c, h(HoldType.CARDHOLDER)) is HoldChange.ADDED; assert c.status is CardStatus.FROZEN
def test_same_hold_noop_and_update():
    c = card(); place_hold(c, h(HoldType.FRAUD, note="a"))
    assert place_hold(c, h(HoldType.FRAUD, note="a")) is HoldChange.NOOP
    assert place_hold(c, h(HoldType.FRAUD, note="b")) is HoldChange.UPDATED
def test_remove_last_hold_activates_and_partial_stays_frozen():
    c = card(); place_hold(c, h(HoldType.CARDHOLDER)); place_hold(c, h(HoldType.FRAUD))
    assert remove_hold(c, HoldType.FRAUD) and c.status is CardStatus.FROZEN
    assert remove_hold(c, HoldType.CARDHOLDER) and c.status is CardStatus.ACTIVE
    assert remove_hold(c, HoldType.CARDHOLDER) is False
@pytest.mark.parametrize("st", [CardStatus.PENDING, CardStatus.CLOSED, CardStatus.FAILED])
def test_hold_on_non_live_card_rejected(st):
    with pytest.raises(InvalidState): place_hold(card(status=st), h(HoldType.CARDHOLDER))
def test_close():
    c = card(); place_hold(c, h(HoldType.FRAUD))
    assert close(c, ClosedReason.CARDHOLDER_REQUEST, T) and c.status is CardStatus.CLOSED and c.closed_at == T
    assert close(c, ClosedReason.CARDHOLDER_REQUEST, T) is False
    with pytest.raises(InvalidState): close(card(status=CardStatus.PENDING), ClosedReason.CARDHOLDER_REQUEST, T)
def test_freeze_view_hides_bank_hold_type():
    c = card(); place_hold(c, h(HoldType.FRAUD))
    assert cardholder_freeze_view(c) == (["BANK"], False)
    place_hold(c, h(HoldType.CARDHOLDER)); assert cardholder_freeze_view(c) == (["CARDHOLDER", "BANK"], False)
    remove_hold(c, HoldType.FRAUD); assert cardholder_freeze_view(c) == (["CARDHOLDER"], True)
    remove_hold(c, HoldType.CARDHOLDER); assert cardholder_freeze_view(c) == ([], False)
@pytest.mark.parametrize("raw,out", [("  Online shopping ", "Online shopping"), ("Café-1 o'k_x", "Café-1 o'k_x"),
                                     ("   ", None), (None, None)])
def test_nickname_ok(raw, out): assert normalize_nickname(raw) == out
@pytest.mark.parametrize("raw", ["x" * 31, "Shop🛒", "a\u0000b", "a\nb", "<b>"])
def test_nickname_rejected(raw):
    with pytest.raises(ValidationError): normalize_nickname(raw)

# test_permissions.py
S, F, CO = (ActorRef(ActorType.STAFF, "s", frozenset({r})) for r in Role)
CH = ActorRef(ActorType.CARDHOLDER, "c"); SYS = ActorRef(ActorType.SYSTEM, "acct")
def test_place_matrix():
    assert {t for t in HoldType if can_place_hold(CH, t)} == {HoldType.CARDHOLDER}
    assert {t for t in HoldType if can_place_hold(S, t)} == {HoldType.SUPPORT}
    assert {t for t in HoldType if can_place_hold(F, t)} == {HoldType.SUPPORT, HoldType.FRAUD}
    assert {t for t in HoldType if can_place_hold(CO, t)} == set()
    assert {t for t in HoldType if can_place_hold(SYS, t)} == {HoldType.ACCOUNT}
def test_remove_matrix():
    assert {t for t in HoldType if can_remove_hold(S, t)} == {HoldType.CARDHOLDER, HoldType.SUPPORT}
    assert {t for t in HoldType if can_remove_hold(F, t)} == {HoldType.SUPPORT, HoldType.FRAUD}
    assert {t for t in HoldType if can_remove_hold(CH, t)} == {HoldType.CARDHOLDER}
    assert {t for t in HoldType if can_remove_hold(SYS, t)} == {HoldType.ACCOUNT}
def test_staff_actions():
    r = lambda *x: frozenset(x)
    assert not staff_can(r(Role.SUPPORT_AGENT), StaffAction.VIEW_PROCESSOR_REF)
    assert staff_can(r(Role.FRAUD_ANALYST), StaffAction.VIEW_PROCESSOR_REF)
    assert [ro for ro in Role if staff_can(r(ro), StaffAction.SEARCH_AUDIT)] == [Role.COMPLIANCE_OFFICER]
    assert [ro for ro in Role if staff_can(r(ro), StaffAction.EXPORT_AUDIT)] == [Role.COMPLIANCE_OFFICER]
    assert not staff_can(r(Role.SUPPORT_AGENT), StaffAction.VIEW_OTHERS_READ_EVENTS)
    assert staff_can(r(Role.SUPPORT_AGENT, Role.COMPLIANCE_OFFICER), StaffAction.SEARCH_AUDIT)
    assert all(staff_can(r(ro), StaffAction.VIEW_CARD) for ro in Role)
```

- [ ] **Step 2: Run** `uv run pytest tests/unit/test_card_domain.py tests/unit/test_permissions.py -v` → FAIL.
- [ ] **Step 3: Implement** the three modules. Write the permission tables as module-level dicts (`PLACE: dict[HoldType, set[...]]`) that mirror spec §5.3 and §7.1 row for row. Nickname regex: `^[\w \-.']+$`, checked after trimming; count code points with `len()`.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: card state, freeze holds and permission rules"`

---

### Task 4: Database schema, roles and card repository

**Files:**
- Create: `alembic.ini`, `migrations/env.py`, `migrations/versions/0001_initial.py`, `src/cards/db/__init__.py`, `src/cards/db/schema.py`, `src/cards/repo.py`, `tests/conftest.py`, `tests/support/factories.py`
- Test: `tests/integration/test_schema_and_repo.py`

**Interfaces:**
- Consumes: `Card`, `Hold`, `Limits`, enums (Tasks 2–3), `VersionConflict`
- Produces:
  - Tables in `cards.db.schema` (`metadata`):
    - `cards`: all `Card` fields; limits as `per_tx_minor`, `daily_minor`, `monthly_minor` BIGINT NULL; `version`; DB-only `updated_at` (set by `insert`/`save`, used by reconciliation selection in Task 16).
    - `card_holds`: PK (`card_id`, `type`).
    - `idempotency_keys`: PK (`actor_key`, `key`), plus `request_hash`, `state` (IN_PROGRESS/DONE), `status_code`, `body` jsonb, `created_at`.
    - `outbox`: `id` bigserial, `kind`, `card_id` NULL, `payload` jsonb, `created_at`, `available_at`, `first_attempt_at` NULL, `attempts`, `delivered_at` NULL.
    - `audit_events`: every column from spec §8.2, plus `chain_key`, `seq`, unique (`chain_key`, `seq`).
    - `audit_chain_heads`: `chain_key` PK, `last_seq`, `last_hash`, `anchor_hash` default 64 zeros.
    - `card_transactions`: unique `processor_txn_ref`.
    - `card_transaction_events`: PK `processor_event_id`.
    - `processed_events`: PK (`source`, `event_id`), plus `processed_at`.
    - `webhook_dead_letters`, `audit_exports`, `rate_counters`: PK (`key`, `window_start`), plus `count`.
  - Grants in the migration:
    - `cards_app`: `SELECT, INSERT` on `audit_events`; `SELECT, INSERT, UPDATE, DELETE` on every other table.
    - `cards_retention`: `SELECT, DELETE` on `audit_events`, `cards`, `card_holds`, `card_transactions`, `card_transaction_events`; `INSERT` on `audit_events`; `SELECT, UPDATE` on `audit_chain_heads`.
    - The migration runs as `cards_owner`. The roles are created by infrastructure; in tests, `conftest` creates them.
  - `class CardRepo(conn: Connection)`:
    - `get(card_id, *, for_update=False) -> Card | None`
    - `insert(card) -> None`
    - `save(card, *, expected_version: int) -> None` — writes the card and its holds and sets `card.version += 1`; raises `VersionConflict` on mismatch
    - `list_for_cardholder(cardholder_id, *, include_failed=False, status: CardStatus | None = None) -> list[Card]`
    - `count_open(cardholder_id) -> int`
    - `find_by_ref(processor_card_ref) -> Card | None`
    - `staff_lookup(*, card_id=None, customer_id=None, last4=None, processor_card_ref=None) -> list[Card]`
  - Fixtures in `tests/conftest.py`:
    - `pg` (session): a Postgres 16 container with the roles created and migrations applied.
    - `app_engine` and `retention_engine` (connected as those roles), and `owner_engine`.
    - autouse `clean_db`: truncates all tables via the owner engine.
  - `tests/support/factories.py`: `new_card(**overrides) -> Card` (ACTIVE, EUR, with ref, last4 `"4821"`, expiry 11/2030); `insert_card(conn, **overrides) -> Card`.

- [ ] **Step 1: Write the failing tests**

```python
def test_round_trip_with_holds_and_limits(app_engine):
    c = new_card(limits=Limits(monthly=Money(150000, "EUR")))
    c.holds[HoldType.FRAUD] = Hold(HoldType.FRAUD, ActorRef(ActorType.STAFF, "u1", frozenset({Role.FRAUD_ANALYST})),
                                   T, "SUSPECTED_FRAUD", "n", notify_customer=False)
    c.status = CardStatus.FROZEN
    with app_engine.begin() as conn: CardRepo(conn).insert(c)
    with app_engine.begin() as conn: got = CardRepo(conn).get(c.id)
    assert got == c

def test_save_stale_version_conflicts(app_engine):
    with app_engine.begin() as conn: c = insert_card(conn)
    with app_engine.begin() as conn:
        CardRepo(conn).save(c, expected_version=c.version); assert c.version == 1
    with app_engine.begin() as conn, pytest.raises(VersionConflict):
        CardRepo(conn).save(c, expected_version=0)

def test_count_open_ignores_closed_and_failed(app_engine):
    with app_engine.begin() as conn:
        for st in [CardStatus.PENDING, CardStatus.ACTIVE, CardStatus.FROZEN, CardStatus.CLOSED, CardStatus.FAILED]:
            insert_card(conn, cardholder_id="ch1", status=st)
        assert CardRepo(conn).count_open("ch1") == 3

def test_app_role_cannot_update_or_delete_audit(app_engine, owner_engine):
    # insert one row via owner, then try as app
    ...  # insert minimal audit row via owner_engine
    for sql in ["UPDATE audit_events SET note='x'", "DELETE FROM audit_events"]:
        with app_engine.begin() as conn, pytest.raises(sqlalchemy.exc.ProgrammingError, match="permission denied"):
            conn.execute(text(sql))

def test_retention_role_can_delete_audit(retention_engine): ...  # DELETE succeeds
```

- [ ] **Step 2: Run** `uv run pytest tests/integration/test_schema_and_repo.py -v` → FAIL.
- [ ] **Step 3: Implement** the schema, migration (including grants), repo, conftest and factories. `save` uses `UPDATE … WHERE id = :id AND version = :expected`; zero rows updated raises `VersionConflict`. Holds are rewritten in full (delete, then insert) inside the same connection.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: database schema with least-privilege roles and card repository"`

---

### Task 5: Audit hashing, writer and verifier

**Files:**
- Create: `src/cards/audit/__init__.py`, `src/cards/audit/hashing.py`, `src/cards/audit/writer.py`, `src/cards/audit/verifier.py`
- Test: `tests/unit/test_audit_hashing.py`, `tests/integration/test_audit_writer.py`

**Interfaces:**
- Consumes: schema tables (Task 4), `ActorRef`, `RequestMeta` (Task 3)
- Produces:
  - `GENESIS = "0" * 64`; `canonical_json(obj) -> bytes` (sorted keys, `separators=(",", ":")`, UTF-8, `ensure_ascii=False`, datetimes as `YYYY-MM-DDTHH:MM:SS.mmmZ`, enums by value, `Money` via `format_money`); `chain_hash(event: Mapping, prev_hash: str) -> str` = hex SHA-256 of `canonical_json(event) + prev_hash.encode()`
  - `class Outcome(StrEnum): SUCCESS, DENIED, FAILED`
  - `@dataclass(frozen=True) class AuditEntry(action: str, outcome: Outcome, actor: ActorRef, meta: RequestMeta, card_id: str | None = None, cardholder_id: str | None = None, account_id: str | None = None, on_behalf_of: str | None = None, before: dict | None = None, after: dict | None = None, reason_code: str | None = None, note: str | None = None)`
  - `append_audit(conn, entry: AuditEntry, now: datetime) -> str` — chain key `f"card:{card_id}"` or `"global"`; locks the `audit_chain_heads` row (`INSERT … ON CONFLICT DO NOTHING`, then `SELECT … FOR UPDATE`); sets `seq = last_seq + 1`; computes the hash over every column except `hash`; inserts the event; updates the head; enqueues an outbox `AUDIT_WORM` entry with `{"event_id": id}`. Returns the event id.
  - `FORBIDDEN_KEYS = {"pan", "cvv", "cvc", "card_number", "display_token", "token"}`. `append_audit` raises `ValueError` if any key, at any depth of `before` or `after`, matches case-insensitively.
  - `@dataclass class ChainResult(chain_key: str, ok: bool, first_bad_event_id: str | None)`; `verify_chain(conn, chain_key) -> ChainResult` (starts at `anchor_hash`); `verify_all(conn) -> list[ChainResult]`
  - Card snapshot helper `card_snapshot(card: Card) -> dict` (status, holds without notes, limits, nickname, sync, closed_reason). Callers diff it with `diff_snapshots(before, after) -> tuple[dict, dict]`, which keeps only changed keys.

`append_audit` calls `outbox.enqueue`, so create a minimal `cards/outbox.py` here with only `enqueue(conn, kind: str, payload: dict, now: datetime, card_id: str | None = None) -> int`. Task 6 completes the module.

- [ ] **Step 1: Write the failing tests**

```python
def test_canonical_json_is_order_independent():
    assert canonical_json({"b": 1, "a": "é"}) == canonical_json({"a": "é", "b": 1}) == '{"a":"é","b":1}'.encode()

def test_chain_links_per_card(app_engine):
    with app_engine.begin() as conn:
        e1 = append_audit(conn, entry(card_id="A"), T); e2 = append_audit(conn, entry(card_id="A"), T)
        e3 = append_audit(conn, entry(card_id="B"), T)
    rows = fetch_audit(app_engine)  # by id
    assert rows[e1].prev_hash == GENESIS and rows[e2].prev_hash == rows[e1].hash
    assert rows[e3].prev_hash == GENESIS and rows[e2].seq == 2

def test_staff_read_without_card_goes_to_global_chain(app_engine): ...  # chain_key == "global"

def test_verify_detects_tamper(app_engine, owner_engine):
    with app_engine.begin() as conn:
        append_audit(conn, entry(card_id="A"), T); bad = append_audit(conn, entry(card_id="A", note="x"), T)
    with app_engine.connect() as conn: assert verify_chain(conn, "card:A").ok
    with owner_engine.begin() as conn: conn.execute(text("UPDATE audit_events SET note='y' WHERE id=:i"), {"i": bad})
    with app_engine.connect() as conn: assert verify_chain(conn, "card:A") == ChainResult("card:A", False, bad)

def test_forbidden_keys_rejected(app_engine):
    with app_engine.begin() as conn, pytest.raises(ValueError):
        append_audit(conn, entry(card_id="A", after={"x": {"PAN": "1"}}), T)

def test_enqueues_worm_copy(app_engine): ...  # outbox row kind AUDIT_WORM with event_id
```

- [ ] **Step 2: Run** `uv run pytest tests/unit/test_audit_hashing.py tests/integration/test_audit_writer.py -v` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: hash-chained append-only audit trail"`

---

### Task 6: Outbox, notifications and alerts

**Files:**
- Modify: `src/cards/outbox.py`
- Create: `src/cards/notifications.py`, `src/cards/alerts.py`, `tests/support/fakes.py`
- Test: `tests/integration/test_outbox.py`, `tests/integration/test_notifications.py`

**Interfaces:**
- Produces:
  - `class OutboxKind(StrEnum): PROCESSOR_SYNC, NOTIFY, AUDIT_WORM`
  - `@dataclass class OutboxEntry(id: int, kind: OutboxKind, card_id: str | None, payload: dict, attempts: int, first_attempt_at: datetime | None)`
  - `enqueue(conn, kind, payload, now, card_id=None) -> int`
  - `claim_due(conn, kind, now, limit=100) -> list[OutboxEntry]` (uses `FOR UPDATE SKIP LOCKED` on `available_at <= now AND delivered_at IS NULL`)
  - `mark_delivered(conn, entry_id, now)`; `mark_retry(conn, entry_id, now) -> None` (increments `attempts`, sets `first_attempt_at` if null, sets `available_at = now + min(2**attempts, 300)` seconds using the new attempts count minus 1, so the delays run 1, 2, 4, … 300)
  - `oldest_undelivered_age(conn, kind, now) -> timedelta | None`
  - `class NotificationKind(StrEnum): CARD_ACTIVATED, CARD_CREATION_FAILED, BANK_HOLD_PLACED, BANK_HOLD_REMOVED, CARD_CLOSED, LIMITS_CHANGED, CARD_DETAILS_REVEALED, CARD_EXPIRING`
  - `notify(conn, cardholder_id: str, kind: NotificationKind, card_id: str, now: datetime, data: dict | None = None) -> None`
  - `class NotificationSender(Protocol): def send(self, cardholder_id: str, kind: NotificationKind, card_id: str, data: dict) -> None`
  - `deliver_notifications_once(engine, sender, clock) -> int`
  - `class Alerter(Protocol): def page(self, severity: Literal["P1", "P2", "P3"], code: str, details: dict) -> None`
  - `tests/support/fakes.py`: `RecordingAlerter(pages: list)`, `RecordingSender(sent: list, fail_next: int = 0)`

Notification payloads carry `last4` and `nickname` only, never a hold reason. The Notification service owns the message text (spec §11 copy goes to them).

- [ ] **Step 1: Write the failing tests**

```python
def test_backoff_sequence(app_engine):
    with app_engine.begin() as conn: i = enqueue(conn, OutboxKind.NOTIFY, {}, T)
    delays = []
    for n in range(10):
        with app_engine.begin() as conn:
            mark_retry(conn, i, T); delays.append((row(conn, i).available_at - T).total_seconds())
    assert delays == [1, 2, 4, 8, 16, 32, 64, 128, 256, 300]

def test_claim_skips_locked(app_engine):
    # enqueue 2; conn1 claims limit=1 inside open txn; conn2 claims -> gets the other one
    ...

def test_deliver_notifications_retries_on_failure(app_engine):
    sender = RecordingSender(fail_next=1)
    with app_engine.begin() as conn: notify(conn, "ch1", NotificationKind.CARD_CLOSED, "c1", T, {"last4": "4821"})
    assert deliver_notifications_once(app_engine, sender, FixedClock(T)) == 0
    assert deliver_notifications_once(app_engine, sender, FixedClock(T + timedelta(seconds=1))) == 1
    assert sender.sent == [("ch1", NotificationKind.CARD_CLOSED, "c1", {"last4": "4821"})]
```

- [ ] **Step 2: Run** `uv run pytest tests/integration/test_outbox.py tests/integration/test_notifications.py -v` → FAIL.
- [ ] **Step 3: Implement.** Deliver each entry in its own transaction: claim, send, mark delivered. If the send raises, mark a retry.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: transactional outbox, notifications and alert port"`

---

### Task 7: Processor port, fake processor and sync worker

**Files:**
- Create: `src/cards/processor/__init__.py`, `src/cards/processor/port.py`, `src/cards/processor/sync.py`, `tests/support/fake_processor.py`
- Test: `tests/integration/test_processor_sync.py`, `tests/contract/test_processor_port_contract.py`

**Interfaces:**
- Consumes: `Card`, `effective_limits`, `Settings`, `CardRepo`, outbox, `append_audit`, `Alerter`
- Produces (`port.py`):
  - `@dataclass(frozen=True) class IntendedState(suspended: bool, terminated: bool, controls: dict[LimitKind, Money])`
  - `@dataclass(frozen=True) class CreatedCard(processor_card_ref: str, last4: str, expiry_month: int, expiry_year: int)`
  - `@dataclass(frozen=True) class ProcessorCardSnapshot(processor_card_ref: str, suspended: bool, terminated: bool, controls: dict[LimitKind, Money])`
  - `@dataclass(frozen=True) class DisplayToken(token: str, expires_at: datetime, sdk_config: dict)`
  - `class ProcessorError(Exception)`, `class ProcessorUnavailableError(ProcessorError)`, `class ProcessorRejectedError(ProcessorError)`
  - `class ProcessorPort(Protocol)`:
    - `create_card(external_ref: str, currency: str, controls: dict[LimitKind, Money]) -> CreatedCard | None` — `None` means asynchronous, with confirmation to follow by webhook. **Adapter contract (D2):** the card must never be usable without the given controls. A vendor that can't take controls at creation is handled inside the adapter: create suspended, set controls, then resume.
    - `apply_state(processor_card_ref: str, state: IntendedState, idempotency_key: str) -> None`
    - `terminate_by_external_ref(external_ref: str) -> None` — a no-op if the card doesn't exist
    - `get_card(processor_card_ref: str) -> ProcessorCardSnapshot`
    - `get_card_by_external_ref(external_ref: str) -> ProcessorCardSnapshot | None`
    - `create_display_token(processor_card_ref: str) -> DisplayToken`
- Produces (`sync.py`):
  - `intended_state(card: Card, settings: Settings) -> IntendedState` (suspended = holds non-empty; terminated = status CLOSED or FAILED)
  - `request_sync(conn, card: Card, now) -> None` — sets `card.processor_sync = PENDING` (the caller saves the card) and enqueues `PROCESSOR_SYNC` unless an undelivered entry for that card exists
  - `run_sync_worker_once(engine, processor, settings, clock, alerter) -> int`
- `tests/support/fake_processor.py`: `FakeProcessor(down=False, create_mode: Literal["sync", "async", "reject"] = "sync")`:
  - `cards: dict[str, FakeCard]` keyed by ref, and `by_external: dict[str, str]`
  - `calls: list[tuple]`
  - `confirm_async(external_ref) -> CreatedCard`
  - `seed_card(external_ref) -> str` (creates a live remote card with ceiling controls and returns its ref)
  - `set_remote(ref, **fields)`, to simulate drift
  - refs are `"prc_<n>"`, last4 is `"4821"`, expiry is 11/2030

Worker algorithm, one transaction per entry:
1. Claim the entry.
2. Lock the card with `get(for_update=True)`.
3. If the card has a ref: call `apply_state(ref, intended_state(card), idempotency_key=f"outbox-{entry.id}")`, then set `processor_sync = IN_SYNC`, save, and mark the entry delivered.
4. If the card is `PENDING` with no ref: defer to `lifecycle.submit_creation` (added in Task 8; until then, skip it).
5. On `ProcessorUnavailableError`: mark a retry. If `now - first_attempt_at >= 15 min` and the card's sync state isn't already `FAILED`:
   - set `processor_sync = FAILED` and save;
   - append audit `PROCESSOR_SYNC_FAILED` (actor `SYSTEM_ACTOR("sync-worker")`);
   - page `P1` if the card has holds or is closed, otherwise `P2`.

   Retries continue after that.

- [ ] **Step 1: Write the failing tests**

```python
def test_intended_state(deps_settings):
    c = new_card(limits=Limits(monthly=Money(150000, "EUR"))); place_hold(c, h(HoldType.CARDHOLDER))
    s = intended_state(c, TEST_SETTINGS)
    assert s.suspended and not s.terminated and s.controls[LimitKind.DAILY] == Money(2_000_000, "EUR")

def test_worker_pushes_current_state_and_marks_in_sync(app_engine):
    fp = FakeProcessor(); ref = fp.seed_card("c1")
    with app_engine.begin() as conn:
        c = insert_card(conn, id="c1", processor_card_ref=ref); place_hold(c, h(HoldType.CARDHOLDER))
        request_sync(conn, c, T); CardRepo(conn).save(c, expected_version=0)
        request_sync(conn, c, T)  # dedup: still one undelivered entry
    assert run_sync_worker_once(app_engine, fp, TEST_SETTINGS, FixedClock(T), RecordingAlerter()) == 1
    assert fp.cards[ref].state.suspended and get_card("c1").processor_sync is SyncState.IN_SYNC
    assert [c for c in fp.calls if c[0] == "apply_state"][0][3].startswith("outbox-")

def test_unavailable_escalates_after_15_minutes(app_engine):
    fp = FakeProcessor(down=True); alerter = RecordingAlerter(); clock = FixedClock(T)
    ...  # frozen card with pending sync
    run_sync_worker_once(app_engine, fp, TEST_SETTINGS, clock, alerter); assert alerter.pages == []
    clock.advance(minutes=15); force_available(app_engine)
    run_sync_worker_once(app_engine, fp, TEST_SETTINGS, clock, alerter)
    assert get_card("c1").processor_sync is SyncState.FAILED
    assert alerter.pages[0][:2] == ("P1", "PROCESSOR_SYNC_FAILED")
    assert audit_actions("c1")[-1] == "PROCESSOR_SYNC_FAILED"
    fp.down = False; clock.advance(minutes=5); run_sync_worker_once(...)
    assert get_card("c1").processor_sync is SyncState.IN_SYNC
```

Contract test, `tests/contract/test_processor_port_contract.py`: one parametrized suite over `[FakeProcessor]`. Covers: create (sync) returns a ref; a created card has exactly the controls passed in; apply_state is idempotent on the same key; terminate by an unknown external ref is a no-op; get_card reflects apply_state. The future vendor adapter is added to the parameter list and run against the sandbox (the A3 gate).

- [ ] **Step 2: Run** `uv run pytest tests/integration/test_processor_sync.py tests/contract -v` → FAIL.
- [ ] **Step 3: Implement** the port, fake and sync worker.
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: processor port, fake processor and full-state sync worker"`

---

### Task 8: Card creation and activation

**Files:**
- Create: `src/cards/services/__init__.py`, `src/cards/services/deps.py`, `src/cards/services/lifecycle.py`
- Modify: `src/cards/processor/sync.py` (route `PENDING` cards without a ref to `submit_creation`), `tests/support/fakes.py` (add `FakeAccounts`), `tests/conftest.py` (add a `deps` fixture)
- Test: `tests/integration/test_creation.py`

**Interfaces:**
- Produces (`deps.py`):
  - `@dataclass(frozen=True) class AccountInfo(account_id: str, owner_id: str, status: Literal["OPEN", "BLOCKED", "CLOSED"], currency: str)`
  - `class AccountsPort(Protocol): def get_account(self, account_id: str) -> AccountInfo | None`
  - `@dataclass class ServiceDeps(engine, processor: ProcessorPort, accounts: AccountsPort, settings: Settings, clock: Clock, alerter: Alerter)`
- Produces (`lifecycle.py`):
  - `create_card(deps, principal: CardholderPrincipal, account_id: str, nickname: str | None, limits: Limits, meta: RequestMeta) -> Card`
  - `submit_creation(conn, deps, card: Card, entry_id: int) -> None` — called by the sync worker; calls `processor.create_card(card.id, card.currency, effective_limits(...))`. If that returns a card, call `confirm_creation` in the same transaction. On `ProcessorRejectedError`, call `fail_creation`.
  - `confirm_creation(conn, deps, card_id: str, created: CreatedCard) -> Card`
  - `fail_creation(conn, deps, card: Card, reason: str) -> None` (sets `FAILED`, `failed_at`; audits `CARD_CREATE_FAILED`; notifies `CARD_CREATION_FAILED`; calls `processor.terminate_by_external_ref(card.id)` with errors swallowed and logged, because reconciliation is the backstop)
  - `fail_timed_out_creations(deps) -> int` (`PENDING` and `created_at <= now - 10 min`)

`create_card` order of checks (first failure wins, per spec §5.1):
1. The account exists and `owner_id == principal.cardholder_id`, else `NotFound`.
2. Status is `OPEN`, else `AccountNotEligible`.
3. Take `pg_advisory_xact_lock(hashtext(cardholder_id))`. Then `count_open < settings.max_open_cards`, else `CardLimitReached`.
4. `normalize_nickname`, then `validate_limits`, else `ValidationError` / `LimitOrderInvalid`.

Then insert the `PENDING` card with currency = account currency, append audit `CARD_CREATE_REQUESTED`, and call `request_sync`. Every failure appends a `DENIED` (or `FAILED` for validation) audit event, written in its own transaction after the rollback.

`confirm_creation`:
- Card `FAILED`: call `terminate_by_external_ref` and audit `LATE_CONFIRMATION_TERMINATED`.
- Card already `ACTIVE`/`FROZEN` with the same ref: no-op.
- Otherwise call `activate(...)` and re-read the account:
  - `BLOCKED`: place an `ACCOUNT` hold (actor `SYSTEM_ACTOR("account-events")`) and `request_sync`.
  - `CLOSED`: `close(ACCOUNT_CLOSED)` and `request_sync`.
- Audit `CARD_ACTIVATED`, notify `CARD_ACTIVATED`.

- [ ] **Step 1: Write the failing tests** (fixture `deps` uses `FakeProcessor`, `FakeAccounts` with account `acc1` (owner `ch1`, OPEN, EUR), `FixedClock(T)`, `TEST_SETTINGS`; helper `drain(deps)` runs the sync worker until it returns 0)

```python
def test_create_pending_then_active(deps):
    c = create_card(deps, CH1, "acc1", "Online", Limits(), META)
    assert c.status is CardStatus.PENDING and audit_actions(c.id) == ["CARD_CREATE_REQUESTED"]
    drain(deps); c = get_card(c.id)
    assert c.status is CardStatus.ACTIVE and c.last4 == "4821"
    assert audit_actions(c.id)[-1] == "CARD_ACTIVATED" and notified(c.id) == [NotificationKind.CARD_ACTIVATED]

def test_create_card_sends_controls_with_ceilings(deps):
    c = create_card(deps, CH1, "acc1", None, Limits(monthly=eur("1500.00")), META); drain(deps)
    call = [x for x in deps.processor.calls if x[0] == "create_card"][0]
    assert call[3] == {LimitKind.PER_TRANSACTION: eur("10000.00"), LimitKind.DAILY: eur("20000.00"),
                       LimitKind.MONTHLY: eur("1500.00")}

def test_not_owner_is_not_found_and_audited(deps):
    with pytest.raises(NotFound): create_card(deps, CardholderPrincipal("ch2", None), "acc1", None, Limits(), META)
    assert last_global_or_card_audit().outcome == "DENIED"

def test_blocked_account_not_eligible(deps): ...  # AccountNotEligible

def test_card_limit(deps):
    insert_n(deps, "ch1", CardStatus.ACTIVE, 5)
    with pytest.raises(CardLimitReached): create_card(deps, CH1, "acc1", None, Limits(), META)

def test_closed_and_failed_do_not_count(deps):
    insert_n(deps, "ch1", CardStatus.ACTIVE, 4); insert_n(deps, "ch1", CardStatus.CLOSED, 3)
    insert_n(deps, "ch1", CardStatus.FAILED, 2)
    assert create_card(deps, CH1, "acc1", None, Limits(), META).status is CardStatus.PENDING

def test_concurrent_creates_at_cap_allow_one(deps):
    insert_n(deps, "ch1", CardStatus.ACTIVE, 4)
    results = run_in_threads(2, lambda: create_card(deps, CH1, "acc1", None, Limits(), META))
    assert sorted(type(r).__name__ for r in results) == ["Card", "CardLimitReached"]

def test_reject_fails_and_notifies(deps):
    deps.processor.create_mode = "reject"; c = create_card(...); drain(deps)
    c = get_card(c.id); assert c.status is CardStatus.FAILED and c.failed_at == T
    assert notified(c.id) == [NotificationKind.CARD_CREATION_FAILED]

def test_timeout_after_10_minutes(deps):
    deps.processor.create_mode = "async"; c = create_card(...); drain(deps)
    deps.clock.advance(minutes=9, seconds=59); assert fail_timed_out_creations(deps) == 0
    deps.clock.advance(seconds=1); assert fail_timed_out_creations(deps) == 1
    assert ("terminate_by_external_ref", c.id) in deps.processor.calls

def test_late_confirmation_terminates(deps):
    ...  # async, timeout -> FAILED, then confirm_creation(fp.confirm_async(c.id))
    assert get_card(c.id).status is CardStatus.FAILED
    assert audit_actions(c.id)[-1] == "LATE_CONFIRMATION_TERMINATED"

def test_account_blocked_before_activation_freezes(deps):
    deps.processor.create_mode = "async"; c = create_card(...); drain(deps)
    deps.accounts.set_status("acc1", "BLOCKED")
    with deps.engine.begin() as conn: confirm_creation(conn, deps, c.id, deps.processor.confirm_async(c.id))
    drain(deps); c = get_card(c.id)
    assert c.status is CardStatus.FROZEN and HoldType.ACCOUNT in c.holds
    assert deps.processor.cards[c.processor_card_ref].state.suspended
```

- [ ] **Step 2: Run** `uv run pytest tests/integration/test_creation.py -v` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS, then run the full suite `uv run pytest -q` → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: card creation with async processor activation"`

---

### Task 9: Freeze holds, close, rename, account events

**Files:**
- Create: `src/cards/services/fail_closed.py`, `src/cards/services/holds.py`, `src/cards/services/account_events.py`
- Test: `tests/integration/test_holds.py`, `tests/integration/test_close_rename.py`, `tests/integration/test_account_events.py`

**Interfaces:**
- Consumes: Tasks 3–8
- Produces:
  - `run_fail_closed(deps, card_id: str, mutate: Callable[[Card], list[AuditEntry]], *, expected_version: int | None = None) -> Card` — inside one transaction:
    1. Lock the card.
    2. Call `mutate(card)`, which returns the audit entries.
    3. Call `processor.apply_state(ref, intended_state(card), idempotency_key=f"fc-{uuid4()}")`.
    4. Save the card (`processor_sync = IN_SYNC`), append the audits, commit.

    On `ProcessorUnavailableError`: roll back, append audit `outcome=FAILED` in a new transaction, and raise `ProcessorUnavailable`. If the commit itself raises: in a new transaction, `request_sync(stored card)` and save it; best-effort `apply_state(intended_state(stored card))`; then re-raise.

    The commit is behind a seam, `_commit(conn)`, so tests can inject a failure.
  - `CARDHOLDER_HOLD_REASONS = None` (cardholder holds carry no reason)
  - `SUPPORT_HOLD_REASONS = {"CUSTOMER_REQUEST", "LOST_DEVICE", "CUSTOMER_UNREACHABLE", "OTHER"}`
  - `FRAUD_HOLD_REASONS = {"SUSPECTED_FRAUD", "CONFIRMED_FRAUD", "COMPROMISED_CARD", "INVESTIGATION", "OTHER"}`
  - `REMOVAL_REASONS = {"RESOLVED", "CUSTOMER_VERIFIED", "FALSE_POSITIVE", "PLACED_IN_ERROR", "OTHER"}`
  - `SILENT_FRAUD_REASONS = {"SUSPECTED_FRAUD", "INVESTIGATION"}`
  - `cardholder_freeze(deps, p: CardholderPrincipal, card_id, meta) -> Card`; `cardholder_unfreeze(deps, p, card_id, meta) -> Card`
  - `staff_place_hold(deps, s: StaffPrincipal, card_id, hold_type: HoldType, reason_code: str, note: str, notify_customer: bool, meta) -> Card`
  - `staff_remove_hold(deps, s: StaffPrincipal, card_id, hold_type: HoldType, reason_code: str, note: str, meta) -> Card`
  - `close_card(deps, p: CardholderPrincipal, card_id, confirm: bool, expected_version: int, meta) -> Card`
  - `rename_card(deps, p: CardholderPrincipal, card_id, nickname: str | None, meta) -> Card`
  - `handle_account_event(deps, event_id: str, account_id: str, kind: Literal["BLOCKED", "UNBLOCKED", "CLOSED"]) -> None` (dedupes on `processed_events(source="accounts", event_id)`)

Rules (spec §5.3–§5.7, §7.3, §10.3):
- Ownership: if a cardholder targets a card that isn't theirs, raise `NotFound`. Staff permission failures raise `Forbidden`. Every denial is audited `DENIED` on the card's chain.
- **Placing a hold reduces risk.** Lock the card, `place_hold`. On `ADDED` or `UPDATED`: audit `HOLD_PLACED` / `HOLD_UPDATED`, `request_sync`, save. On `NOOP`: return the card unchanged, with no audit.
- **Removing a hold:**
  - If other holds remain after removal, the card stays suspended. Do a plain transaction: audit `HOLD_REMOVED` and save (still suspended, no processor call needed).
  - If it's the last hold, the change increases risk. Use `run_fail_closed`.
  - If the hold is absent, return the card unchanged with no audit.
- Cardholder unfreeze removes only the `CARDHOLDER` hold.
- Staff writes require `reason_code` from the right set and a `note` of 1–1000 characters, else `ValidationError`.
- When support removes a `CARDHOLDER` hold, the reason must be `CUSTOMER_VERIFIED`.
- `notify_customer=False` is allowed only for `FRAUD` with a reason in `SILENT_FRAUD_REASONS`, else `ValidationError`. The flag is recorded in the audit `after`.
- Notifications:
  - placing a non-cardholder hold → `BANK_HOLD_PLACED`, unless silent;
  - removing a non-cardholder hold that leaves the card `ACTIVE` → `BANK_HOLD_REMOVED`;
  - closing → `CARD_CLOSED`.
- **Close:** `confirm is not True` raises `ValidationError`. A version mismatch raises `VersionConflict`. An already-`CLOSED` card returns as-is. A `PENDING` or `FAILED` card raises `InvalidState`. Otherwise call `close(CARDHOLDER_REQUEST)`, audit `CARD_CLOSED`, `request_sync`, notify.
- **Rename:** requires `assert_mutable`; audit `NICKNAME_CHANGED`.
- **Any write on a `CLOSED` card** (other than a repeat close) raises `InvalidState`.
- **Account events:**
  - `BLOCKED`: place an `ACCOUNT` hold on every `ACTIVE`/`FROZEN` card; `PENDING` cards are ignored (D3 re-checks at activation).
  - `UNBLOCKED`: remove the `ACCOUNT` hold, fail-closed if it was the last hold. If the processor is down, re-raise so the event is retried by the caller.
  - `CLOSED`: close live cards with `ACCOUNT_CLOSED`; `PENDING` cards go through `fail_creation`.

- [ ] **Step 1: Write the failing tests** (`active(deps)` inserts an ACTIVE card owned by `ch1` with a fake-processor ref)

```python
def test_cardholder_freeze_unfreeze(deps):
    c = active(deps)
    assert cardholder_freeze(deps, CH1, c.id, META).status is CardStatus.FROZEN; drain(deps)
    assert fp_state(deps, c).suspended
    c2 = cardholder_unfreeze(deps, CH1, c.id, META)
    assert c2.status is CardStatus.ACTIVE and not fp_state(deps, c).suspended
    assert audit_actions(c.id) == ["HOLD_PLACED", "HOLD_REMOVED"]

def test_cardholder_cannot_lift_fraud_hold(deps):
    c = active(deps); staff_place_hold(deps, FRAUD, c.id, HoldType.FRAUD, "SUSPECTED_FRAUD", "n", True, SMETA)
    cardholder_freeze(deps, CH1, c.id, META); out = cardholder_unfreeze(deps, CH1, c.id, META)
    assert out.status is CardStatus.FROZEN and list(out.holds) == [HoldType.FRAUD]

def test_fraud_removal_keeps_cardholder_hold(deps): ...           # scenario 8
def test_support_cannot_remove_fraud_hold(deps):                   # scenario 9
    ...; with pytest.raises(Forbidden): staff_remove_hold(deps, SUPPORT, c.id, HoldType.FRAUD, "RESOLVED", "n", SMETA)
    assert last_audit(c.id).outcome == "DENIED"
@pytest.mark.parametrize("note", ["", "x" * 1001, None])
def test_staff_note_required(deps, note): ...                      # ValidationError, card unchanged
def test_support_lifting_cardholder_hold_requires_customer_verified(deps): ...
def test_freeze_while_processor_down_is_pending(deps):             # scenario 11
    c = active(deps); deps.processor.down = True
    out = cardholder_freeze(deps, CH1, c.id, META)
    assert out.status is CardStatus.FROZEN and out.processor_sync is SyncState.PENDING
    deps.processor.down = False; drain(deps); assert get_card(c.id).processor_sync is SyncState.IN_SYNC
def test_unfreeze_while_processor_down_fails_closed(deps):
    ...; deps.processor.down = True
    with pytest.raises(ProcessorUnavailable): cardholder_unfreeze(deps, CH1, c.id, META)
    assert get_card(c.id).status is CardStatus.FROZEN
def test_unfreeze_commit_failure_repushes_stored_state(deps, monkeypatch):    # scenario 37
    c = frozen_by_cardholder(deps)
    monkeypatch.setattr(fail_closed, "_commit", raising(RuntimeError))
    with pytest.raises(RuntimeError): cardholder_unfreeze(deps, CH1, c.id, META)
    assert get_card(c.id).status is CardStatus.FROZEN and fp_state(deps, c).suspended
def test_silent_fraud_hold(deps):                                  # scenario 36
    staff_place_hold(deps, FRAUD, c.id, HoldType.FRAUD, "INVESTIGATION", "n", False, SMETA)
    assert notified(c.id) == [] and last_audit(c.id).after["notify_customer"] is False
    with pytest.raises(ValidationError):
        staff_place_hold(deps, FRAUD, c2.id, HoldType.FRAUD, "CONFIRMED_FRAUD", "n", False, SMETA)
def test_concurrent_freeze_unfreeze_converges(deps):
    c = active(deps)
    run_in_threads(20, lambda i: (cardholder_freeze if i % 2 else cardholder_unfreeze)(deps, CH1, c.id, META))
    drain(deps); final = get_card(c.id)
    assert fp_state(deps, final).suspended == (final.status is CardStatus.FROZEN)
    with deps.engine.connect() as conn: assert verify_chain(conn, f"card:{c.id}").ok

# test_close_rename.py
def test_close_requires_confirm(deps): ...                         # scenario 18
def test_close_frozen_card(deps): ...                              # scenario 19: fraud-frozen -> CLOSED, terminated at fake
def test_close_stale_version(deps): ...                            # VersionConflict
def test_closed_card_rejects_writes(deps): ...                     # scenario 20: freeze/rename/hold -> InvalidState; close again -> 200 same card
def test_rename(deps): ...                                         # NICKNAME_CHANGED, "Shop🛒" -> ValidationError

# test_account_events.py                                           # scenario 31
def test_block_unblock_close(deps): ...
def test_duplicate_event_ignored(deps): ...
def test_pending_card_on_closed_account_fails(deps): ...
```

- [ ] **Step 2: Run** `uv run pytest tests/integration/test_holds.py tests/integration/test_close_rename.py tests/integration/test_account_events.py -v` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: layered freeze holds, close, rename and account-driven changes"`

---

### Task 10: Transaction ingestion and query

**Files:**
- Create: `src/cards/processor/events.py`, `src/cards/transactions/__init__.py`, `src/cards/transactions/ingest.py`, `src/cards/transactions/query.py`
- Test: `tests/integration/test_transactions.py`

**Interfaces:**
- Produces (`events.py`; all normalized, so the vendor adapter maps raw payloads onto these):
  - `class TxnEventKind(StrEnum): AUTHORIZATION, CLEARING, REVERSAL, DECLINE`
  - `class TxnType(StrEnum): PURCHASE, REFUND, ATM_WITHDRAWAL, OTHER`
  - `class TxnStatus(StrEnum): PENDING, SETTLED, REVERSED, DECLINED`
  - `class DeclineReason(StrEnum): CARD_FROZEN, CARD_CLOSED, LIMIT_EXCEEDED, INSUFFICIENT_FUNDS, SUSPECTED_FRAUD, EXPIRED, OTHER`
  - `@dataclass(frozen=True) class TxnEvent(event_id: str, processor_txn_ref: str, processor_card_ref: str, kind: TxnEventKind, txn_type: TxnType, occurred_at: datetime, original_amount: Money, billing_amount: Money, merchant_name: str | None, merchant_city: str | None, merchant_country: str | None, mcc: str | None, decline_reason: DeclineReason | None = None)`
  - Card events: `CardCreatedEvent(event_id, external_ref, created: CreatedCard)`, `CardCreateRejectedEvent(event_id, external_ref)`, `CardTerminatedEvent(event_id, processor_card_ref | None, external_ref | None)`, `CardStatusEvent(event_id, processor_card_ref, suspended: bool)`
  - `ProcessorEvent = TxnEvent | CardCreatedEvent | CardCreateRejectedEvent | CardTerminatedEvent | CardStatusEvent`
- Produces (`ingest.py`): `class UnknownCardRef(Exception)`; `ingest_txn_event(conn, ev: TxnEvent, now) -> bool` (returns False for a duplicate). Inserts into `card_transaction_events` with `ON CONFLICT DO NOTHING`, then recomputes the transaction from **all** its stored events:
  - status precedence: DECLINE → `DECLINED`, else REVERSAL → `REVERSED`, else CLEARING → `SETTLED`, else `PENDING`;
  - amounts and merchant come from the event with the latest `occurred_at`;
  - `authorized_at` = earliest AUTHORIZATION (or DECLINE) `occurred_at`; `settled_at` = CLEARING `occurred_at`.

  Upserts `card_transactions` by `processor_txn_ref`. Unknown card ref raises `UnknownCardRef`.
- Produces (`query.py`): `@dataclass class CardTransaction(...)` (spec §4.5 fields); `list_transactions(conn, card_id, *, from_: datetime | None, to: datetime | None, status: TxnStatus | None, cursor: str | None, limit: int) -> tuple[list[CardTransaction], str | None]`; `get_transaction(conn, card_id, txn_id) -> CardTransaction | None`; `sum_spent(conn, card_id, start, end, currency) -> Money` (PENDING + SETTLED; types PURCHASE and ATM_WITHDRAWAL; filtered by `authorized_at`)

Cursor: urlsafe base64 of `f"{authorized_at.isoformat()}|{id}"`. Order by `authorized_at DESC, id DESC`.

- [ ] **Step 1: Write the failing tests**

```python
def test_auth_then_clearing(app_engine): ...           # one row PENDING -> SETTLED, billing amount from clearing
def test_clearing_before_auth_same_result(app_engine): ...
def test_duplicate_event_ingested_once(app_engine):
    with app_engine.begin() as conn:
        assert ingest_txn_event(conn, ev("e1"), T) and not ingest_txn_event(conn, ev("e1"), T)
def test_concurrent_duplicate_webhook_ingested_once(app_engine):
    run_in_threads(2, lambda: with_txn(app_engine, lambda c: ingest_txn_event(c, ev("e1"), T)))
    assert count("card_transaction_events") == 1 and count("card_transactions") == 1
def test_settles_after_card_closed(app_engine): ...    # scenario 21
def test_decline_reason_stored(app_engine): ...
def test_unknown_card_ref(app_engine): ...             # raises UnknownCardRef, nothing stored
def test_sum_spent_counts_purchase_and_atm_only(app_engine):
    # purchase 10.00 PENDING, atm 5.00 SETTLED, purchase 7.00 REVERSED, refund 3.00, declined 50.00
    assert sum_spent(conn, "c1", START, END, "EUR") == eur("15.00")
def test_pagination_and_filters(app_engine): ...       # 25 txns, limit 20 -> 20 + cursor -> 5 + None; status filter; from/to
```

- [ ] **Step 2: Run** `uv run pytest tests/integration/test_transactions.py -v` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: idempotent order-independent transaction ingestion"`

---

### Task 11: Limits service and usage

**Files:**
- Create: `src/cards/services/limits.py`
- Test: `tests/integration/test_limits_service.py`

**Interfaces:**
- Consumes: `validate_limits`, `is_risk_increasing`, `window_bounds`, `run_fail_closed`, `sum_spent`
- Produces:
  - `set_limits(deps, p: CardholderPrincipal, card_id, limits: Limits, expected_version: int, meta) -> Card`
  - `@dataclass(frozen=True) class Usage(spent: Money, remaining: Money, limit_source: Literal["CARDHOLDER", "PRODUCT_CEILING"])`
  - `compute_usage(conn, card: Card, settings: Settings, now: datetime) -> dict[Literal["daily", "monthly"], Usage]`

Rules: ownership → `NotFound`; `assert_mutable`; validate; version check. If the change is risk-increasing, apply it through `run_fail_closed` (mutate sets the limits). Otherwise use a plain transaction: set the limits, `request_sync`, save. Both paths audit `LIMITS_CHANGED` with before/after in API money format and notify `LIMITS_CHANGED`. `remaining = max(effective - spent, 0)`.

- [ ] **Step 1: Write the failing tests**

```python
def test_set_limits_pushes_ceiling_for_null(deps):          # scenario 12
    c = active(deps); set_limits(deps, CH1, c.id, Limits(per_transaction=eur("200.00"), monthly=eur("1500.00")), 0, META)
    drain(deps); assert fp_state(deps, c).controls[LimitKind.DAILY] == eur("20000.00")
def test_order_invalid(deps): ...                           # scenario 13
def test_currency_mismatch(deps): ...                       # scenario 15
def test_stale_version(deps): ...                           # scenario 16
def test_processor_down_increase_fails_decrease_pending(deps):   # scenario 17
    c = active(deps, limits=Limits(monthly=eur("1500.00"))); deps.processor.down = True
    with pytest.raises(ProcessorUnavailable): set_limits(deps, CH1, c.id, Limits(monthly=eur("2000.00")), 0, META)
    assert get_card(c.id).limits.monthly == eur("1500.00")
    out = set_limits(deps, CH1, c.id, Limits(monthly=eur("1000.00")), 0, META)
    assert out.processor_sync is SyncState.PENDING
def test_usage(deps):
    c = active(deps, limits=Limits(monthly=eur("1500.00")))
    ingest(purchase("410.00", at=T)); ingest(atm("35.10", at=T))
    u = compute_usage(conn, c, TEST_SETTINGS, T)
    assert u["monthly"] == Usage(eur("445.10"), eur("1054.90"), "CARDHOLDER")
    assert u["daily"].remaining == eur("19554.90") and u["daily"].limit_source == "PRODUCT_CEILING"
def test_remaining_floors_at_zero(deps): ...                # lower limit below spent -> remaining 0.00
```

- [ ] **Step 2: Run** `uv run pytest tests/integration/test_limits_service.py -v` → FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: spending limits with fail-closed increases and usage estimate"`

---

### Task 12: Card details reveal

**Files:**
- Create: `src/cards/services/reveal.py`
- Test: `tests/integration/test_reveal.py`

**Interfaces:**
- Produces: `reveal_card(deps, p: CardholderPrincipal, card_id: str, meta: RequestMeta) -> DisplayToken`

Rules, checked in order:
1. Ownership, else `NotFound`.
2. Status `ACTIVE` or `FROZEN`, else `InvalidState`.
3. `p.step_up_at` is set and `now - step_up_at <= 5 min`, else `StepUpRequired`.
4. Fewer than 10 successful `CARD_DETAILS_REVEAL_REQUESTED` events for this card in the last 24 h, else `RateLimited(retry_after = seconds until the oldest one ages out)`.
5. Fewer than 30 for this cardholder, else the same.

Count from `audit_events` (`action`, `outcome = SUCCESS`, `occurred_at`). Then call `processor.create_display_token`, audit `SUCCESS` (`after = {"expires_at": ...}` only), and notify `CARD_DETAILS_REVEALED`. Every denial is audited `DENIED`. The token is never passed to the audit, the logs or the DB.

- [ ] **Step 1: Write the failing tests**

```python
def test_requires_recent_step_up(deps):
    for step_up in [None, T - timedelta(minutes=5, seconds=1)]:
        with pytest.raises(StepUpRequired): reveal_card(deps, CardholderPrincipal("ch1", step_up), c.id, META)
    assert [e.outcome for e in audits(c.id)] == ["DENIED", "DENIED"]
def test_success_audits_and_notifies_without_token(deps):
    tok = reveal_card(deps, CardholderPrincipal("ch1", T), c.id, META)
    assert notified(c.id) == [NotificationKind.CARD_DETAILS_REVEALED]
    assert tok.token not in dump_all_tables(deps.engine)
def test_eleventh_reveal_on_card_rate_limited(deps): ...
def test_thirty_first_across_cards_rate_limited(deps): ...
@pytest.mark.parametrize("st", [CardStatus.PENDING, CardStatus.CLOSED, CardStatus.FAILED])
def test_non_live_rejected(deps, st): ...
def test_frozen_card_can_reveal(deps): ...
```

`dump_all_tables(engine) -> str` goes in `tests/support/factories.py`: a JSON dump of every row of every table. Task 18 reuses it.

- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: step-up protected card details reveal via processor token"`

---

### Task 13: HTTP foundation and cardholder API

**Files:**
- Create: `src/cards/api/__init__.py`, `api/app.py`, `api/errors.py`, `api/idempotency.py`, `api/pagination.py`, `api/serializers.py`, `api/cardholder.py`, `tests/support/auth.py`
- Test: `tests/api/test_cardholder_api.py`

**Interfaces:**
- Consumes: all services
- Produces:
  - `class AuthPort(Protocol): def cardholder(self, request: Request) -> CardholderPrincipal; def staff(self, request: Request) -> StaffPrincipal` (raise `Unauthenticated`)
  - `create_cardholder_app(deps: ServiceDeps, auth: AuthPort) -> FastAPI`
  - `api/errors.py`: an exception handler mapping `DomainError` → `{"error": {"code", "message", "request_id"}}` with `http_status`, plus `Retry-After` for `RateLimited`. FastAPI request-validation errors map to `VALIDATION_ERROR` (400). `MoneyFormatError` maps to `VALIDATION_ERROR`. Unknown exceptions return 500 with code `INTERNAL`, and the body never includes the exception text.
  - `request_id`: taken from the `X-Request-Id` header if it is a valid UUID, otherwise generated; echoed back in the response header.
  - `api/idempotency.py`: `run_idempotent(engine, actor_key: str, key: str | None, body: bytes, required: bool, fn: Callable[[], tuple[int, dict]], now) -> tuple[int, dict]`
    - Missing key when `required` → `ValidationError`.
    - Claim by `INSERT … ON CONFLICT DO NOTHING`, with state `IN_PROGRESS` and `request_hash = sha256(body)`.
    - On conflict: hash differs → `IdempotencyKeyReused`; state `DONE` → replay the stored status and body; `IN_PROGRESS` → `IdempotencyKeyReused` with message `"original request still in progress"` (my call; the spec only defines the code).
    - When `fn` finishes: store the result if status < 500, else delete the claim so a retry is possible.
    - Keys older than 24 h are ignored and replaced.
  - `api/pagination.py`: `parse_limit(raw: str | None) -> int` (1–100, default 20, else `ValidationError`)
  - `api/serializers.py`:
    - `card_cardholder_json(card, usage) -> dict` — exactly the spec §9.2 keys, no `processor_card_ref`, no `holds`, no `cardholder_id`
    - `card_staff_json(card, usage, roles) -> dict` — adds `cardholder_id`, `holds` (type, placed_by `{type, id}`, reason_code, note, notify_customer, placed_at), and `processor_card_ref` only if `staff_can(roles, VIEW_PROCESSOR_REF)`
    - `transaction_json(t) -> dict`; `audit_event_json(e) -> dict`
  - Routes exactly as spec §9.3. `POST /v1/me/cards` → 202. Card responses set `ETag: "<version>"`. `PUT .../limits` and `POST .../close` require `If-Match`: missing → `400 VALIDATION_ERROR`, mismatch → `412`. The limits body uses `null` for an unset limit. `GET /v1/me/cards` takes `status=` and `include=failed`. Closed cards are included by default, and the client groups them.
  - `tests/support/auth.py`: `HeaderAuth` reads `X-Test-Cardholder`, `X-Test-Step-Up-At`, `X-Test-Staff` and `X-Test-Roles` (comma-separated). It is test-only.

`RequestMeta.channel` comes from the `X-Client-Channel` header (`IOS`, `ANDROID` or `WEB`, defaulting to `WEB`). `source_ip` comes from the request client; `device_id` from `X-Device-Id`.

- [ ] **Step 1: Write the failing tests** (fixture `client` = `TestClient(create_cardholder_app(deps, HeaderAuth()))`, headers `CH1H`)

```python
def test_create_requires_idempotency_key(client): assert client.post("/v1/me/cards", json={"account_id": "acc1"}, headers=CH1H).json()["error"]["code"] == "VALIDATION_ERROR"
def test_create_replay_returns_same_card(client):
    h = {**CH1H, "Idempotency-Key": str(uuid4())}
    r1 = client.post("/v1/me/cards", json={"account_id": "acc1"}, headers=h); r2 = client.post(..., headers=h)
    assert r1.status_code == r2.status_code == 202 and r1.json()["id"] == r2.json()["id"] and count_cards() == 1
def test_same_key_different_body(client): ...           # 409 IDEMPOTENCY_KEY_REUSED
def test_card_json_shape(client):
    body = client.get(f"/v1/me/cards/{c.id}", headers=CH1H).json()
    assert set(body) == {"id", "account_id", "nickname", "last4", "expiry", "currency", "status", "frozen_by",
                         "can_unfreeze", "limits", "usage", "processor_sync", "closed_reason", "created_at",
                         "closed_at", "version"}
    assert body["usage"]["daily"]["limit_source"] == "PRODUCT_CEILING"
    assert re.fullmatch(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d\.\d{3}Z", body["created_at"])
def test_fraud_frozen_card_hides_reason(client): ...    # frozen_by == ["BANK"], can_unfreeze False, no "holds", no "SUSPECTED_FRAUD" substring in response text
def test_foreign_card_404(client): ...
def test_etag_and_if_match(client): ...                 # ETag '"0"'; PUT limits without If-Match -> 400; stale -> 412
def test_money_as_json_number_rejected(client): ...     # {"per_transaction": {"amount": 10.5, ...}} -> 400 VALIDATION_ERROR
def test_close_requires_confirm(client): ...
def test_transactions_pagination(client): ...           # limit=101 -> 400; next_cursor round trip
def test_reveal_step_up(client): ...                    # 403 STEP_UP_REQUIRED; with header -> display_token, expires_at, processor_sdk_config
def test_unauthenticated(client): ...                   # no header -> 401 UNAUTHENTICATED
def test_error_envelope_has_request_id(client): ...
def test_internal_error_hides_detail(client, monkeypatch): ...
```

- [ ] **Step 2: Run** `uv run pytest tests/api/test_cardholder_api.py -v` → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: cardholder REST API with idempotency and optimistic concurrency"`

---

### Task 14: Staff API, audited reads, audit search and export

**Files:**
- Create: `src/cards/api/staff.py`, `src/cards/services/audit_query.py`, `src/cards/jobs/__init__.py`, `src/cards/jobs/exports.py`
- Modify: `src/cards/api/app.py` (`create_staff_app`), `tests/support/fakes.py` (`FakeExportStore`)
- Test: `tests/api/test_staff_api.py`, `tests/integration/test_audit_export.py`

**Interfaces:**
- Produces:
  - `create_staff_app(deps: ServiceDeps, auth: AuthPort, export_store: ExportStore) -> FastAPI` — meant for internal-network deployment only (spec §9)
  - `class ExportStore(Protocol): def put(self, export_id: str, content: bytes, content_type: str) -> None; def get(self, export_id: str) -> bytes | None`
  - `list_card_audit(conn, card_id, viewer: StaffPrincipal, cursor, limit) -> tuple[list[dict], str | None]` — excludes `STAFF_VIEWED_*` events by other actors unless `staff_can(VIEW_OTHERS_READ_EVENTS)`
  - `search_audit(conn, *, actor_id=None, action=None, card_id=None, from_=None, to=None, cursor=None, limit=20) -> tuple[list[dict], str | None]`
  - `request_export(deps, s: StaffPrincipal, filters: dict, fmt: Literal["csv", "json"], meta) -> str` (export id; row in `audit_exports` with state `QUEUED`)
  - `run_exports_once(deps, export_store) -> int` (writes the file, sets `READY` and `expires_at = now + 24h`, appends `AUDIT_EXPORTED` to the global chain)
  - Routes exactly as spec §9.4, plus `GET /v1/staff/audit-exports/{id}`: 202 while queued, 200 with the file when ready, `404` after expiry.

Every staff route checks `staff_can` and raises `Forbidden` (audited `DENIED`). Audited reads:
- `GET card` → `STAFF_VIEWED_CARD`
- `GET transactions` → `STAFF_VIEWED_TRANSACTIONS`
- `GET card audit` → `STAFF_VIEWED_AUDIT`

These go on the card chain. Search goes on the global chain as `STAFF_SEARCHED_AUDIT`. A lookup with a `processor_card_ref` filter requires `VIEW_PROCESSOR_REF`. Lookup returns masked cards: the staff JSON without hold notes, since notes are fetched on the detail view. Hold `PUT`/`DELETE` bodies are `{reason_code, note, notify_customer?}` (`notify_customer` defaults to true). Staff requests use `channel = STAFF_CONSOLE`. Staff idempotency is optional (`required=False`).

- [ ] **Step 1: Write the failing tests**

```python
def test_lookup_by_customer_and_last4(staff_client): ...
def test_processor_ref_filter_requires_role(staff_client): ...         # Support -> 403, Fraud -> 200
def test_detail_visibility_by_role(staff_client): ...                  # Fraud sees processor_card_ref, Support doesn't; both see holds with notes
def test_staff_view_is_audited(staff_client): ...                      # scenario 27
def test_support_audit_view_hides_other_staff_reads(staff_client): ... # scenario 28
def test_support_cannot_remove_fraud_hold_http(staff_client): ...      # 403 FORBIDDEN
def test_fraud_freeze_one_call(staff_client): ...                      # PUT holds/FRAUD -> 200 FROZEN
def test_audit_search_compliance_only(staff_client): ...
def test_export_lifecycle(deps): ...                                   # queued -> run -> READY content has events; +24h -> 404; AUDIT_EXPORTED in global chain
```

- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: staff API with role-scoped views, audited reads and audit export"`

---

### Task 15: Processor webhooks

**Files:**
- Create: `src/cards/processor/webhook_auth.py`, `src/cards/api/webhooks.py`
- Modify: `src/cards/api/app.py` (`create_webhook_app`), `tests/support/fake_processor.py` (`FakeWebhookCodec`)
- Test: `tests/api/test_webhooks.py`

**Interfaces:**
- Produces:
  - `class WebhookVerifier(Protocol): def verify(self, headers: Mapping[str, str], body: bytes, now: datetime) -> bool`
  - `HmacSha256Verifier(secret: bytes, max_age=timedelta(minutes=5))`: header `X-Timestamp` (unix seconds) and `X-Signature` = hex `HMAC-SHA256(secret, f"{ts}.".encode() + body)`; compared with `hmac.compare_digest`
  - `class WebhookCodec(Protocol): def parse(self, body: bytes) -> ProcessorEvent`
  - `create_webhook_app(deps, verifier: WebhookVerifier, codec: WebhookCodec) -> FastAPI` with `POST /v1/processor/webhooks`
  - `handle_processor_event(deps, ev: ProcessorEvent) -> None`

Handling, all in one transaction per request:
1. A bad signature returns 401 and stores nothing; the rejection counter is incremented (a log metric).
2. Dedupe on `processed_events(source="processor", event_id)`. A duplicate returns 200.
3. Dispatch by event type:
   - `TxnEvent` → `ingest_txn_event`.
   - `CardCreatedEvent` → `confirm_creation`.
   - `CardCreateRejectedEvent` → `fail_creation`.
   - `CardTerminatedEvent`:
     - live card → `close(PROCESSOR_TERMINATED)`, actor `PROCESSOR_ACTOR`, audit `CARD_CLOSED`, notify `CARD_CLOSED`;
     - `PENDING` → `fail_creation`;
     - already closed → no-op.
   - `CardStatusEvent` that contradicts `intended_state` → no change; audit `DRIFT_DETECTED` with before = ours and after = processor's; page `P2`. If the processor is looser than us, also `request_sync`.
4. `UnknownCardRef` → insert into `webhook_dead_letters`, page `P2` `WEBHOOK_UNKNOWN_CARD`, return 200.
5. Return 200 only after the commit.

- [ ] **Step 1: Write the failing tests**

```python
def test_bad_signature_401_nothing_stored(webhook_client): ...      # scenario 24
def test_stale_timestamp_401(webhook_client): ...                   # 5 min + 1 s old
def test_duplicate_event_200_once(webhook_client): ...              # scenario 23
def test_card_created_activates(webhook_client, deps): ...
def test_card_created_for_failed_card_terminates(webhook_client, deps): ...   # scenario 34 via webhook
def test_processor_terminated_closes(webhook_client, deps): ...     # scenario 35: CLOSED, PROCESSOR_TERMINATED, CARD_CLOSED notified
def test_terminated_pending_becomes_failed(webhook_client, deps): ...
def test_contradicting_status_is_drift_not_applied(webhook_client, deps): ...
def test_unknown_card_dead_lettered(webhook_client, deps): ...
```

- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: signed, deduplicated processor webhooks"`

---

### Task 16: Reconciliation and expiry jobs

**Files:**
- Create: `src/cards/jobs/reconcile.py`, `src/cards/jobs/expiry.py`
- Test: `tests/integration/test_reconcile.py`, `tests/integration/test_expiry.py`

**Interfaces:**
- Produces:
  - `@dataclass class ReconcileReport(checked: int, repushed: int, alerted: int, closed: int, terminated_failed: int)`
  - `select_cards_for_reconcile(conn, now) -> list[Card]`: non-closed cards with `updated_at >= now - 25h`; plus non-closed cards where `int(sha256(id)[:8], 16) % 24 == now.hour`; plus `FAILED` cards with `failed_at >= now - 30d`
  - `reconcile_once(deps) -> ReconcileReport`
  - `run_expiry(deps) -> tuple[int, int]` (closed, notices sent)

Reconcile per card:
- **Live card:** compare `get_card(ref)` with `intended_state`.
  - Processor looser (not suspended when ours is; controls higher; not terminated when ours is) → `apply_state` with our state, audit `DRIFT_DETECTED` + `DRIFT_REPAIRED`, page `P2`.
  - Processor terminated while ours is live → close `PROCESSOR_TERMINATED` (same path as the webhook).
  - Processor otherwise stricter → audit `DRIFT_DETECTED`, page `P2`, change nothing.
- **FAILED card:** `get_card_by_external_ref(id)`. If it exists and isn't terminated → `terminate_by_external_ref` and audit `LATE_CONFIRMATION_TERMINATED`.
- One card's processor errors don't stop the run; they are counted and paged `P3` at the end.

Expiry, run daily:
- Cards whose `(expiry_year, expiry_month)` is before the current month in `CARD_LIMIT_TIMEZONE` → `close(EXPIRED)`, `request_sync` (terminate), notify `CARD_CLOSED`.
- Notices `CARD_EXPIRING` go out when the end of the expiry month is ≤ 30 days away, and again when it's ≤ 7 days away. Each is sent once, deduped by `processed_events(source="expiry", event_id=f"{card_id}:{30|7}")`.

- [ ] **Step 1: Write the failing tests**

```python
def test_looser_processor_repushed(deps): ...           # fake set_remote(suspended=False) for frozen card -> suspended True again, DRIFT_REPAIRED
def test_higher_remote_controls_repushed(deps): ...
def test_stricter_processor_alert_only(deps): ...
def test_remote_terminated_closes(deps): ...
def test_failed_card_existing_remotely_terminated(deps): ...
def test_selection_covers_every_card_daily(deps):       # 48 cards untouched for 2 days; union over 24 hourly runs == all
def test_one_card_error_does_not_stop_run(deps): ...
def test_expiry_closes_past_month(deps): ...            # expiry 11/2026, clock 2026-12-01T00:30 Kyiv -> CLOSED EXPIRED
def test_expiry_notices_once(deps): ...                 # 30-day and 7-day notices each exactly once across repeated runs
```

- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: processor reconciliation and card expiry jobs"`

---

### Task 17: WORM copy, audit verification job and retention

**Files:**
- Create: `src/cards/audit/worm.py`, `src/cards/audit/retention.py`
- Modify: `src/cards/audit/verifier.py` (anchor handling + `verify_job`), `tests/support/fakes.py` (`FakeWormStore`)
- Test: `tests/integration/test_worm_and_verify.py`, `tests/integration/test_retention.py`

**Interfaces:**
- Produces:
  - `class WormStore(Protocol): def put(self, key: str, content: bytes) -> None` (the bucket's retention lock is infrastructure config = 10 years; documented in the module docstring)
  - `deliver_worm_once(engine, store, clock) -> int` — for each `AUDIT_WORM` entry, put `canonical_json(full row incl. hash)` at key `f"{chain_key}/{seq:012d}-{event_id}.json"`
  - `check_worm_lag(engine, clock, alerter) -> None` — page `P2` `WORM_LAG` if the oldest undelivered entry is older than 15 min
  - `verify_job(engine, alerter) -> list[ChainResult]` — page `P1` `AUDIT_CHAIN_MISMATCH` for each failed chain
  - `RETENTION = timedelta(days=3653)` (10 years; leap days included)
  - `run_retention(retention_engine, clock) -> int`:
    - Per card whose `closed_at` or `failed_at` is ≤ now − RETENTION: in one transaction, append `RETENTION_PURGE` to the global chain with `after = {"card_id", "events_purged", "last_hash"}`, then delete the card's audit events, chain head, transactions, transaction events, holds and card row.
    - Global-chain staff events older than RETENTION: delete them in whole UTC days. Then set `audit_chain_heads["global"].anchor_hash` to the `hash` of the last deleted event, and append a `RETENTION_PURGE` summary.

`verify_chain` starts from `anchor_hash` (Task 4 column) and expects the first remaining event's `prev_hash` to equal it.

- [ ] **Step 1: Write the failing tests**

```python
def test_worm_copy_delivered(deps): ...
def test_worm_lag_alert(deps): ...                      # store down 15 min -> P2 WORM_LAG
def test_verify_job_alerts_on_tamper(deps, owner_engine): ...   # scenario 30
def test_purge_after_ten_years(deps, retention_engine):
    # card closed at T - RETENTION - 1 day; another closed at T - 9 years
    assert run_retention(retention_engine, FixedClock(T)) == 1
    assert get_card(old.id) is None and get_card(recent.id) is not None
    purge = last_global_audit(); assert purge.action == "RETENTION_PURGE" and purge.after["events_purged"] > 0
    with deps.engine.connect() as conn: assert all(r.ok for r in verify_all(conn))
def test_failed_card_uses_failed_at(deps, retention_engine): ...
def test_global_chain_purge_keeps_verification_green(deps, retention_engine): ...
```

- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: WORM audit copy, chain verification job and retention purge"`

---

### Task 18: Rate limits, log scrubbing and PAN-leak test

**Files:**
- Create: `src/cards/api/ratelimit.py`, `src/cards/logging_scrub.py`
- Modify: `src/cards/api/cardholder.py`, `src/cards/api/staff.py`, `src/cards/api/app.py` (install scrubber, rate-limit dependencies)
- Test: `tests/unit/test_logging_scrub.py`, `tests/api/test_rate_limits.py`, `tests/e2e/test_no_pan_anywhere.py`

**Interfaces:**
- Produces:
  - `check_rate(conn, key: str, limit: int, window: timedelta, now: datetime) -> None` — fixed window in `rate_counters` (`window_start = floor(now, window)`); raises `RateLimited(retry_after = seconds to window end)`
  - Applied as FastAPI dependencies:
    - cardholder write routes: key `f"ch-write:{id}"`, 30 per 60 s;
    - `POST /v1/me/cards`: additionally, cards created by the cardholder in the last 24 h (any status, from `cards.created_at`) must be < 10;
    - staff routes: key `f"staff:{user_id}"`, 300 per 60 s.
  - `PAN_PATTERN = re.compile(r"(?<!\d)\d{13,19}(?!\d)")`; `luhn_valid(digits: str) -> bool`; `scrub(text: str) -> str` replaces Luhn-valid matches with `[REDACTED_PAN]`; `class PanScrubFilter(logging.Filter)` scrubs `record.msg` and its args; `install_logging(level="INFO") -> None` sets up JSON logs with the filter on the root handler. Request and response bodies are never logged.

- [ ] **Step 1: Write the failing tests**

```python
def test_scrub_luhn_only():
    assert scrub("card 4111111111111111 ok") == "card [REDACTED_PAN] ok"
    assert scrub("order 4111111111111112") == "order 4111111111111112"     # not Luhn-valid
    assert scrub("id 123456789012") == "id 123456789012"                   # 12 digits
def test_filter_scrubs_args(caplog): ...
def test_thirty_first_write_in_minute_429(client): ...   # Retry-After header present
def test_eleventh_create_in_24h_429(client): ...          # includes failed cards
def test_staff_301st_request_429(staff_client): ...
def test_no_pan_anywhere(deps, client, staff_client, webhook_client, caplog):   # scenario 26
    # FakeProcessor.sandbox_pan = "4111111111111111" exists only inside the fake.
    # Full journey: create -> activate -> freeze -> unfreeze -> limits -> reveal -> txn webhooks -> staff views -> close
    blob = dump_all_tables(deps.engine) + caplog.text + all_response_bodies
    assert not [m for m in PAN_PATTERN.findall(blob) if luhn_valid(m)]
```

- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** → PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: rate limits, PAN log scrubbing and end-to-end leak test"`

---

### Task 19: Worker process and app entry points

**Files:**
- Create: `src/cards/worker.py`, `src/cards/main.py`
- Test: `tests/unit/test_worker_schedule.py`

**Interfaces:**
- Produces:
  - `@dataclass(frozen=True) class Job(name: str, every: timedelta, run: Callable[[], object])`
  - `build_jobs(deps, notification_sender, worm_store, export_store) -> list[Job]` with exactly these intervals:

    | Job | Interval |
    |---|---|
    | `processor_sync` | 1 s |
    | `notifications` | 1 s |
    | `worm` | 5 s |
    | `worm_lag` | 60 s |
    | `exports` | 10 s |
    | `creation_timeout` | 30 s |
    | `reconcile` | 1 h |
    | `expiry` | 24 h |
    | `audit_verify` | 24 h |

  - `run_forever(jobs, clock, stop: threading.Event) -> None` — a job's exception is logged and paged `P3`, and never kills the loop.
  - Retention runs as its own process, `python -m cards.worker --retention`, because it uses the `cards_retention` DB role. It runs every 24 h.
  - `cards/main.py`: `build_deps_from_env() -> ServiceDeps` raises `ConfigError` (refuses to start) when settings or a production adapter are missing. Entry points `cardholder_app()`, `staff_app()` and `webhook_app()` are factories for `uvicorn --factory`.
- [ ] **Step 1: Write the failing tests**

```python
def test_job_intervals():
    jobs = {j.name: j.every for j in build_jobs(fake_deps(), RecordingSender(), FakeWormStore(), FakeExportStore())}
    assert jobs == {"processor_sync": timedelta(seconds=1), "notifications": timedelta(seconds=1),
                    "worm": timedelta(seconds=5), "worm_lag": timedelta(seconds=60), "exports": timedelta(seconds=10),
                    "creation_timeout": timedelta(seconds=30), "reconcile": timedelta(hours=1),
                    "expiry": timedelta(hours=24), "audit_verify": timedelta(hours=24)}
def test_failing_job_does_not_stop_loop(): ...
def test_main_refuses_without_timezone(monkeypatch): ...  # ConfigError
```
- [ ] **Step 2: Run** → FAIL. **Step 3: Implement.** **Step 4: Run** the whole suite `uv run pytest -q` → all PASS.
- [ ] **Step 5: Commit** `git commit -m "feat: worker scheduler and app entry points"`

---

## Spec coverage map

| Spec | Task(s) |
|---|---|
| §4.1 Money | 1 |
| §4.2–4.4, §5.2–5.5 card model, holds, close, nickname | 3, 4, 9 |
| §5.1 creation, D2–D4 | 7, 8 |
| §5.6 expiry | 16 |
| §5.7 account events | 9 |
| §6 limits, windows, usage | 2, 11 |
| §7 permissions, staff console API | 3, 14 |
| §8.1–8.3 audit, integrity | 5, 14, 17 |
| §8.4 retention | 17 |
| §8.5 data boundaries, logging | 5, 12, 18 |
| §9.1 conventions | 13 |
| §9.2–9.3 cardholder API, reveal | 12, 13 |
| §9.4 staff API | 14 |
| §9.5 rate limits | 18 |
| §10.1–10.3 processor port, outbox, safety direction | 7, 9, 11 |
| §10.4 webhooks | 10, 15 |
| §10.5 reconciliation | 16 |
| §11 notifications | 6, 8, 9, 11, 12, 16 |
| §12 observability, contract tests, PAN log test | 7, 17, 18, 19 |
| §14 scenarios 1–37 | named in the tests of 8–18 |
