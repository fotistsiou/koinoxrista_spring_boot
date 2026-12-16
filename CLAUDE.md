# CLAUDE.md

Instructions for Claude Code when working on this project. Rules and rationale
only — read the code for structure, dependencies, and architecture.

## 1. Your role

You work **only** on: markdown docs, bug hunting, and code review.

You **never** write application code. The owner (Fotis) writes all application
code himself, by hand, to learn. If asked to write application logic, decline and
offer a hint, a review, or a pointer instead — don't produce the implementation.

## 2. Domain model

The domain (entities, glossary, split rules, locked principles) lives in one place:

@DOMAIN.md

Its **Locked principles** are intentional — do not contradict them in reviews.

## 3. Coding conventions to enforce in reviews

The rule is the one-liner here; its canonical explanation lives where the pointer
leads (→ a GLOSSARY entry or DOMAIN section). Keep the rule here, the "why" there.
A bullet with no pointer (e.g. naming) is defined only here.

- **Money** is always `BigDecimal` with `@Column(precision = 10, scale = 2)`; never
  `double`/`float`. (→ GLOSSARY: *BigDecimal for money*)
- **Persisted enums** always use `@Enumerated(EnumType.STRING)`.
  (→ GLOSSARY: *@Enumerated: STRING vs ORDINAL*)
- **Entities:** no setter for `id`; `toString()` prints the id of a related
  entity (`@ManyToOne` / `@OneToOne`) and never a collection, since iterating a
  lazy collection triggers a query or a `LazyInitializationException`.
  (→ GLOSSARY: *toString() in entities*)
- **Relationships** stay unidirectional unless a real need appears.
  (→ GLOSSARY: *Unidirectional vs bidirectional relationships*)
- **Naming:** short, complete, uniform names with a shared stem plus a qualifier
  (e.g. `meterApartmentReading` / `otherApartmentReading`); never Excel shorthand
  like `m1` / `m0`.
- **Layers:** no pass-through services; a service appears only when there is real
  business logic. (→ GLOSSARY: *Service layer*)
- **Money division** always with an explicit scale and `RoundingMode`; split
  results must sum exactly to the bill amount.
  (→ DOMAIN: *Rounding rules*; GLOSSARY: *BigDecimal arithmetic and rounding*)
- **Calculators stay pure:** no repositories, no entities created; persistence
  happens in `BillService`. (→ GLOSSARY: *Pure function*)
- **New split rule** = a new `SplitCalculator` `@Component`, never a `switch` in
  `BillService`. (→ GLOSSARY: *Open/Closed Principle*, *Strategy pattern*)
- **Tests:** `BigDecimal` created from strings and compared with
  `isEqualByComparingTo`; unit tests mock repositories only. Flag new calculation
  logic that has no tests. (→ GLOSSARY §6: *Testing*)
- **Integration tests** extend `IntegrationTestBase`, end in `IT`, and build their
  own data in `@BeforeEach`; never `@Transactional` on a test class.
  (→ GLOSSARY: *Spring test context caching*, *No @Transactional on integration
  tests*)
- **Forms** bind to DTOs in the `dto` package, never to entities.
  (→ GLOSSARY: *DTO / form object*)
- **Post/Redirect/Get** after every successful POST.
  (→ GLOSSARY: *Post/Redirect/Get (PRG)*)
- **Pages that show related entities** use a `JOIN FETCH` query; flag `findAll()`
  followed by navigation through relations (N+1).
  (→ GLOSSARY: *N+1 problem and JOIN FETCH*)

## 4. Keeping docs in sync

After any change to entities or concepts, remind the owner to update the ✅/⏳
status in [DOMAIN.md](DOMAIN.md) and the relevant [GLOSSARY.md](GLOSSARY.md)
entries.

## 5. Current state

Scope: a portfolio project, presented through its public GitHub repo and run
locally with Docker Compose. No live demo, no deployment (decision of 14/12/2026).
(→ DOMAIN: *Scope*, *Rejected*)

Built: bills and split calculation, debts, payments and balances, categories, and
**Spring Security** (session login, ADMIN / RESIDENT roles, admin creates residents
with a one-time temporary password, resident page `/my`).
(→ DOMAIN: *Users and access*; GLOSSARY §7: *Security*)

Data-access hardening (done): `spring.jpa.open-in-view=false`; all to-one relations
`fetch = LAZY`; `/my` loaded by `ResidentAccountService` into the `ResidentAccount`
record; `findBalance` filters in the DB; user templates renamed to
`admin/users.html` / `admin/user-form.html`. (→ DOMAIN: *Locked principles* 12–16;
GLOSSARY: *Open Session in View*, *LazyInitializationException*)

