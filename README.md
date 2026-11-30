# DhanPrahari

Real-time transaction limit and risk authorization platform for a payments bank: a synchronous,
millisecond `/authorize` decision path on Aerospike, with history, analytics, compensation and AI
features running asynchronously over Kafka.

> Work in progress. The full README (architecture, benchmarks, demo) arrives in Phase 10.

## Quick start (Phase 0)

Prerequisites: Java 21, Docker Desktop, GNU make.

```sh
cp .env.example .env     # optional: override local defaults
make up-lite             # Kafka (KRaft), Aerospike CE, Cassandra, Redis, Postgres - waits until healthy
make test                # build + tests + JaCoCo
make down
```

See [CLAUDE.md](CLAUDE.md) for the project brief and [docs/adr](docs/adr) for decisions.
