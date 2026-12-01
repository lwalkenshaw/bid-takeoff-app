# Bid Takeoff App

Turns construction bid documents into a reviewed quantity takeoff and posts it to accounting.
This is the Angular and Spring Cloud version of
[bid-takeoff-assistant](https://github.com/lwalkenshaw/bid-takeoff-assistant), split into services
behind a gateway, with login through Keycloak.

Upload a bid PDF, review what the model extracted with every number marked at its source, ask the
document questions, approve, and watch the takeoff reach accounting. It runs with one command and
no API key.

![The review screen: the page on the left, the takeoff on the right, an invented item blocked](docs/review.png)

The model invented the last row here (a seeded mistake). Code could not find its quote on the page,
so it is blocked: it cannot be approved until a person corrects it or writes down why it is right.

| Ask the document | Posting to accounting |
|---|---|
| ![An answer with its quote marked on the page, and the passages retrieved](docs/ask.png) | ![An approved takeoff with its sync history: a 503, a retry, a webhook](docs/accounting.png) |

The screenshots are the built app in headless Chrome with canned API responses.

## Run it

Requirements: Docker. Nothing else.

```bash
docker compose up --build
```

Then open http://localhost:4200, log in as `estimator` / `estimator`, and upload the two PDFs in
`samples/`. One has a text layer; the other is a noisy scan that goes through OCR. Open a document
to review its takeoff. The first start downloads the embedding model (about 90 MB), so search by
meaning takes a minute to become available.

No API key is needed. Extraction and question answering replay recorded responses for the two sample
documents, and embeddings are computed inside the search service. To extract any other document or
ask any other question, put this in a `.env` file next to `docker-compose.yml`:

```bash
LLM_MODE=live            # or record, to save each new response as a fixture
ANTHROPIC_API_KEY=sk-ant-...
```

| Address | What it is |
|---|---|
| http://localhost:4200 | The Angular app |
| http://localhost:8080 | Gateway: the only way in to the services |
| http://localhost:8761 | Eureka dashboard: which services are registered |
| http://localhost:8081 | Keycloak admin console (`admin` / `admin`) |
| http://localhost:15672 | RabbitMQ management (`bta` / `bta-dev-password`) |
| http://localhost:8090/v1/estimates | What the mock accounting system has received |

Check the running stack end to end:

```bash
./scripts/smoke-test.sh
```

Every password in this repository is a local development default.

## How it fits together

```mermaid
flowchart LR
  B[Browser<br/>Angular app] -->|1. log in, PKCE| K[Keycloak]
  B -->|2. /api + bearer token| N[nginx<br/>serves the app]
  N --> G[Gateway<br/>checks the token]
  G -->|3. where is search-service?| E[Eureka registry]
  G --> I[ingestion-service]
  G --> X[extraction-service]
  G --> S[search-service]
  G --> Y[sync-service]
  I & X & S & Y -.register.-> E
  I & X & S & Y -.signing keys.-> K
  I & X & S & Y --- P[(Postgres + pgvector<br/>one schema per service)]
  I & X & S & Y --- R[[RabbitMQ]]
  Y -->|estimate + idempotency key| A[accounting-mock]
  A -.->|signed webhook| G
```

| Path | What it does |
|---|---|
| `services/discovery` | Eureka registry. Services register by name; nothing is addressed by host and port. |
| `services/gateway` | Spring Cloud Gateway. Rejects requests without a valid token, then routes `/api/<name>/**` to `lb://<name>-service`. |
| `services/ingestion-service` | Reads uploaded PDFs: text layer first, OCR for scans. |
| `services/extraction-service` | Proposes takeoff line items with Claude (Spring AI) and checks each against the page. |
| `services/search-service` | Hybrid search over passages (keyword plus pgvector) and answers grounded in them. |
| `services/sync-service` | Posts approved takeoffs to accounting, idempotently, and receives its webhooks. |
| `services/accounting-mock` | Stand-in for the accounting system, unreliable on purpose: random 503s, lost responses, rate limits, duplicate webhooks. Not any real vendor's API. |
| `libs/common` | Shared security: how a Keycloak token becomes an authenticated estimator. |
| `libs/messaging` | The outbox, the event names and payloads, and the record of events already handled. |
| `web` | Angular app (signals, zoneless, lazy-loaded review screen), built into an nginx image that also proxies `/api` to the gateway. |
| `infra` | Keycloak realm import and the database init script. |

## Design decisions worth talking about

- **The token is checked twice.** The gateway turns away anything without a valid token, and each
  service validates the token again and checks the role. A service does not trust a request just
  because it came from inside the network.
- **Two Keycloak addresses, on purpose.** The browser logs in through `localhost:8081`, so that is
  the issuer written into every token. Services fetch the signing keys over the compose network
  (`keycloak:8080`). Each service is configured with both, and validates the issuer claim.
- **A token must be meant for this API.** Besides signature, expiry and issuer, the gateway and
  every service require `bta-api` in the token's audience. A token Keycloak issued to some other
  application in the realm is refused, even with the right role.
- **Secrets have no defaults in the code.** Passwords, the accounting key and the webhook secret
  come from the environment. With one missing, a service refuses to start; it never falls back to
  a value written in this repository. The development values live in `docker-compose.yml` only.
- **No secret in the browser.** The Angular app is a public client using the authorization code
  flow with PKCE. Tokens are kept in memory, and the interceptor only attaches them to `/api/`.
- **No CORS.** nginx serves the app and proxies `/api` on the same origin.
- **One schema and one database login per service**, in one Postgres instance. A service has
  rights in its own schema and none in the others, so the boundary is enforced by the database.
  The smoke test logs in as one service and checks that it is denied another's tables.
- **Transactional outbox.** When a document's pages have been read, the `document.ingested` event is
  written to an outbox table in the same transaction that marks the document ready. A separate
  publisher relays outbox rows to RabbitMQ and retries until the broker accepts them. So an event
  exists if and only if the change happened, even if the broker is down or the service dies
  between the two. A row is marked sent only after the broker confirms the message. Delivery is
  at-least-once: each message carries the event id, and consumers ignore ids they have already
  handled. The publisher locks rows with `SKIP LOCKED`, so two
  instances of the service never send the same event at the same moment.
- **A message that cannot be handled is parked, not dropped.** A consumer retries a failing
  message a few times with a growing pause, since most failures are a database restarting. If it
  still fails, or cannot be read at all, the message goes to that queue's dead-letter queue, where
  it can be inspected and replayed. It never blocks the queue and never loops.
- **Background work survives a restart.** Reading a PDF and running an extraction happen in memory,
  so a restart would leave a document "ingesting" or a takeoff "extracting" forever. Each records
  when it started; a sweep takes over anything still running long past that, with a conditional
  update so two instances cannot both take it. Uploading a failed file again retries it. A second
  event about a document never re-extracts it, which would throw away a review in progress.
- **External tools cannot hang a request.** poppler and Tesseract run with a timeout that is
  enforced: their output is drained on another thread, and a tool that overruns is killed along
  with anything it started.
- **One id follows a request everywhere.** The gateway gives every request an `X-Request-Id` and
  returns it to the caller. Each service puts it on its log lines, keeps it when work moves to a
  background thread, stores it with the outbox event, and sends it as a message header; the
  consumer logs under it too. The sync job keeps it for attempts made minutes later and passes it
  to accounting. Searching the logs for one id shows an upload or an approval end to end. It is
  correlation, not full tracing: there are no spans or timings.
- **Events carry the page text.** Services that react to a new document need nothing more from
  ingestion: no call back, and no service-to-service credentials.
- **Uploads are identified by content.** The document id is derived from the file's hash, so
  uploading the same file twice returns the same document and does no new work. The file type is
  checked on its bytes, not its name.
- **OCR runs twice.** A scanned page is read as rendered and again after a median filter and
  threshold remove scanner speckle. The more confident reading is kept and both scores are stored.
  On the sample scan, cleaning lifts Tesseract's confidence from 66% to 75%.
- **The model proposes, code verifies.** Claude returns line items, each with the page and the exact
  text it read the item from. Nothing it says is trusted. Code checks that the quote is on that
  page, that the quantity is printed in the quote, and that the unit follows the quantity (so a
  gauge of 24 is never read as 24 LF). An item that fails is kept but blocked: it cannot be
  approved until a person corrects it or writes down why it is right. A malformed item is rejected
  on its own, without losing the rest.
- **Scans are accepted with a warning, never silently.** OCR often reads "8,200" as "8.200". The
  check accepts that on a scanned page only, and flags it for a person to confirm.
- **Model output is recorded and replayed.** A response is stored under the document's hash, the
  prompt version and the model name, so changing any of the three asks for a new recording. Tests
  and the default stack replay real responses: deterministic, free, and no key in CI. A second set
  of hand-written responses containing typical mistakes (an invented item, a guessed quantity)
  proves the checks catch them. Try it with `LLM_FIXTURES=classpath:fixtures/seeded`.
- **Hybrid retrieval, merged by rank.** Keyword search (BM25, in code) finds exact terms, item codes
  and OCR-damaged words: "foamed" still finds the scan's "toamed". Vector search (pgvector, HNSW,
  cosine) finds paraphrases: "guarantee" finds the warranty paragraph, which shares no word with it.
  A BM25 score and a cosine similarity are not comparable, so the two lists are merged by position
  with reciprocal rank fusion. Every hit reports where it stood in each list.
