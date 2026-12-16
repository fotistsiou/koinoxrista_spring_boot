# Domain Model

Reference for the business logic of the app: what each entity is, how they relate,
and why. Programming concepts live in [GLOSSARY.md](GLOSSARY.md).

**Scope:** a portfolio project modelling the shared-expenses (κοινόχρηστα) workflow
of a small building. It is presented through its public GitHub repo and run
locally with Docker Compose; there is no live demo and no deployment (see
[Rejected](#rejected)).

Legend: ✅ built · ⏳ planned · ❓ open question

---

## The core idea

Every expense follows the same shape:

> A **Bill** (one expense) is split by a **SplitRule** among the participating
> **Apartments**, producing one **Debt** per apartment. Apartments settle their
> total balance with **Payments**.

```
Category 1 ──── N Bill N ──── 1 SplitRule (enum; set on Category, snapshot on Bill)
   │ N             │
   │               │ 1
   │               │
   │               N
   │             Debt N ──── 1 Apartment 1 ──── N Payment
   │                         N │     │ 1
   └───────────────────────────┘     │
                                     1
                                  AppUser
```

---

## Entities

### ✅ Apartment — table `apartment`
The fixed apartments of the building (Ισόγειο, 1ος, 2ος). Seeded on startup.

| Field | Type | Constraints |
|---|---|---|
| id | Long | PK, IDENTITY |
| name | String | not null, unique |

### ✅ AppUser — table `app_user`
A login account: one per apartment. The admin is also a resident (the owner of an
apartment), so every user belongs to an apartment; the admin's extra access comes
from the role.

| Field | Type | Constraints |
|---|---|---|
| id | Long | PK, IDENTITY |
| firstName, lastName | String | not null |
| email | String | not null, unique (the login username), stored **lowercase** |
| password | String | not null — a BCrypt **hash**, never plain text |
| role | Role (enum) | not null, `@Enumerated(STRING)` |
| apartment | Apartment | `@OneToOne(optional = false)`, `@JoinColumn(name = "apartment_id", nullable = false, unique = true)` |

`unique = true` on `apartment_id`: at most one user per apartment, enforced by the
DB. See [Users and access](#users-and-access).

### ✅ Category — table `category`
Groups bills and decides **how** they are split and **among whom**. Seeded on
startup. An **entity, not an enum**, because the admin can add and edit categories
at runtime (see [Category rules](#category-rules)).

| Field | Type | Constraints |
|---|---|---|
| id | Long | PK, IDENTITY |
| name | String | not null, unique |
| splitRule | SplitRule (enum) | not null, `@Enumerated(STRING)`, column `split_rule` |
| apartments | Set\<Apartment\> | `@ManyToMany`, join table `category_apartment` (`category_id`, `apartment_id`), `@OrderBy("id")` |

`apartments` = the apartments that share the bills of this category, loaded in id
order. Seeded:

| Category | SplitRule | Apartments |
|---|---|---|
| Κοινόχρηστο Ρεύμα | EQUAL_SPLIT | Ισόγειο, 1ος |
| Φυσικό Αέριο | METER_BASED | Ισόγειο, 1ος |
| Λέβητας – Βλάβες & Συντήρηση | EQUAL_SPLIT | Ισόγειο, 1ος |
| Απολύμανση | EQUAL_SPLIT | Ισόγειο, 1ος, 2ος |

### ✅ Bill — table `bill` (base class, `@Inheritance(JOINED)`)
One expense of one month. Holds the **data**; the SplitRule holds the **logic**.

| Field | Type | Constraints |
|---|---|---|
| id | Long | PK, IDENTITY |
| amount | BigDecimal(10,2) | not null — may be negative (credit bill) |
| billDate | LocalDate | not null, column `bill_date` |
| category | Category | `@ManyToOne`, FK `category_id`, not null |
| splitRule | SplitRule (enum) | not null, `@Enumerated(STRING)`, column `split_rule` — **snapshot** of the category's rule |

`splitRule` is copied from the category by `BillService` at registration;
controllers never set it. Changing a category's rule later affects only future
bills — existing bills (and their debts) keep the rule they were calculated with.

Electricity, boiler faults/maintenance and disinfection bills are plain `Bill`s
(only `amount` needed). Boiler costs have their own category (Λέβητας – Βλάβες &
Συντήρηση); they are no longer plain bills of the gas category.

### ✅ GasBill extends Bill — table `gas_bill`
The monthly gas bill, which needs meter data. Shares the `id` with `bill`
(`gas_bill.id` is a FK to `bill.id`).

**Each floor has its own boiler meter; there is no total building meter.** A meter
counts up over time, so a bill's share of the consumption comes from how much each
meter advanced since the previous gas bill, not from the readings themselves.

| Field | Type | Excel | Constraints |
|---|---|---|---|
| meterApartmentReading | Integer | Μ1 — the meter apartment's own meter (right meter, 1ος) | not null, column `meter_apartment_reading` |
| otherApartmentReading | Integer | Μ0 — the other participant's meter (left meter, Ισόγειο) | not null, column `other_apartment_reading` |
| previousMeterApartmentReading | Integer | Μ1 of the previous gas bill | nullable, column `previous_meter_apartment_reading` — null on the first gas bill |
| previousOtherApartmentReading | Integer | Μ0 of the previous gas bill | nullable, column `previous_other_apartment_reading` — null on the first gas bill |
| consumptionCharge | BigDecimal(10,2) | Ω — consumption-based part | not null, column `consumption_charge` |
| meterApartment | Apartment | the apartment Μ1 belongs to (currently 1ος) | `@ManyToOne(optional = false)`, FK `meter_apartment_id`, not null |

**fixedCharge** (Excel: ΕΔΑ+ΔΕΣΦΑ, the fixed part) = `amount − consumptionCharge`.
Computed, **not stored**.

**Previous readings are a snapshot**, copied from the previous gas bill of the same
category when the bill is registered or edited (see [Gas bill registration
rules](#gas-bill-registration-rules)). The calculator gets everything it needs from
the bill itself, so it stays **pure** (no repository lookup), and every bill is
**reproducible on its own**: recalculating it later gives the same debts, whatever
bills were added after it. Only the latest gas bill of a category may be edited or
deleted, so no snapshot can become stale (see [Latest-only
rule](#latest-only-rule-for-gas-bills)).

### ✅ Debt — table `debt`
What **one** apartment owes for **one** bill. Derived from its bill: never edited
or deleted on its own; it is recalculated or removed only together with its bill
(see [Bill editing](#bill-editing), [Deleting a bill](#deleting-a-bill)).

| Field | Type | Constraints |
|---|---|---|
| id | Long | PK, IDENTITY |
| amount | BigDecimal(10,2) | not null — may be negative |
| bill | Bill | `@ManyToOne`, FK `bill_id`, not null |
| apartment | Apartment | `@ManyToOne`, FK `apartment_id`, not null |

No paid/unpaid status.

### ✅ Payment — table `payment`
Money an apartment handed over, as a lump sum covering many debts.

| Field | Type | Constraints |
|---|---|---|
| id | Long | PK, IDENTITY |
| amount | BigDecimal(10,2) | not null |
| paymentDate | LocalDate | not null, column `payment_date` |
| apartment | Apartment | `@ManyToOne`, FK `apartment_id`, not null |

Linked to the **Apartment**, not to specific Debts.

---

## Relationships

| Relationship | Cardinality | Annotation (owning side) | FK lives in |
|---|---|---|---|
| AppUser → Apartment | 1 – 1 | `@OneToOne` on AppUser | `app_user.apartment_id` |
| Bill → Category | N – 1 | `@ManyToOne` on Bill | `bill.category_id` |
| Category → Apartment | N – N | `@ManyToMany` + `@JoinTable` on Category | `category_apartment` (`category_id`, `apartment_id`) |
| GasBill → Bill | inheritance | `@Inheritance(JOINED)` on Bill | `gas_bill.id` |
| GasBill → Apartment (meterApartment) | N – 1 | `@ManyToOne` on GasBill | `gas_bill.meter_apartment_id` |
| Debt → Bill | N – 1 | `@ManyToOne` on Debt | `debt.bill_id` |
| Debt → Apartment | N – 1 | `@ManyToOne` on Debt | `debt.apartment_id` |
| Payment → Apartment | N – 1 | `@ManyToOne` on Payment | `payment.apartment_id` |

All relationships are **unidirectional** for now (the "many" side knows the "one"
side, not the other way round; for Category ↔ Apartment, Category knows its
apartments, Apartment does not know its categories).

---

## Enums

| Enum | Values | Why enum |
|---|---|---|
| Role | ADMIN, RESIDENT | fixed, developer-defined; decides what a user may access (see [Users and access](#users-and-access)) |
| SplitRule | EQUAL_SPLIT ("Ισόποσα"), METER_BASED ("Με μετρητές") | fixed, developer-defined; the admin chooses one per category, never creates one. Each constant carries a Greek `label` for the UI; the DB stores the constant name |

---

## Split rules

**EQUAL_SPLIT** — `amount / number of participating apartments`.
Electricity, boiler faults & maintenance (÷2); disinfection (÷3).

**METER_BASED** — monthly gas bill only:
- Ω = consumptionCharge (stored); fixedCharge = amount − Ω (computed), always
  split 50/50
- ΔM1 = meterApartmentReading − previousMeterApartmentReading,
  ΔM0 = otherApartmentReading − previousOtherApartmentReading
- **X1** (meter apartment) = Ω · ΔM1 / (ΔM1 + ΔM0) + (amount − Ω) / 2
- **X0** (the other participating apartment, Ισόγειο) = amount − X1
- **First gas bill of a category** (no previous readings): the readings count
  as-is, i.e. ΔM = the reading itself.
- **Neither boiler ran** (ΔM1 + ΔM0 = 0): Ω is split 50/50.

Ω follows the hours each floor's boiler ran since the previous bill; the fixed part
is shared equally. Rounding: see [Rounding rules](#rounding-rules).

---

## Bill registration and calculation

**Strategy** — one calculator per SplitRule, behind one interface:

```java
interface SplitCalculator {
    SplitRule supportedRule();
    Map<Apartment, BigDecimal> calculate(Bill bill, Set<Apartment> participants);
}
```

Implemented by `EqualSplitCalculator` and `MeterBasedSplitCalculator`
(`@Component`s in `service/split`). Calculators are **pure**: no repositories, no
Debt creation — they only return each apartment's share.

**`BillService.registerBill(bill)`**, `@Transactional`:
1. Reload the category by id (fails with "Category not found" if missing).
2. **Guard** (`checkBillMatchesCategory`), checked in **both directions**: a
   `GasBill` needs a `METER_BASED` category, and a plain `Bill` needs a category
   that is not `METER_BASED`. It runs **before anything is saved** (fail fast).
3. **Gas bills only:** `applyPreviousReadings` — check the
   [gas bill registration rules](#gas-bill-registration-rules) and copy the
   previous readings onto the bill, also before anything is saved.
4. Copy the category's rule to the bill (`bill.splitRule` = snapshot).
5. Save the bill.
6. `recalculateDebts`: pick the calculator by `bill.splitRule`, calculate the
   shares for the category's apartments, save one Debt per apartment.

`MeterBasedSplitCalculator` keeps its own "requires a GasBill" check as **defense
in depth**: the service guard already stops that case, but the calculator stays
correct even when called on its own. Any failure rolls back everything — there is
never a bill without its debts.

### Gas bill registration rules

`BillService.applyPreviousReadings(gasBill, previous)` checks a gas bill against the
**previous gas bill of the same category**. Registration and editing share it; only
the lookup of `previous` differs:

- **Registration:** the latest gas bill of the category
  (`GasBillRepository.findFirstByCategoryIdOrderByBillDateDescIdDesc`).
- **Edit:** the latest gas bill of the category **other than the edited one**
  (`findFirstByCategoryIdAndIdNotOrderByBillDateDescIdDesc`) — i.e. the bill before
  it.

Then:

- **No previous bill** → this is the first gas bill: the previous readings are set
  to `null` and the calculator counts the readings as-is. On edit this also
  **resets** any old snapshot (e.g. the bill is moved to a `METER_BASED` category
  that has no other gas bills).
- **Previous bill found** → the bill must:
  1. be **dated after** the previous one;
  2. keep the **same meter apartment**;
  3. **not have lower readings** (Μ1 and Μ0 each ≥ the previous bill's).

  Then the previous bill's Μ1 / Μ0 are copied into `previousMeterApartmentReading` /
  `previousOtherApartmentReading`.

Each rule throws `IllegalArgumentException`, which the gas form shows as a form
error. The calculator's own "no negative ΔM" guard is defense in depth for the same
rule.

### Latest-only rule for gas bills

Only the **latest** gas bill of a category (by date, then id) may be **edited or
deleted** — `BillService.requireLatest`, used by `updateGasBill` (through
`loadLatestGasBill`) and by `deleteBill`. The next bill holds a snapshot of this
bill's readings, so changing or removing an older one would leave that snapshot
pointing at values that no longer exist; with the latest-only rule, **no snapshot
can become stale**.

An older gas bill is rejected with `IllegalArgumentException` ("Only the latest gas
bill can be changed or deleted"). Opening its edit page or deleting it redirects to
`/admin/bills`, which shows the message as a flash **`errorMessage`**.

## Bill editing

Plain bills and gas bills are edited through their own forms and service methods.
Gas bills: only the latest of a category (see [Latest-only
rule](#latest-only-rule-for-gas-bills)).

### Plain bills

**`BillService.updateBill(billId, amount, billDate, categoryId)`**, `@Transactional`:
1. Load the bill (fails with `EntityNotFoundException` → **404** if missing). A
   `GasBill` is rejected ("Gas bills are edited through the gas bill form").
2. Load the new category and run the same guard as registration — a plain bill may
   move only to an `EQUAL_SPLIT` category. The edit form lists only `EQUAL_SPLIT`
   categories anyway.
3. Update amount, date and category, and **snapshot the category's rule again**.
4. Delete the old debts (`DebtRepository.deleteByBillId`) — debts are derived data.
5. Recalculate through the **same `recalculateDebts` path as registration**, so a
   bill's debts are always computed one way.

No `save()` call: the bill was loaded by `findById` inside the transaction, so it is
a **managed entity** and dirty checking writes the `UPDATE` on commit. One
transaction: if the recalculation fails, the old amount and the old debts stay.

**Pages:** `GET /admin/bills/{id}/edit` shows the form prefilled; it returns **404**
for a missing bill and **redirects a gas bill to `/admin/gas-bills/{id}/edit`**.
`POST /admin/bills/{id}` saves and redirects to `/admin/bills` with a success
message; validation and guard errors re-show the form. The bills list shows the
"Επεξεργασία" link on every row.

### Gas bills

**`BillService.updateGasBill(billId, changes)`**, `@Transactional`:
1. Load the bill through `loadLatestGasBill`: missing, or not a `GasBill` →
   `EntityNotFoundException` (**404**); not the latest of its category →
   `IllegalArgumentException`.
2. Load the new category and run the same guard as registration (a gas bill needs a
   `METER_BASED` category).
3. Copy amount, Ω, Μ1, Μ0, meter apartment, date and category, and **snapshot the
   category's rule again**.
4. `applyPreviousReadings` against the bill before this one — the **same rules as
   registration** (see [Gas bill registration
   rules](#gas-bill-registration-rules)); with no previous bill the snapshot is
   reset to `null`.
5. Delete the old debts (`deleteByBillId`) and recalculate through
   `recalculateDebts`.

No `save()` — dirty checking, as for plain bills; one transaction, so a failed rule
or calculation leaves the old values and debts.

**Pages:** `GET /admin/gas-bills/{id}/edit` shows the gas form prefilled — **404**
for a missing bill or a plain bill; an older gas bill redirects to `/admin/bills`
with a flash `errorMessage`. `POST /admin/gas-bills/{id}` saves and redirects to
`/admin/bills` with a success message; validation errors and rule errors (including
the latest-only rule) re-show the form.

### Shared forms

**Create and edit share one template and one form object per bill type**
(`admin/bill-form.html` + `BillForm`, `admin/gas-bill-form.html` + `GasBillForm`).
The form's `id` is `null` on create (`isEditing()` false) and, on edit, is **always
set from the URL path** (`@PathVariable`) — never trusted from the submitted
request. The path decides which bill is changed.

## Deleting a bill

**`BillService.deleteBill(billId)`**, `@Transactional`:
1. Load the bill (fails with `EntityNotFoundException` → **404** if missing).
2. **Gas bills only:** `requireLatest` — an older gas bill is rejected (see
   [Latest-only rule](#latest-only-rule-for-gas-bills)).
3. Delete its debts first — `DebtRepository.deleteByBillId`, one bulk `DELETE`
   (`debt.bill_id` is a FK to `bill`, so the bill cannot go first).
4. Delete the bill (for a `GasBill`, Hibernate also deletes the `gas_bill` row).

One transaction: either the bill and all its debts are gone, or nothing is — never
debts without their bill. **Hard delete**, chosen for the demo (see
[Rejected](#rejected): storno entries). No cascade from Bill to Debt — Bill does not
know its debts (relationships stay unidirectional); the service deletes them
explicitly.

Triggered from `/admin/bills` by a POST form per row
(`POST /admin/bills/{id}/delete`), which redirects back to the list with a success
message — or, for an older gas bill, with a flash `errorMessage`.

## Excel export

✅ `GET /admin/bills/export` (ADMIN only, through the `/admin/**` rule) downloads an
`.xlsx` file named `koinoxrista-<today>.xlsx`, linked as "Λήψη σε Excel" on
`/admin/bills`. Two sheets:

| Sheet | One row per | Columns |
|---|---|---|
| Λογαριασμοί | debt (newest bill first) | Ημερομηνία, Κατηγορία, Ποσό λογαριασμού, Διαμέρισμα, Μερίδιο |
| Υπόλοιπα | apartment (by id) | Διαμέρισμα, Χρεώσεις, Πληρωμές, Υπόλοιπο |

- **One row per debt ("long" format)**, not one row per bill with a column per
  apartment: the columns stay fixed, and Excel's filter or a pivot table gives the
  per-bill view when needed.
- **Amounts are written as numbers** with format `#,##0.00`, dates as dates with
  `dd/mm/yyyy`, so sums, sorting and filtering work in Excel. `BigDecimal` is
  converted to `double` only when the cell is written (Excel stores every number as
  a double).
- Header row frozen, AutoFilter on every sheet, **fixed column widths** instead of
  `autoSizeColumn` (which measures text with system fonts through AWT, and a slim
  Docker image may have none).

**Layers:**
- `BillWorkbookWriter` (`service/export`) — **pure**: gets the debts and balances
  and writes the workbook to an `OutputStream`; no repository, no transaction.
  Unit-tested by writing to memory and reading the bytes back.
- `BillExportService.exportWorkbook()`, `@Transactional(readOnly = true)` — loads
  the data with the existing queries (`DebtRepository.findAllWithBillAndApartment`,
  `ApartmentRepository.findAllBalances`) and returns the file as `byte[]`.
- `AdminBillExportController` — its **own controller**, so the export does not run
  `AdminBillController`'s `@ModelAttribute("categories")` query; returns
  `ResponseEntity<byte[]>` with `Content-Disposition: attachment`.

---

## Category rules

- A `METER_BASED` category needs **exactly 2 apartments** — checked in
  `CategoryForm` (`@AssertTrue`) and again in `CategoryService.save`.
- Names are **unique** — checked in the controller (`existsByName` /
  `existsByNameAndIdNot` on edit), backed by the DB unique constraint.
- The rule **may be changed even when bills exist**: bills keep their snapshot,
  so only future bills use the new rule.

---

## Rounding rules

Shares must always **sum exactly** to the bill amount.

**EQUAL_SPLIT**
- share = amount ÷ n, rounded **DOWN** (toward zero) to 2 decimals.
- The leftover cents go one by one to the apartments in ascending id order
  (Ισόγειο first). E.g. 100.00 ÷ 3 → 33.34 / 33.33 / 33.33.
- Works for negative amounts too: −4.55 ÷ 2 → −2.28 / −2.27.

**METER_BASED**
- X1 = Ω · ΔM1 ÷ (ΔM1 + ΔM0) + (amount − Ω) ÷ 2 is rounded **HALF_UP** to 2
  decimals **once, at the end, and only X1** (the intermediate division keeps 10
  decimals).
- X0 = `amount − X1`, never rounded on its own — so X1 + X0 = amount exactly.
- Guards (each throws `IllegalArgumentException`): the bill must be a `GasBill`,
  there must be exactly 2 participants, `meterApartment` must be one of them, and
  no ΔM may be negative (a reading lower than the previous one).

---

## Admin pages

| URL | Page | Result |
|---|---|---|
| `/admin/bills/new` | plain bill form: category, amount, date | `Bill` with `EQUAL_SPLIT` |
| `/admin/gas-bills/new` | monthly gas bill form: category, amount, Ω (`consumptionCharge`), Μ1 (`meterApartmentReading`), Μ0 (`otherApartmentReading`), meter apartment, date | `GasBill` with `METER_BASED` |
| `/admin/bills` | all bills, newest first, each with its debts per apartment, a delete button and an edit link; a "Λήψη σε Excel" link; shows flash `successMessage` / `errorMessage` | — |
| `/admin/bills/export` | — (file download) | `.xlsx` with all debts and the balances (see [Excel export](#excel-export)) |
| `/admin/bills/{id}/edit` | plain bill form, prefilled (a gas bill redirects to `/admin/gas-bills/{id}/edit`); posts to `POST /admin/bills/{id}` | updated `Bill`, debts recalculated |
| `/admin/gas-bills/{id}/edit` | gas bill form, prefilled — latest gas bill of the category only (older → `/admin/bills` with `errorMessage`); posts to `POST /admin/gas-bills/{id}` | updated `GasBill`, snapshot re-checked, debts recalculated |
| `POST /admin/bills/{id}/delete` | — (no page; redirects to `/admin/bills`) | bill and its debts deleted (older gas bill → `errorMessage`) |
| `/admin/apartments` | each apartment with total debts, total payments and balance, plus a "Πληρωμή" link per row | — |
| `/admin/payments/new` | payment form: apartment, amount, date | `Payment` |
| `/admin/categories` | all categories by name, with rule and apartments | — |
| `/admin/categories/new` | category form: name, rule, participating apartments | new `Category` |
| `/admin/categories/{id}/edit` | same form, prefilled | updated `Category` |

- **The category sets the SplitRule**; the bill forms never ask for it. The plain
  bill form lists only `EQUAL_SPLIT` categories, the gas form only `METER_BASED`
  ones, so the form type and the rule always match. `BillService` enforces the same
  rule again (see the guards above).
- The category forms redirect to `/admin/categories` after saving.
- After a successful registration each bill form redirects back to **itself** (empty
  form plus a success message), ready for the next bill. Validation errors and
  calculator errors re-show the form with the entered values.
- **Balances page** (`/admin/apartments`): balance > 0 = owes (χρωστάει),
  < 0 = credit / overpayment (πίστωση), 0 = settled (εξοφλημένο).
- **Payment form** (`/admin/payments/new`): the date is always prefilled with
  today. Opened from the balances page via `?apartmentId=…`, it is also prefilled
  with that apartment and, **only if the apartment owes**, with its current balance
  as the amount. After saving it redirects to `/admin/apartments` with a success
  message.

---

## Balance calculation

**balance = Σ(debts) − Σ(payments)** per apartment — never stored (principle 6).

- Computed **in the database** by `ApartmentRepository.findAllBalances`, with
  **one scalar subquery per sum** (one over `Debt`, one over `Payment`). Never one
  query that joins both debts and payments and then sums: every debt row would be
  repeated once per payment row (join fan-out), inflating both totals.
- `SUM` over no rows returns `NULL` (an apartment without debts or payments); the
  `ApartmentBalance` record turns it into `0`.
- `ApartmentBalance.balance()` = `totalDebts − totalPayments`.

## Payment rules

- **Amount must be positive** — a payment is money received. Refunds, if ever
  needed, are a separate concept, not a negative payment.
- **Date cannot be in the future.**
- **Overpayment needs no special handling** — it shows up as a negative balance
  (principle 5).
- **No PaymentService, on purpose:** registering a payment has no business logic,
  so `AdminPaymentController` saves through `PaymentRepository` directly (no
  pass-through services).

---

## Users and access

**Roles**
- **ADMIN** — manages everything under `/admin/**`. The admin is also the resident
  of the 1st floor (1ος), so the admin account is linked to that apartment.
- **RESIDENT** — sees only their own apartment.

**Accounts (✅ built)**
- **No public registration.** The admin account is created on startup by
  `AdminSeeder` (only when `app_user` is empty); resident accounts are created by
  the admin at `/admin/users/new`.
- The **temporary password** is generated by the server: 12 characters from an
  alphabet without ambiguous characters (no `0/O`, `1/l/I`). It is stored only as a
  BCrypt hash and shown to the admin **exactly once**, right after creation; the
  admin hands it to the resident.
- **Exactly one user per apartment**; **email unique**; emails are stored
  **lowercase** (trimmed and lowercased on save and on login lookup).
- A new resident always gets the RESIDENT role — the form has no role field.

**Access rules**
- `/admin/**` is **ADMIN only**; every other page requires a logged-in user.
- `/` redirects by role: admin → `/admin/apartments`, resident → `/my`.
- `/my` shows the resident's balance, debts and payments. The apartment comes from
  the **authenticated user**, never from the request (no apartment id in the URL).
- Login and logout are session-based (Spring Security's default login page; logout
  is a POST).

| URL | Page | Access |
|---|---|---|
| `/` | redirect by role | logged in |
| `/my` | the resident's own balance, debts and payments | logged in |
| `/admin/users` | all users by apartment; shows a new temporary password once | ADMIN |
| `/admin/users/new` | new resident form: first name, last name, email, apartment (only apartments without a user) | ADMIN |

---

## Locked principles

1. **1 Bill → N Debts** — one debt per participating apartment.
2. **The rule lives on the Category; each bill keeps a snapshot of it.** History:
   the rule used to live on the Bill, because the gas category had two rules
   (METER_BASED for the monthly bill, EQUAL_SPLIT for boiler faults/maintenance).
   Moving boiler costs into their own category removed that reason. The snapshot
   keeps old bills correct when a category's rule changes.
3. **Logic (SplitRule) ≠ data (Bill)** — the rule is shared and stateless; monthly
   values live on the bill.
4. **Inheritance on Bill (JOINED)** — no nullable meter columns on non-gas bills.
5. **Overpayment (ρέστα) = negative balance**, not a separate field.
6. **No stored totals** — balance = Σ(debts) − Σ(payments). One source of truth.
7. **Negative amounts self-balance** — no special handling.
8. **Debt has no paid/unpaid status** — payments settle the balance in aggregate,
   not debt-by-debt.
9. **Payment links to Apartment, not to Debts** — the owner is paid a lump sum, so
   a payment is never allocated against specific debts.
10. **AppUser and Apartment stay separate entities** — an apartment is a physical
    unit that owns the financial history (debts, payments); a user is a person
    with credentials, and the occupant can change. Merging them would mix
    identity/security with finance (SRP) and hard-code the one-user-per-apartment
    assumption.
11. **Store the values entered from the source document, compute the derived
    ones** — e.g. GasBill stores `amount` and `consumptionCharge` (Ω) as printed on
    the gas bill and computes `fixedCharge`. Same idea as no stored totals: one
    source of truth, nothing to drift.

**Data access and templates** (technical, but locked the same way — see GLOSSARY
*Open Session in View*, *FetchType*, *Filtering in the database vs in Java*):

12. **`spring.jpa.open-in-view=false`** — no Hibernate session during rendering.
13. **All `@ManyToOne` / `@OneToOne` are `fetch = LAZY`**; each page fetches what it
    needs explicitly (`join fetch` / `@EntityGraph`).
14. **Data for a page is loaded in a repository/service**, never lazily from a
    template (e.g. `ResidentAccountService` builds `ResidentAccount` for `/my`).
15. **Filtering happens in the database, not in Java** (`WHERE`, not
    `stream().filter`).
16. **Admin templates live flat under `templates/admin/`**: `<plural>.html` for
    lists, `<singular>-form.html` for forms (e.g. `users.html`, `user-form.html`).

---

## Rejected

Alternatives considered and turned down, with the reason — so they are not
re-proposed without new information.

- **Reversal (storno) entries instead of deleting a bill:** a wrong bill would stay,
  and a new opposite entry would cancel it. This is the norm in banking/accounting,
  because it keeps a full audit trail. Rejected for the demo: it would need a status
  on debts (or on bills) and filtering by it in every query (balances, `/my`, the
  bills list). Hard delete was chosen instead (see
  [Deleting a bill](#deleting-a-bill)).
- **Live demo** (a `demo` profile, sample data reset on every startup, a "Demo"
  banner, "Sign in as admin / resident" buttons, hosting as a subdomain of the
  Personal Site): dropped on 14/12/2026. The project is presented through its
  public repo only, with Docker Compose for running it locally.
- **Tailwind + Alpine styling and a custom login page:** dropped on 14/12/2026.
  No target job posting asks for them, and Spring Security's default form login
  already works. The UI stays plain Thymeleaf.
- **Hiding Edit/Delete on older gas bills, Greek messages from the service:** not
  done (they belonged to the dropped styling phase). Both are cosmetic: the
  latest-only rule is enforced on the server, which rejects the action with a flash
  `errorMessage`; the service messages stay in English inside a Greek UI. Listed as
  known limitations in the README.

---

## Open questions

- ✅ ~~**Participants:** where do we store *which* apartments share an expense?~~
  **Resolved:** on the Category (`Category.apartments`, `@ManyToMany`). History is
  safe: Debts are computed once, when a bill is entered, and stored — so later
  changes to a category's apartments affect only future bills.
- ✅ ~~**Floor meter owner:** which apartment does the Μ1 meter
  (`meterApartmentReading`) belong to?~~ **Resolved:** stored on GasBill as
  `meterApartment`, next to `meterApartmentReading` — never null, and each bill
  keeps its own value, so history stays correct. Not on Category (would be null
  for every non-gas category), not on Apartment (a gas concept on an unrelated entity), and never as a hard-coded
  apartment name in the service.
- ✅ ~~**Where the split logic lives:** methods on the `SplitRule` enum, or a
  calculation service that switches on the rule?~~ **Resolved:** Strategy pattern
  — one `SplitCalculator` per rule, chosen by `BillService` (see
  [Bill registration and calculation](#bill-registration-and-calculation)).
- ✅ ~~**Export:** Excel only (Apache POI).~~ **Resolved:** see
  [Excel export](#excel-export).
- ✅ ~~**Gas form category:** choosing a non-gas category for a gas bill would
  still be calculated.~~ **Resolved:** categories carry a SplitRule; the bill-form
  dropdowns are filtered by rule, and the `BillService` guard rejects a `GasBill`
  in a non-`METER_BASED` category.
- ❓ **Gas form input:** the admin enters `amount` and Ω (`consumptionCharge`) from
  the gas bill; form design not decided yet.
