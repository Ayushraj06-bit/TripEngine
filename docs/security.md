# Security review

RideFlow against the OWASP Top 10 (2021), done in Phase 10 on 2026-10-22. For each category:
- what protects the system
- what this review found
- what was changed, and the test that keeps it changed

Findings fixed in earlier phases are listed where they belong, so the page shows the whole
picture. So are those of the audit on 2026-12-13, each marked *December 2026*.

| Category | Verdict | Changed in Phase 10 |
|---|---|---|
| A01 Broken access control | Sound | WebSocket handshake same-origin only |
| A02 Cryptographic failures | Sound, with deployment duties | None |
| A03 Injection | Sound | None |
| A04 Insecure design | Sound | `sim` profile refused alongside `prod` |
| A05 Security misconfiguration | Fixed | Actuator on an internal port; Swagger off in prod; live map CSP |
| A06 Vulnerable components | Fixed | Tomcat, Jackson, lz4-java, OpenTelemetry and snappy-java upgraded past known CVEs |
| A07 Authentication failures | Fixed | Login time no longer reveals which phone numbers are registered |
| A08 Integrity failures | Fixed | Maven wrapper checks the distribution's checksum |
| A09 Logging and monitoring | Sound, one accepted risk | Log-masking test; alerts |
| A10 SSRF | Not exposed | None |

## A01 Broken access control

**In place.**
- Every endpoint states its roles with `@PreAuthorize`. Who the caller is always comes from the
  JWT subject, never from the request (PROJECT_SPEC section 10).
- Another user's trip answers 404, so its existence is not revealed.
- `SecurityMatrixTest` checks every endpoint against every kind of caller: 122 combinations. It also fails when a route has no row, unless it is listed with the reason it needs none (open to anyone, off in production, or test-only).
- STOMP clients may send only to their role's `/app` destinations and subscribe only to their
  own `/user/queue/**`. The admin live-map topic is ADMIN-only (`StompSecurityIntegrationTest`).

**Found.** The WebSocket endpoint accepted handshakes from any origin (`*`). The token travels in
the CONNECT frame, not a cookie, so a hostile page could not act as a visitor. But it had no
reason to be allowed to try.

**Changed.** Same origin only, plus the patterns in `rideflow.web.allowed-origins` (empty by
default). Apps and the simulator send no `Origin` header and are unaffected.
`refusesAHandshakeFromAnotherSitesPage` covers it.

## A02 Cryptographic failures

**In place.**
- Access tokens are RS256 JWTs.
- Passwords use BCrypt.
- Refresh tokens are stored as hashes, rotated on use. A replayed token revokes its whole family.
- Gateway webhooks are HMAC-SHA256 signed, with a timestamp tolerance against replay.

**Deployment duties** (`docs/runbook.md`):
- **Keys:** set `RIDEFLOW_RSA_PRIVATE_KEY`/`PUBLIC_KEY` and `RIDEFLOW_GATEWAY_WEBHOOK_SECRET`. Without
  them each process makes its own and logs a warning, so a restart signs everyone out. Under `prod`
  it refuses to start instead, naming what is missing (`ProdSecretsGuard`, December 2026): two
  instances with keys of their own refuse each other's sign-ins, and every webhook.
- **TLS:** terminate it at the load balancer. The local nginx listens on plain HTTP. Spring
  Security adds HSTS only to requests that arrived over HTTPS. In the VM deployment Caddy
  terminates it, redirects plain HTTP, and sets HSTS on every answer (December 2026).

## A03 Injection

**In place.**
- SQL goes through JPA or `JdbcTemplate` with bound parameters. No query is built from input.
- Redis Lua scripts take user values as `ARGV`, never as script text.
- Jackson runs without polymorphic typing, so a payload cannot choose a class to instantiate.
- Logs are structured (ECS JSON), so a value cannot forge a log line.

**Found.** Nothing.

## A04 Insecure design

**In place.**
- **Rate limits:** per address on login and registration, per phone on login, and per rider on
  quotes.
- **Idempotency:** an `Idempotency-Key` on every write that books or moves money.
- **Trips:** partial unique indexes allow one active trip per rider and per driver.
- **OTP:** locks after three wrong codes.
- **Mock gateway:** off unless turned on.

**Found.** The `sim` profile lifts the auth rate limits and turns on the mock gateway, whose page
credits any wallet. Activated in production by mistake, it would remove brute-force protection
and hand out money.

**Changed.** With `prod` and `sim` both active, the application refuses to start
(`SimProfileGuard`, `SimProfileGuardTest`).

## A05 Security misconfiguration

