# DhanPrahari — developer entry points.
#
# Cross-platform by design: recipes call only `docker compose`, the Maven wrapper, k6, uv and echo,
# so they run unchanged under cmd.exe (GNU make on Windows) and sh (Linux/macOS/CI).
# No bash-only syntax (no &&-chains with cd, no $(shell ...) pipelines, no quotes in echo).

ifeq ($(OS),Windows_NT)
  # Force cmd.exe even if an sh.exe happens to be on PATH. The explicit .\ prefix matters: cmd only
  # searches the current directory for a bare name when NoDefaultCurrentDirectoryInExePath is unset.
  SHELL := cmd.exe
  MVNW  := .\mvnw.cmd
else
  MVNW  := ./mvnw
endif

# Pass the repo-root .env to compose only if it exists; compose falls back to the defaults in the YAML.
ENV_FILE     := $(if $(wildcard .env),--env-file .env,)
COMPOSE      := docker compose $(ENV_FILE) -f infra/docker-compose.yml
COMPOSE_LITE := $(COMPOSE) -f infra/docker-compose.lite.yml
WAIT         := --wait --wait-timeout 300
# Label for the k6 summary file: make load-test RUN=baseline-1 -> load-tests/results/authorize-baseline-1.json
RUN          ?= latest

.DEFAULT_GOAL := help
.PHONY: help up up-lite up-all down clean ps stats build test bench-up bench-reset load-test train-model tunnel tunnel-down

help:
	@echo DhanPrahari targets:
	@echo   up           start FULL infra profile (benchmarks) and wait until healthy
	@echo   up-lite      start LITE infra profile (memory-capped dev) and wait until healthy
	@echo   up-all       package everything, start infra + ALL services in Docker (one command)
	@echo   down         stop infra, keep data volumes
	@echo   clean        stop infra, DELETE data volumes, mvn clean
	@echo   ps / stats   container status / one-shot memory+CPU usage
	@echo   build        compile and package all modules, skip tests
	@echo   test         full build with unit + integration tests and JaCoCo reports
	@echo   bench-up     package limit-engine, start ONLY Aerospike (full profile) + limit-engine in Docker
	@echo   bench-reset  truncate the Aerospike counter set so every benchmark run starts empty
	@echo   load-test    k6 against limit-engine directly, e.g. make load-test RUN=baseline-1
	@echo   train-model  train + export the ONNX risk model (Phase 6)
	@echo   tunnel       ngrok tunnel to api-gateway only (needs NGROK_AUTHTOKEN, NGROK_DOMAIN in .env); tunnel-down stops it

up:
	$(COMPOSE) up -d $(WAIT)

up-lite:
	$(COMPOSE_LITE) up -d $(WAIT)

# --profile apps/tunnel so application and tunnel containers are stopped too, not left running.
down:
	$(COMPOSE) --profile apps --profile tunnel down

clean:
	$(COMPOSE) --profile apps --profile tunnel down -v --remove-orphans
	$(MVNW) -B -q clean

ps:
	$(COMPOSE) ps -a

stats:
	docker stats --no-stream

build:
	$(MVNW) -B -DskipTests package

test:
	$(MVNW) -B verify

# Whole system in one command: package all services, then infra (lite) + every Spring service in Docker.
# Open http://localhost:8080 via the dashboard (cd dashboard && npm run dev -> http://localhost:5173).
up-all:
	$(MVNW) -B -q -DskipTests package
	$(COMPOSE_LITE) --profile apps up -d --build $(WAIT)

# Benchmark topology (docs/benchmarks.md): only Aerospike + limit-engine run, so nothing else competes
# for the Docker VM's CPUs. k6 runs on the host and calls limit-engine directly, never through ngrok.
bench-up:
	$(MVNW) -B -q -pl limit-engine -am -DskipTests package
	$(COMPOSE) --profile apps up -d --build $(WAIT) aerospike limit-engine

bench-reset:
	$(COMPOSE) exec -T aerospike asinfo -v "truncate:namespace=limits;set=acct_counters"

load-test:
	k6 run --summary-export load-tests/results/authorize-$(RUN).json load-tests/k6/authorize.js

# Trains LightGBM, exports ONNX into limit-engine/src/main/resources/ml and rewrites the parity fixtures.
# Tip: set UV_PROJECT_ENVIRONMENT to a folder outside OneDrive (see docs/ml-model-card.md).
train-model:
	cd risk-model && uv run python train.py

# Exposes ONLY api-gateway at https://$NGROK_DOMAIN (values from .env). Inspector: http://localhost:4040
tunnel:
	$(COMPOSE_LITE) --profile tunnel up -d ngrok

tunnel-down:
	$(COMPOSE_LITE) --profile tunnel stop ngrok
