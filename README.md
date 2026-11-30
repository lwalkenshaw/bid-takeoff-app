# Bid Takeoff App

Turns construction bid documents into a reviewed quantity takeoff and posts it to accounting.
This is the Angular and Spring Cloud version of
[bid-takeoff-assistant](https://github.com/lwalkenshaw/bid-takeoff-assistant), split into services
behind a gateway, with login through Keycloak.

**Status: the platform skeleton is in place; the features are being ported one service at a time.**
See [Roadmap](#roadmap) for what works today.

## Run it

Requirements: Docker. Nothing else.

```bash
docker compose up --build
```

Then open http://localhost:4200 and log in as `estimator` / `estimator`.

| Address | What it is |
|---|---|
| http://localhost:4200 | The Angular app |
| http://localhost:8080 | Gateway: the only way in to the services |
| http://localhost:8761 | Eureka dashboard: which services are registered |
| http://localhost:8081 | Keycloak admin console (`admin` / `admin`) |
| http://localhost:15672 | RabbitMQ management (`bta` / `bta-dev-password`) |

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
```

| Path | What it does |
|---|---|
| `services/discovery` | Eureka registry. Services register by name; nothing is addressed by host and port. |
| `services/gateway` | Spring Cloud Gateway. Rejects requests without a valid token, then routes `/api/<name>/**` to `lb://<name>-service`. |
| `services/ingestion-service` | Reads uploaded PDFs: text layer first, OCR for scans. |
| `services/extraction-service` | Proposes takeoff line items with Claude (Spring AI) and checks each against the page. |
| `services/search-service` | Hybrid search over passages (keyword plus pgvector) and answers grounded in them. |
| `services/sync-service` | Posts approved takeoffs to accounting, idempotently, and receives its webhooks. |
| `libs/common` | Shared security: how a Keycloak token becomes an authenticated estimator. |
| `web` | Angular app, built into an nginx image that also proxies `/api` to the gateway. |
| `infra` | Keycloak realm import and the database init script. |

## Design decisions worth talking about

- **The token is checked twice.** The gateway turns away anything without a valid token, and each
  service validates the token again and checks the role. A service does not trust a request just
  because it came from inside the network.
- **Two Keycloak addresses, on purpose.** The browser logs in through `localhost:8081`, so that is
  the issuer written into every token. Services fetch the signing keys over the compose network
  (`keycloak:8080`). Each service is configured with both, and validates the issuer claim.
- **No secret in the browser.** The Angular app is a public client using the authorization code
  flow with PKCE. Tokens are kept in memory, and the interceptor only attaches them to `/api/`.
- **No CORS.** nginx serves the app and proxies `/api` on the same origin.
- **One schema per service** in one Postgres instance: cheap to run locally, and each service
  still owns its tables.

## Tests

```bash
mvn verify                      # every Spring module
cd web && npm test              # Angular
./scripts/smoke-test.sh         # against a running stack
```

CI runs all three on every push: it builds every image, starts the whole stack and logs in through
Keycloak before calling each service through the gateway.

## Roadmap

- [x] Gateway, registry, four service shells, Keycloak login, Angular shell, full compose stack
- [ ] Ingestion: upload, text layer, OCR for scans
- [ ] Extraction: Claude through Spring AI, with quote, quantity and unit checks in code
- [ ] Search: passages, BM25, embeddings in pgvector, rank fusion, grounded answers
- [ ] Sync: idempotent posting with retries, signed webhooks
- [ ] Review UI: source pane, item editor, approvals
- [ ] Evals and recorded model fixtures, so CI needs no API key