- **Filtered vector search keeps its recall.** An HNSW index applies a filter after it has picked
  its candidates, so searching one document among many can return too few passages. The query
  turns on pgvector's iterative scan, which keeps going until the limit is met.
- **Passages follow the document's structure.** Text is split at spec headings and schedule rows,
  not every N characters, so a rule or a row is retrieved whole and can be highlighted on its page.
- **Embeddings run in-process.** Spring AI's ONNX model (all-MiniLM-L6-v2, 384 dimensions) runs
  inside the search service: no key, no extra container, and CI exercises real vectors. The model is
  downloaded once, on first use, from an address pinned to a release tag, and refused unless it
  matches a pinned SHA-256. If it cannot load, documents are still indexed and search falls
  back to keywords and says why; a sweep gives them vectors once the model is back. `EMBEDDINGS_MODE=off` does the same on purpose.
- **Answers are checked, not trusted.** The model answers from the retrieved passages and must
  quote them. Code then checks that every quote is in a retrieved passage and every number in the
  answer is in a quote. Otherwise the answer comes back as unverified, with the reason. An
  unanswerable question returns "not in the documents" instead of a guess.
- **Retries live in the database, not in a loop.** An approved takeoff becomes a job row with a
  next-attempt time. A worker takes due jobs with `SKIP LOCKED`, makes one attempt, and records the
  outcome: done, failed for good (a 4xx is never retried), or due again after exponential backoff
  with jitter, or after `Retry-After` on a 429. A restart loses nothing, and an attempt that never
  reports back is retried when its lease runs out.
