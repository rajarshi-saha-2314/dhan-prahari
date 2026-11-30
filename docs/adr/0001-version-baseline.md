# ADR 0001 - Version baseline

- **Status:** Accepted (2026-11-30)
- **Context:** Phase 0 requires every dependency to be compatible with one Spring Boot line.
  On 2026-11-30 start.spring.io listed two coherent sets: Boot 4.0-4.1 (Spring Cloud 2025.1.5,
  Spring AI 2.0.3) and Boot 4.2 (Spring Cloud 2026.0.0, Spring AI 2.1.0; Boot 4.2.0 had just shipped).

## Decision

| Area | Choice | Why |
|---|---|---|
| Spring Boot | 4.1.3 | Patch-mature; matches PaisaMitra; upgrading to 4.2 later is a small change |
| Spring Cloud | 2025.1.5 | Officially compatible range is Boot >=4.0.0 and <4.2.0-M1 |
| Spring AI | 2.0.3 | Same compatibility range as above |
| Aerospike client | `aerospike-client-jdk21` 10.5.0 (plain client) | Full control of `operate()`, CDT map ops and generation checks; no dependency on Spring Data Aerospike's Boot support |
| Kafka clients / Streams | 4.2.2 (managed by Boot) | No version override |
| Testcontainers | 2.0.5 (managed by Boot) | Same image tags as compose |
| JaCoCo | 0.8.16 | Coverage from day one |
| Maven | 3.9.16 via Maven Wrapper 3.3.4 (SHA-256 pinned) | Stable 3.9 line |
| Python (risk-model) | uv + Python 3.13 | Reproducible lockfile; mature wheels for LightGBM/SHAP/onnxmltools |

### Infrastructure images (also used by Testcontainers)

| Service | Image |
|---|---|
| Kafka (KRaft) | `apache/kafka:4.2.2` (exactly matches the client) |
| Aerospike CE | `aerospike/aerospike-server:8.1.2.6` |
| Cassandra | `cassandra:5.0.9` |
| Redis | `redis:8.10.3-alpine` |
| Postgres | `postgres:18.7-alpine` |

## Consequences
- Moving to Boot 4.2 means moving Spring Cloud **and** Spring AI together (2026.0.x / 2.1.x).
- Kafka broker and client versions are identical, so there is no version skew to reason about.