**Found, and changed.**
- **Actuator:** metrics were protected only by the deny-all chain on the public port, so Prometheus
  could not scrape them at all. Actuator now runs on its own port, 8090, which no load balancer
  publishes. The public port offers only `/livez` and `/readyz` (`ManagementPortIntegrationTest`).
- **API docs:** Swagger UI and `/v3/api-docs` were on in every profile. They are off in `prod`.
- **Live map page:** it had no Content-Security-Policy. Its script moved to `live-map.js`, and the
  page forbids inline scripts. Scripts come only from this server and Leaflet's CDN, the latter
  pinned with subresource integrity. The page also cannot be framed. Without this, an injected
  script could read the admin's token from the page.

**Checked, and fine.**
- **Headers:** every answer carries `X-Content-Type-Options: nosniff`,
  `X-Frame-Options: DENY` and `Cache-Control: no-store`. Behind Caddy (`infra/deploy/Caddyfile`)
  also HSTS, `Referrer-Policy: strict-origin-when-cross-origin` (the live map's tiles need a
  Referer), a `Permissions-Policy` refusing camera, microphone, location and payment, and
  `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` wherever the backend set
  none, which leaves the live map's own. Added in December 2026, and checked with `caddy:2.10` in
  front of the demo: each header once, and the WebSocket still upgrades.
- **CORS:** there is no CORS configuration, so browsers keep other origins out
  (`SecurityHeadersTest`).
- **Errors:** an unexpected exception answers a generic 500; its message and stack stay in the
  log.

## A06 Vulnerable and outdated components

The resolved runtime dependencies of both applications, 239 packages, were checked against the
OSV database (osv.dev). `osv-scanner` on the poms could not resolve versions inherited from
Spring Boot's BOM and skipped every package, so the list came from `mvn dependency:list`.