- **One idempotency key per takeoff.** Every attempt, automatic or manual, sends the same key and
  the same bytes. When accounting commits an estimate but the response is lost, the retry gets the
  first estimate back instead of creating a second. The smoke test checks that accounting ends up
  with exactly one.
- **Webhooks are signed, and trusted for nothing else.** Accounting confirms posting by webhook. It
  is the only route without a bearer token, at the gateway and at the service, so it is verified by
  an HMAC over the timestamp and the raw body, compared in constant time. A stale timestamp is
  refused, so a captured request cannot be replayed. Each event id is applied once; a repeat
  delivery is acknowledged and ignored. The webhook may arrive before the response it confirms,
  and the job handles either order.
- **Nothing is approved on trust.** In the review screen, selecting an item, a search hit or a
  citation turns the source pane to its page and marks the exact text. The mark tolerates the
  difference between a quote's single spaces and a schedule row's column spacing, and says so when
  the quote is not on the page at all.
- **The UI repeats no server rule it cannot see.** Approval of a blocked item is disabled until
  there is a correction or a note, as a convenience, but the server decides, and its reason is
  shown when it refuses. Every change answers with the whole takeoff, which replaces what is on
  screen.
- **Spring AI without its auto-configuration.** The chat client is built by hand, and only in live
  or record mode, so the service starts with no key.
- **A correction is checked like the model's output.** Editing an item runs the source checks
  again on the new values. Fixing a quantity so it matches the quote clears the block. Changing
  an unrelated field does not, and neither does a different wrong number. Approving an item that
  is still blocked takes a written reason, which is kept.
- **Two reviewers cannot overwrite each other.** Takeoffs and items carry a version. A change says
  which version it was decided on and gets a 409 if the row has moved on; the screen reloads and
  says why. Every item change also bumps the takeoff's version, so an edit racing the final
  approval cannot slip a changed item into what is sent to accounting.
- **Edits are an audit trail.** A correction keeps the model's value, who changed it and why.
  Approving a takeoff writes `takeoff.approved` to the outbox in the same transaction, and locks it.

## Evals

Three evals run on every build, against hand-checked expectations for the sample documents. Their
reports are kept in [`evals/`](evals) and published in each CI run's summary.