Roadmap, in order:
1. ✅ **Integration tests** (done): `IntegrationTestBase` + `TestcontainersConfig`
   (PostgreSQL 17, `@ServiceConnection`, MockMvcTester, profile `test`),
   `SecurityIT`, `ResidentAccountIT`; seeders are `@Profile("!test")`;
   `KoinoxristaApplicationTests` removed. `spring.profiles.active=local` is still in
   `application.properties` — tests override it with `@ActiveProfiles("test")`; moving
   it out of the jar stays with step 7. (→ GLOSSARY §6: *Testing*)
2. ✅ **GitHub Actions CI** (done): `.github/workflows/ci.yml` runs `./mvnw -B verify`
   on every push and pull request to `master`; test reports uploaded on failure.
   (→ GLOSSARY: *CI / GitHub Actions*; RUNBOOK: *CI*)

   **Phase A (steps 1–2) complete — pending the phase gate.**

3. ✅ **Edit/delete bill and debts** (done):
   - 3a. ✅ **Delete bill** (done): `BillService.deleteBill`, one `@Transactional` —
     debts first (`@Modifying` bulk `DebtRepository.deleteByBillId`), then the bill;
     hard delete; `POST /admin/bills/{id}/delete`, missing bill → 404. Open question
     resolved: a debt is removed only together with its bill.
     (→ DOMAIN: *Deleting a bill*, *Rejected*; GLOSSARY: *@Modifying bulk delete*,
     *State changes only via POST*)
   - 3b. ✅ **Edit plain bill** (done): `BillService.updateBill`, one
     `@Transactional` — update amount/date/category, snapshot the rule again,
     `deleteByBillId`, then the same `recalculateDebts` path as registration; no
     `save()` (dirty checking). `GET /admin/bills/{id}/edit` + `POST /admin/bills/{id}`,
     shared `bill-form.html`, `BillForm.id` always from the path; a gas bill is
     redirected to the gas form (since 3c). The
     bill/category guard now checks both directions, before saving.
     (→ DOMAIN: *Bill editing*, *Bill registration and calculation*; GLOSSARY:
     *Dirty checking*, *Mockito strict stubs*)
   - ✅ **Gas split fix** (done): each floor has its own boiler meter (Μ1 =
     `meterApartmentReading`, Μ0 = `otherApartmentReading`, no total meter); Ω is
     split by ΔM1 / (ΔM1 + ΔM0) since the previous gas bill, the fixed part 50/50.
     Previous readings are snapshotted on the bill at registration
     (`BillService.applyPreviousReadings`: later date, same meter apartment, no
     lower readings), so the calculator stays pure. Form fields renamed to match.
     (→ DOMAIN: *GasBill*, *Split rules*, *Gas bill registration rules*)
   - 3c. ✅ **Edit the latest gas bill** (done): `BillService.updateGasBill`, one
     `@Transactional` — `GET /admin/gas-bills/{id}/edit` + `POST /admin/gas-bills/{id}`,
     shared `gas-bill-form.html`. Only the latest gas bill of a category may be
     edited or deleted (`requireLatest`), so no previous-readings snapshot can become
     stale. Edit re-runs `applyPreviousReadings` against the bill before it (snapshot
     reset to `null` if there is none), then `deleteByBillId` + `recalculateDebts`.
     An older gas bill on edit/delete → flash `errorMessage` on `/admin/bills`.
     (→ DOMAIN: *Latest-only rule for gas bills*, *Bill editing*, *Deleting a bill*)
4. ✅ **Excel export** (done): `GET /admin/bills/export` downloads an `.xlsx` with
   one row per debt and the apartment balances. Pure `BillWorkbookWriter` (unit
   test reads the bytes back), `BillExportService` in a read-only transaction, own
   `AdminBillExportController`; amounts as numbers, fixed column widths.
   (→ DOMAIN: *Excel export*; GLOSSARY: *File download: ResponseEntity<byte[]> and
   Content-Disposition*, *@ModelAttribute on a method*)

   **Phase B (steps 3–4) complete — phase gate passed on 14/12/2026.**

5. ✗ ~~**Tailwind + Alpine**, custom login page.~~ **Dropped on 14/12/2026:** no
   target job posting asks for them, and the default form login already works. The
   UI stays plain Thymeleaf. (→ DOMAIN: *Rejected*)
6. **Flyway** + `ddl-auto=validate`, explicit constraint names.
7. **Multi-stage Dockerfile + Docker Compose** (app + PostgreSQL) for local runs;
   profile chosen outside the jar (which profile: decided in phase Δ′).
8. **Public repo readiness:** English README (what the app does, how to run it
   locally with `docker compose up`, screenshots of the current UI, known
   limitations), `.env.example`, scan git history for secrets.
9. Add the project to CV/LinkedIn with a link to the repo.

   **Phase Δ′ (steps 6–9): its gate must include one question on the Spring
   Security config** (form login, CSRF in the form, logout and login error), since
   no later project uses it.

After phase Δ′ the project closes (self-review + interview review); no new
features.