| Package (Boot 4.1.1's version) | Known issues | Now |
|---|---|---|
| Tomcat 11.0.24 | 3 critical: CVE-2026-65905, -65182, -68525 (authentication bypass, access control) | 11.0.27, from Boot 4.1.3 |
| Jackson 3.1.5 (`tools.jackson`) | 5 high/moderate, mostly denial of service on crafted input | 3.1.8, from Boot 4.1.3 |
| Jackson 2.21.5 (`com.fasterxml`) | the same, in the 2.x line | 2.21.8, from Boot 4.1.3 |
| lz4-java 1.10.1 (Kafka client) | 6, one high: native library extraction to a shared temp directory | 1.15.0 |
| OpenTelemetry 1.62.0 | 1 moderate: quadratic CPU parsing a request's W3C `tracestate` header | 1.68.0 |
| snappy-java 1.1.10.7 (Kafka client) | 3, two high: heap overflow and unbounded allocation decompressing crafted input | 1.1.10.12 |

The last two were found in the December 2026 audit, which checked 322 packages, test scope
included. After the upgrades: none with a known vulnerability. Each version is the newest
fixed release at least two weeks old. Those Spring Boot or the Kafka client has not caught up
with are set in the root `pom.xml`; Tomcat's and Jackson's were dropped with Boot 4.1.3.
Dependabot checks weekly.

## A07 Identification and authentication failures

**In place.**
- **Lockout:** after 10 failed logins, saying when it lifts.
- **The browser's refresh token:** an `HttpOnly`, `SameSite=Strict` cookie scoped to the sign-in
  endpoints, so no script - injected or not - can read it (ADR 0017).
- **Rate limits:** per address and per phone.
- **Token lifetimes:** access tokens live 15 minutes. A WebSocket session closes when the token
  it was opened with expires.

**Found, and changed: which numbers are registered showed in the response time.** A login for
an unknown phone answered at once, while a known phone cost a BCrypt check, about 60 ms on the
load-test laptop. The error code was the same for both (`INVALID_CREDENTIALS`), but the timing
told an attacker which numbers have accounts. An unknown phone is now checked against a hash made
at startup by the same encoder, so both cost the same work
(`checksAPasswordEvenForANumberNobodyRegistered`).

**Accepted: registration still tells.** Signing up with a registered number answers
`PHONE_ALREADY_REGISTERED` (409), which states the same fact outright: a sign-up form has to say
the number is taken.
- **What limits it:** the per-address registration limit caps how fast numbers can be probed.
- **What closes it:** verifying the phone by OTP before answering, which is outside this
  project's scope.

**Found, and changed (December 2026): a long password answered 500.** Sign-up allows 72
characters, but BCrypt reads 72 bytes and Spring Security 7 refuses more, so a password of
symbols or accented letters, such as thirty `€`, failed with an internal error. Sign-up now
answers `PASSWORD_TOO_LONG` (400), and the web app says so under the password. A login with one
was already refused as a wrong password (`PasswordsLongerThan72Bytes`).

**Deferred: no CAPTCHA on sign-up.** The per-address limit, 3 sign-ups an hour, slows one
machine; many addresses can still create accounts in bulk. Cloudflare Turnstile on sign-up is the
plan once the web app is served publicly: it needs the owner's site keys.

**Found earlier.** In the Phase 9 review, the per-address limit trusted a client-written
`X-Forwarded-For`, so any client could claim a new address per request. Fixed then: the address
is the socket's, resolved by Tomcat from trusted proxies only.

## A08 Software and data integrity failures

**In place.**
- **Webhooks:** signed.
- **Ledger:** append-only, enforced by database triggers.
- **Leaflet:** loaded with subresource integrity.
- **CI:** builds and tests every push.

**Found.** The Maven wrapper downloaded Maven without checking it.

**Changed.** `distributionSha256Sum` is set, and was checked against the SHA-512 Apache publishes.

## A09 Security logging and monitoring failures

**In place.**
- **Logs:** structured, carrying trace ids.
- **Masking:** never a password, token, OTP or full phone number. `LogMaskingIntegrationTest`
  runs a whole trip at DEBUG, wrong password and wrong OTP included, and checks the output.
- **Alerts:** five Prometheus alerts, tested with `promtool`.
- **Admin actions:** every admin's write to the admin API, failed ones included, is a row of
  `admin_actions`: who, the method and path, the answer, the address and when. Database triggers
  refuse to change or remove one (V17, `AdminActionLogIntegrationTest`). Anyone else's try is
  refused with a 403 and not recorded: otherwise any rider could fill the table. Before December
  2026 there were only log lines, rotated away, and approving a driver did not name the admin.

**Accepted risk.** Spring logs at ERROR every STOMP frame a client is not allowed to send. A
misbehaving client can therefore add error lines. Hiding that logger would hide real failures
too. It stays, and an alert on error rate is the guard.

## A10 Server-side request forgery

The backend makes one outbound HTTP call: the mock gateway's webhook, to a configured URL. No
request can name a URL for the server to fetch.

## The web app

Added after this review: the stages of [`Frontend/`](../Frontend/), and the journeys that check it
nightly. What it keeps, and what it sends:

- **Tokens:** the access token lives in memory only, and the refresh token in the `HttpOnly`
  cookie above. A test checks that no token is ever written to `localStorage`,
  `sessionStorage` or a readable cookie.
- **What the browser keeps:** session storage only, ending with the tab. It holds the ride being
  planned: what the rider typed, the places they chose, how they pay, and the booking attempt's
  Idempotency-Key. Nothing goes to local storage.
- **What reaches third parties:** OpenStreetMap's tile servers see which part of the map is
  shown. Nominatim sees what a rider searches for, and the position of a pin whose address is
  looked up. The device's own position is never sent to either ([ADR 0020](adr/0020-places-and-location.md)).
  A driver's "Open in Maps" hands the next stop's coordinates to Apple or Google, when they tap
  it and not before ([ADR 0024](adr/0024-the-live-map.md)).
- **Place names:** a booking carries the names the rider chose for its stops, and the trip keeps
  them for its rider and driver to see later; a stand-in such as "Your location" is never sent
  ([ADR 0028](adr/0028-place-names-on-trips.md)).
- **The driver's position** goes to RideFlow's `/ws` only, and only while they are online.
- **Redirects:** the page to return to after signing in must be one of the app's own, in the
  user's own part of it; anything else is ignored.
- **The demo's test gateway:** the dev server, and the journeys' proxy, forward `/mock-gateway`
  to the backend, where it exists only while the `sim` profile turns it on (A05 above). Nothing
  forwards it in production, and a real gateway's page would be opened instead
  ([ADR 0025](adr/0025-the-wallet-in-the-web-app.md)).
- **The journeys** (`Frontend/e2e`) read the demo admin's sign-in from the demo's own secrets
  volume and pass it to the browser container's environment; it is never printed or written to
  their results.
- **Injection:** React escapes everything it renders. The only raw markup is the map markers', and
  it is built from constants, never from data.

**Deployment duty.** The web app has no Content-Security-Policy of its own yet. Whoever serves it
must add one that allows `connect-src` for the API, `/ws` and `https://nominatim.openstreetmap.org`,
and `img-src` for the OpenStreetMap tiles.
