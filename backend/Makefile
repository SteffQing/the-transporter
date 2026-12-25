.PHONY: run test test-db build tidy db kuda-check

# Load .env if present
ifneq (,$(wildcard .env))
include .env
export
endif

run:
	go run ./cmd/api

# Try the Kuda keys in .env. Moves no money.
kuda-check:
	go run ./cmd/kuda-check

# Fast tests only; the database tests skip themselves.
test:
	go test ./...

# Everything, including the money and trip tests that need Postgres
# (run `make db` first). Each test creates and drops its own database.
test-db:
	TEST_DATABASE_URL=$${TEST_DATABASE_URL:-postgres://transporter:transporter@localhost:5432/transporter?sslmode=disable} go test ./...

# Static Linux binary for the VPS (no Go needed on the server)
build:
	CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -ldflags="-s -w" -o bin/api ./cmd/api

tidy:
	go mod tidy

# Start Postgres + PostGIS locally
db:
	docker compose -f ../deploy/docker-compose.dev.yml up -d
