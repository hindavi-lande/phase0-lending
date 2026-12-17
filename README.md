# phase0-lending

Borrower, loan-application and approved-loan slices: plain CRUD for borrowers and applications,
an application review lifecycle, and an immutable reducing-balance repayment schedule generated
at approval time.

## Stack

| | |
|---|---|
| Java | 21 (toolchain target) |
| Spring Boot | 3.5.6 |
| Persistence | Spring Data JPA + Hibernate |
| Database | H2 in-memory (`MODE=PostgreSQL`) |
| Build | Maven |

## Run

```bash
mvn spring-boot:run          # http://localhost:8084
mvn test                     # unit and integration tests
mvn clean package            # executable jar in target/
```

H2 console: <http://localhost:8084/h2-console> (JDBC URL `jdbc:h2:mem:lending`, user `sa`, empty password).

## Domain

```
Borrower 1 ──── * LoanApplication 1 ──── 0..1 Loan 1 ──── * Installment
```

**Borrower** - `id`, `firstName`, `lastName`, `email` (unique), `phone`,
`dateOfBirth` (past), `annualIncome` (non-negative, 2 dp), `status` (`ACTIVE` | `INACTIVE`).

**LoanApplication** - `id`, `borrowerId` (FK -> Borrower, required),
`requestedAmount` (> 0, 2 dp), `termMonths` (1-360), `purpose` (1-200 chars),
`status` (`SUBMITTED` | `UNDER_REVIEW` | `APPROVED` | `REJECTED` | `DISBURSED`),
`submittedAt`, plus decision metadata `reviewerId` (1-100 chars), `reviewedAt`,
`decidedAt`, `reason` (1-200 chars on rejection) and `note` (0-200 chars on approval).
Allowed transitions are `SUBMITTED -> UNDER_REVIEW` and
`UNDER_REVIEW -> APPROVED` or `UNDER_REVIEW -> REJECTED`. Any other transition returns 409.

**Loan** - created exactly once when an application is approved. It stores `id`,
`applicationId` (FK -> LoanApplication, unique, so one loan per application), `principal`,
`annualInterestRate` (0-36 inclusive), `termMonths`, `monthlyInstalment`, `totalPayable`,
`totalInterest`, `firstDueDate`, `maturityDate` and `status` (`PENDING_DISBURSEMENT`).
The loan and its schedule are immutable: there are no setters, no mutation methods and no
update or delete endpoints.

**Installment** - belongs to a `Loan`; `id`, `loanId`, `sequence`, `dueDate`,
`openingBalance`, `principal`, `interest`, `total`, `closingBalance`. A unique
`(loan_id, sequence)` constraint guarantees one row per sequence. There are no setters or
mutation methods.

The reducing-balance schedule is generated in memory at approval time with `DECIMAL128`
monthly-rate precision, money rounded HALF_UP to 2 decimals. A 0% rate gives principal divided
by term. Interest is opening balance times the monthly rate, non-final principal is the
instalment minus interest, the final row absorbs rounding and closes the balance to zero.
Due dates use the first due date plus whole months, preserving day-of-month and clamping
month ends (31 January to 28 or 29 February, then back to 31 March).

The FK is mapped as a lazy `@ManyToOne` on `LoanApplication`; the wire format exposes it
as a flat `borrowerId` so responses never leak the entity graph.

## API

Borrowers and loan applications expose the original CRUD operations.

| Method | Path | Success |
|---|---|---|
| `POST` | `/api/{borrowers,loan-applications}` | `201` + `Location` |
| `GET` | `/api/{borrowers,loan-applications}/{id}` | `200` |
| `GET` | `/api/{borrowers,loan-applications}` | `200` (unpaged list) |
| `PUT` | `/api/{borrowers,loan-applications}/{id}` | `200` (full replace) |
| `DELETE` | `/api/{borrowers,loan-applications}/{id}` | `204` |

`GET /api/loan-applications?borrowerId={id}` filters by borrower.

Lifecycle actions are separate POST endpoints so a normal PUT cannot bypass the transition rules:

