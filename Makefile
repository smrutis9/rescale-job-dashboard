.PHONY: build up seed reset-samples test stop clean

build:
	docker compose build backend frontend mcp-server

up:
	@set -eu; \
	if [ -z "$${MCP_TOKEN:-}" ]; then \
	  if [ ! -s .mcp-token ]; then \
	    umask 077; docker run --rm node:22-alpine node -p "require('crypto').randomBytes(32).toString('hex')" > .mcp-token; \
	  fi; \
	  read -r MCP_TOKEN < .mcp-token; export MCP_TOKEN; \
	fi; \
	docker compose up -d --build backend frontend mcp-server

PSQL = docker compose exec -T db psql -X -U jobs -v ON_ERROR_STOP=1

seed:
	@docker compose exec -T db sh -ec 'for i in $$(seq 1 60); do \
	    psql -U jobs -c "SELECT sample_key FROM jobs LIMIT 0" >/dev/null 2>&1 && exit 0; \
	    sleep 1; done; echo "Migration missing. Check make up and backend logs."; exit 1'
	$(PSQL) < scripts/seed.sql

reset-samples:
	$(PSQL) -c "DELETE FROM jobs WHERE sample_key IS NOT NULL"

test:
	set -e; \
	project=rescale-test-$$$$; \
	trap 'docker compose -p "$$project" --profile test down -v --rmi local' EXIT; \
	docker compose -p "$$project" --profile test run --build --rm test; \
	docker compose -p "$$project" --profile test run --build --rm mcp-test

stop:
	docker compose stop

clean:
	docker compose down --remove-orphans
