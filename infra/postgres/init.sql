-- Runs once, as the superuser, when the database volume is first created.
--
-- One schema and one login per service. A service owns its own schema and has no rights in any
-- other, so "each service owns its tables" is enforced by the database, not just agreed on.
-- The passwords are local development defaults, like every password in this repository.
CREATE EXTENSION IF NOT EXISTS vector;

CREATE ROLE ingestion  LOGIN PASSWORD 'ingestion-dev-password';
CREATE ROLE extraction LOGIN PASSWORD 'extraction-dev-password';
CREATE ROLE search     LOGIN PASSWORD 'search-dev-password';
CREATE ROLE sync       LOGIN PASSWORD 'sync-dev-password';

CREATE SCHEMA ingestion  AUTHORIZATION ingestion;
CREATE SCHEMA extraction AUTHORIZATION extraction;
CREATE SCHEMA search     AUTHORIZATION search;
CREATE SCHEMA sync       AUTHORIZATION sync;

-- Nothing may be created in the shared public schema; it only holds the vector type.
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