| Method | Path | Success |
|---|---|---|
| `POST` | `/api/loan-applications/{id}/review` | `200`, body `{"reviewerId":"..."}` |
| `POST` | `/api/loan-applications/{id}/approve` | `201` + `Location: /api/loans/{loanId}` and the full `LoanResponse` |
| `POST` | `/api/loan-applications/{id}/reject` | `200`, body `{"reviewerId":"...","reason":"..."}` |

Approval requires `reviewerId` (1-100 chars), `annualInterestRate` 0-36 inclusive,
`firstDueDate` from today+1 through today+90 inclusive, and an optional `note` of at most
200 chars. Rejection requires `reviewerId` and a `reason` of 1-200 chars. Approval creates the
loan and its full schedule atomically. `PUT /api/loan-applications/{id}` preserves the current
status only; approved and rejected applications cannot be modified.

Loans are read-only:

| Method | Path | Success |
|---|---|---|
| `GET` | `/api/loans/{id}` | `200`, totals plus schedule ordered by `sequence` |

There are no PUT, PATCH or DELETE mappings for loans.

### Example

```bash
BORROWER=$(curl -s -X POST localhost:8084/api/borrowers \
  -H 'Content-Type: application/json' \
  -d '{"firstName":"Ada","lastName":"Lovelace","email":"ada@example.com","phone":"+44 20 7946 0958","dateOfBirth":"1990-01-01","annualIncome":120000.00,"status":"ACTIVE"}')

ID=$(echo "$BORROWER" | sed -n 's/.*"id":"\([^"]*\)".*/\1/p')

curl -s -X POST localhost:8084/api/loan-applications \
  -H 'Content-Type: application/json' \
  -d "{\"borrowerId\":\"$ID\",\"requestedAmount\":25000.00,\"termMonths\":24,\"purpose\":\"Home renovation\",\"status\":\"SUBMITTED\"}"
```

## Errors

Every handled failure returns the same body, so clients parse one shape:

```json
{
  "timestamp": "2026-11-25T09:15:00Z",
  "status": 400,
  "error": "Bad Request",
  "message": "Validation failed",
  "fieldErrors": { "email": "email must be a valid address" }
}
```

| Status | Cause |
|---|---|
| `400` | bean-validation failure (`fieldErrors` populated), or malformed JSON / unknown enum value |
| `404` | unknown id, including unknown application or loan ids |
| `405` | unsupported method, such as PUT or DELETE on `/api/loans/{id}` |
| `409` | duplicate borrower email, deleting a borrower with applications, invalid status transition, already-decided application, or modifying a decided application |

Conflict messages are stable:

- `Application status cannot change from {current} to {target}`
- `Application has already been decided` for a second or concurrent approval
- `Decided applications cannot be modified` for PUT on an approved or rejected application

## Layout

```
com.example.lending
├── LendingApplication.java
├── common/              ApiError, GlobalExceptionHandler, exceptions
├── borrower/            entity, enum, repository, service, controller, dto/
├── loanapplication/     entity, enum, repository, service, controller, dto/, validation/
└── loan/                Loan, Installment, repositories, LoanService, LoanController,
                         RepaymentScheduleCalculator, schedule records, dto/
```

Each slice is self-contained; `LoanApplicationService` resolves the FK through
`BorrowerService.findOrThrow`, which is the single place the `Borrower` 404 is raised.
`FirstDueDateWindow` in `loanapplication/validation` is a reusable due-date constraint.

## Tests

Unit and integration tests run against real H2 with `MockMvc`:

- `LendingApplicationTests` - context loads with all slices wired
- `BorrowerControllerIntegrationTest` - full CRUD, duplicate email, validation, delete guard
- `LoanApplicationControllerIntegrationTest` - full CRUD, borrower FK, filtering, validation
- `LoanApplicationDecisionIntegrationTest` - transitions, decision validation, persistence,
  update guards, concurrency, unknown ids
- `LoanApprovalAtomicityIntegrationTest` - schedule persistence failure rolls back atomically
- `LoanControllerIntegrationTest` - totals, ordered schedule, 0% rate, 404, read-only resource
- `RepaymentScheduleCalculatorTest` - example totals, zero rate, rounding, month ends, leap year