| Eval | What it measures | Result |
|---|---|---|
| [Extraction](evals/extraction.md) | Items against a golden takeoff. A wrong item that no check flags is a "silent error" and must not exist. | Recall 78%, precision 100%, 0 silent errors. The two misses are scan rows too damaged to read, which the model left out instead of guessing. |
| [Search](evals/search.md) | Is the right passage in the top 3? 14 keyword questions and 9 paraphrases that avoid the document's words. | Keyword questions: 100% with or without vectors. Paraphrases: 0% by keyword, 78% hybrid. |
| [Answers](evals/answers.md) | Right answer, with a verified quote from the right passage; or a refusal when the document has no answer. | 8 of 8, 0 wrong answers returned as answered. |

Extraction and answers are each run a second time on **seeded mistakes**: hand-written model output
with an invented item, a guessed quantity, a changed number, an invented quote. That run scores the
checks, not the model, and every mistake must be blocked. All are.

What the numbers do and do not show:

- The extraction responses are real Claude output, recorded. The answer responses are hand-written
  and say so; they prove retrieval and verification, not answer quality. Record real ones with
  `LLM_MODE=record` and an API key.
- Search runs the real embedding model against a real pgvector, so the hybrid figure is measured,
  not assumed. The model is small (all-MiniLM-L6-v2): it misses 2 of 9 paraphrases.
- Two documents is a demonstration of the method, not a benchmark.

The evals are tests (`ExtractionEvalTest`, `EvalTest` in search), so a change that costs recall or
lets a wrong item through fails the build. After a deliberate change, `mvn verify` then
`./scripts/update-eval-reports.sh` refreshes the committed reports.

## Tests

```bash
mvn verify                      # every Spring module
cd web && npm test              # Angular
./scripts/smoke-test.sh         # against a running stack
cd web && npm run e2e           # browser tests against a running stack, after the smoke test
```

CI runs all three on every push: it builds every image, starts the whole stack, logs in through
Keycloak, calls each service through the gateway, uploads both sample PDFs to check that one is
read from its text layer and the other by OCR, waits for extraction to turn each into a takeoff, then
searches both by keyword and by meaning and asks a question whose answer is verified against the page.
Last, it approves a takeoff and waits for the sync service to get it into the mock accounting system
exactly once, and checks that unsigned and forged webhooks are refused.

Then it drives the app in Chrome with nothing mocked: a real login at Keycloak, a review of the
scanned document from first click to "posted in accounting", and a question answered with its
quote marked on the page.

Service tests run against a real Postgres (with pgvector, for search) started by Testcontainers, so they need Docker. The PDF
reader tests use the real `poppler-utils` and `tesseract-ocr` binaries and skip where those are not
installed.

## Known limits

Things a reviewer should know are missing, on purpose or for lack of means:

- **The live calls to Claude have never run.** They compile and are unit-tested around, but CI has
  no API key, so extraction and answers are replayed from recordings. The answer recordings are
  hand-written.
- **Correlation ids, not tracing.** One id links the logs of a request across services and events,
  but there are no spans, timings or metrics dashboards. OpenTelemetry would be the next step.
- **Dead letters are parked, not handled.** Nothing alerts on a dead-letter queue or replays it;
  a person has to look.
- **Single instances.** One registry, one gateway, one broker, one database. The code is written
  for more than one instance of a service (row claims, leases, de-duplication), but the stack does
  not run or test that.
- **Keyword ranking is in memory.** Every passage in scope is scored per query. Fine for a bid
  package; a large corpus needs an inverted index in front.
- **A small embedding model.** all-MiniLM-L6-v2 finds 7 of 9 paraphrases in the eval, and its
  vector size is fixed in the schema; a better model means a migration and a re-index.
- **No tenancy.** Every estimator sees every document.
- **Development infrastructure.** Keycloak runs in dev mode over HTTP with default admin
  credentials, the command-line client allows password login for the smoke test, and every
  password is in `docker-compose.yml`. None of it is a production configuration.

## Roadmap

Everything planned is done.

- [x] Gateway, registry, four service shells, Keycloak login, Angular shell, full compose stack
- [x] Ingestion: upload, text layer, OCR for scans, `document.ingested` through a transactional outbox
- [x] Extraction: Claude through Spring AI, with quote, quantity and unit checks in code, and a review API
- [x] Search: passages, BM25, embeddings in pgvector, rank fusion, grounded answers
- [x] Sync: idempotent posting with retries, signed webhooks
- [x] Review UI: source pane, item editor, approvals, ask the document, sync status
- [x] Evals and recorded model fixtures, so CI needs no API key
