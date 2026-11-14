.PHONY: run test build tidy db

# Load .env if present
ifneq (,$(wildcard .env))
include .env
export
endif

run:
	go run ./cmd/api

test:
	go test ./...

# Static Linux binary for the VPS (no Go needed on the server)
build:
	CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -ldflags="-s -w" -o bin/api ./cmd/api

tidy:
	go mod tidy

# Start Postgres + PostGIS locally
db:
	docker compose -f ../deploy/docker-compose.dev.yml up -d
