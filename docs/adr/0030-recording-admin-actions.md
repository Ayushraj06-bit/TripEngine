# 30. Recording what admins do, in PostgreSQL, append-only

- **Status:** Accepted
- **Date:** 2026-12-13

## Context

Admins approve and reject drivers, refund payments, and set surge overrides and the kill switch.
Until the security audit of 2026-12-13, what they did was in application log lines only:
rotated away with the logs, without the admin's address, and for approving or rejecting a
driver, without the admin's name. A refund keeps who made it in the ledger; nothing else did.

Asked of such a record: who did it, to what, when, from where, and whether it worked. It must also
hold up against the people it records.

## Options

**A. A line in the application log per action.** Already half there. But logs are rotated, can
be filtered away, and are not a place to answer "what did this admin do last month".

**B. A column or two on each table an action changes.** Exact, but every new admin endpoint must
remember it, and a refused action changes nothing to record.

**C. One table, written for every admin write by one interceptor.** Nothing to remember per
endpoint, and failed actions are recorded with their answer.

## Decision

**Option C.** `AdminActionLog`, an MVC interceptor on `/api/v1/admin/**`, writes a row of
`admin_actions` (V17) for every write an admin makes, once it is answered: the admin's id, the
method and path (which name the target), the status, the client's address, and when.

- **Writes only.** Reads change nothing, and recording every refresh of the live map would bury
  the actions.
- **Admins only.** Anyone else is refused with a 403 by the role check. Recording those too would
  let any rider fill the table, and the disk, a request at a time.
- **No request bodies.** The tables an action changes keep its details, and a body could carry
  what a log must not hold.
- **After the answer, outside its transaction.** A failure to record cannot undo an action already
  taken. If it happens, the same facts go to the error log.
- **Append-only, in the database.** Triggers refuse every `UPDATE`, `DELETE` and `TRUNCATE`,
  whoever asks, as for the ledger (ADR 0012).
- **No foreign key to `users`.** The record outlives the account.

## Consequences

- Every admin endpoint added later is recorded with no further work.
- The address is the client's: Tomcat takes it from `X-Forwarded-For` only when the request came
  from a private address, Caddy's.
- The application's database role owns the table, so it could drop the triggers. Only a separate
  role for migrations, with the running application limited to rows, would close that. It is a
  change to how RideFlow is deployed, and is left for when it is wanted.
- The table grows by one row per admin action, without limit. At a handful of admins that is
  nothing; a retention rule can come when it is not.
- There is no screen for it yet: admins read it with SQL (the runbook says how).
