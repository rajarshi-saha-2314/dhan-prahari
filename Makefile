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

.DEFAULT_GOAL := help
.PHONY: help up up-lite down clean ps stats build test load-test train-model tunnel

help:
	@echo DhanPrahari targets:
	@echo   up           start FULL infra profile (benchmarks) and wait until healthy
	@echo   up-lite      start LITE infra profile (memory-capped dev) and wait until healthy
	@echo   down         stop infra, keep data volumes
	@echo   clean        stop infra, DELETE data volumes, mvn clean
	@echo   ps / stats   container status / one-shot memory+CPU usage
	@echo   build        compile and package all modules, skip tests
	@echo   test         full build with unit + integration tests and JaCoCo reports
	@echo   load-test    k6 against limit-engine directly (Phase 2)
	@echo   train-model  train + export the ONNX risk model (Phase 6)
	@echo   tunnel       ngrok tunnel to api-gateway only (Phase 8)

up:
	$(COMPOSE) up -d $(WAIT)

up-lite:
	$(COMPOSE_LITE) up -d $(WAIT)

down:
	$(COMPOSE) down

clean:
	$(COMPOSE) down -v --remove-orphans
	$(MVNW) -B -q clean

ps:
	$(COMPOSE) ps -a

stats:
	docker stats --no-stream

build:
	$(MVNW) -B -DskipTests package

test:
	$(MVNW) -B verify

load-test:
	@echo load-test is implemented in Phase 2 (load-tests/k6/authorize.js).

train-model:
	@echo train-model is implemented in Phase 6 (risk-model, uv + Python 3.13).

tunnel:
	@echo tunnel is implemented in Phase 8 (ngrok, api-gateway:8080 only).
