# ContactNexus AI

Agentic AI service for [ContactNexus](https://github.com/sachin-gupta99/ContactNexus-Service). Spring Boot 4 + Java 21 + Spring AI, with chat on Groq, contact change events over RabbitMQ, and secrets read from AWS SSM Parameter Store.

> Status: authenticated chat endpoint with a plain Groq reply, plus Parameter Store, RabbitMQ and the pgvector store. Retrieval, tools and the CDC-to-embeddings pipeline come next.

## Stack

| | Version | Notes |
| --- | --- | --- |
| Spring Boot | 4.0.10 | |
| Spring AI | 2.0.3 | The 2.0 line for Boot 4.0 (what start.spring.io picks for 4.0.x) |
| AWS SDK for Java | 2.60.0 | `ssm` module only, through `ParameterStoreService` |

## Configuration

### Parameter Store

[`ParameterStoreService`](src/main/java/com/sachingupta/contactnexus/ai/service/ParameterStoreService.java) reads one parameter by exact name (`GetParameter`, decrypted). The config beans call it once at startup:

| SSM parameter (SecureString, `ap-south-1`) | Name set in | Read by | Example value |
| --- | --- | --- | --- |
| `/ContactNexus/ai/groq/apiKey` | `groq.api-key` | `ChatModelConfig` | `gsk_…` |
| `/ContactNexus/ai/rabbitmq/addresses` | `rabbitmq.uri` | `RabbitMQConfig` | `amqps://user:pass@host/vhost` |

`application.yml` holds the parameter **names**, never the values.

**Fail-fast.** A missing parameter stops startup with `SSM parameter not found: <name> (region <region>)`. Access denied or bad credentials also stop startup, with the AWS SDK error. Values are never logged.

**Region.** The SSM client has its own region setting (`SSM_REGION`, default `ap-south-1`) and ignores `AWS_REGION`. A shell or host set up for Bedrock in `us-east-1` still reads the right parameters.

Create the parameters (Git Bash needs `MSYS_NO_PATHCONV=1` so it doesn't rewrite `/ContactNexus/...` into a Windows path):

```bash
MSYS_NO_PATHCONV=1 aws ssm put-parameter --region ap-south-1 --type SecureString \
  --name /ContactNexus/ai/groq/apiKey --value "gsk_..."
MSYS_NO_PATHCONV=1 aws ssm put-parameter --region ap-south-1 --type SecureString \
  --name /ContactNexus/ai/rabbitmq/addresses --value "amqps://user:pass@host/vhost"
```

**IAM.** Give the service its own IAM user or role, never admin keys. It needs only `ssm:GetParameter`:

```json
{
  "Version": "2012-10-17",
  "Statement": [{
    "Effect": "Allow",
    "Action": "ssm:GetParameter",
    "Resource": "arn:aws:ssm:ap-south-1:<account-id>:parameter/ContactNexus/ai/*"
  }]
}
```

SecureStrings encrypted with the default `aws/ssm` key need nothing more. A customer-managed KMS key also needs `kms:Decrypt` on that key.

### Groq

[`ChatModelConfig`](src/main/java/com/sachingupta/contactnexus/ai/config/ChatModelConfig.java) builds Spring AI's `OpenAiChatModel`, pointed at Groq's OpenAI-compatible API ([docs](https://docs.spring.io/spring-ai/reference/2.0/api/chat/groq-chat.html)). Settings are under `groq.*`:

- `base-url: https://api.groq.com/openai/v1`. Spring AI 2.0 needs the `/v1`; 1.x did not.
- `chat-model`: `GROQ_CHAT_MODEL`, default `openai/gpt-oss-120b`. See [Groq models](https://console.groq.com/docs/models) and [deprecations](https://console.groq.com/docs/deprecations): `llama-3.3-70b-versatile`, the earlier default, was shut down on 2026-08-16.
- `temperature: 0.3`.

Every Spring AI model auto-config is off (`spring.ai.model.*=none`), so this is the only `ChatModel`.

### RabbitMQ

[`RabbitMQConfig`](src/main/java/com/sachingupta/contactnexus/ai/config/RabbitMQConfig.java) builds the connection from the URI in Parameter Store. An `amqps://` URI connects over TLS on port 5671 unless the URI gives a port, and the broker's certificate and hostname are verified against the JVM trust store. (The RabbitMQ client's own `setUri("amqps://…")` would accept any certificate.) Boot still auto-configures `RabbitTemplate` and the listener containers on top, and `spring.rabbitmq.listener.*` still applies.

Topology (names in `app.messaging.*`):

```
contactnexus.events (topic) --contact.#-----> ai.contact-changes
                            --interaction.#-->        | rejected after 3 tries
                                                      v
contactnexus.events.dlx (direct) ----------> ai.contact-changes.dlq
```

ContactNexus-Service owns `contactnexus.events`. Debezium publishes its outbox rows there, with the event type (`contact.updated`, `interaction.logged`, ...) as the routing key. This service declares the exchange too, with the same arguments, so it can start on an empty broker. The queue, DLQ and bindings belong to this service.

- Messages are JSON (`JacksonJsonMessageConverter`). Debezium sends no content-type; the converter treats that as JSON.
- Each message is a [`ContactEvent`](src/main/java/com/sachingupta/contactnexus/ai/events/ContactEvent.java) (`eventId`, `eventType`, `aggregateType`, `aggregateId`, `occurredAt`, `payload`).
- [`ContactEventListener`](src/main/java/com/sachingupta/contactnexus/ai/events/ContactEventListener.java) dead-letters an event without id or type straight away and hands the rest to a `ContactEventHandler`.
- The current handler only logs metadata, never the payload (it holds contact PII). Delivery is at-least-once, so the real handler must be idempotent on `eventId`.
- Listener: prefetch 10, then 3 attempts with backoff (2 s, 4 s, capped at 10 s). After that the message is dead-lettered (`default-requeue-rejected: false`), not requeued forever.

### Vector store (Postgres + pgvector)

The AI service has its own database, `contact-nexus-ai`, and its own role, `contact-nexus-ai`, in the same Neon project as ContactNexus-Service. It is filled only from RabbitMQ events, never by reading the Service's tables. The role was created in the Neon console, so it belongs to `neon_superuser`, which can technically read every database in the project. Real isolation would need a role created with plain SQL. [`DataSourceConfig`](src/main/java/com/sachingupta/contactnexus/ai/config/DataSourceConfig.java) builds two DataSources from Parameter Store: a Hikari pool on Neon's pooled endpoint for the app, and an unpooled one on the direct endpoint for Flyway (its advisory lock needs a real session).

| SSM parameter | Value |
| --- | --- |
| `/ContactNexus/ai/database/url` | `jdbc:postgresql://<endpoint>-pooler.<region>.aws.neon.tech/contact-nexus-ai?sslmode=require&channelBinding=require` |
| `/ContactNexus/ai/database/directUrl` | The same URL without `-pooler` |
| `/ContactNexus/ai/database/username` | `contact-nexus-ai` |
| `/ContactNexus/ai/database/password` | That role's password |

Keep `user` and `password` out of the URLs. Neon's console connection string embeds them, and the JDBC driver uses URL values over the username and password parameters.

[`V1__vector_store.sql`](src/main/resources/db/migration/V1__vector_store.sql) creates `document_chunk`. Each row is one retrievable chunk: `owner_id`, source (`contact` / `interaction` / `profile`, plus id), `content`, `metadata`, and a 1024-dimension `embedding` (Amazon Titan Text Embeddings V2). It has three indexes:

- HNSW on `embedding` (cosine) for semantic search.
- GIN on a generated `tsvector` for keyword search. Combining the two gives hybrid search.
- `(owner_id, source_type, source_id)` for per-user filtering and deletes.

Every query must filter on `owner_id` from the caller's JWT. `source_version_at` lets the event handler drop stale or redelivered events.

One-time setup on Neon, as `neondb_owner` while connected to `contact-nexus-ai`:

```sql
CREATE EXTENSION IF NOT EXISTS vector;
GRANT CONNECT, TEMPORARY ON DATABASE "contact-nexus-ai" TO "contact-nexus-ai";
GRANT USAGE, CREATE ON SCHEMA public TO "contact-nexus-ai";
```

Flyway then runs as `contact-nexus-ai`, so that role owns the tables it creates.

## Chat API

`POST /api/v1/chat` with `Authorization: Bearer <access token>` and body `{"message": "..."}` (1 to 4,000 characters after trimming). It returns `{"reply": "..."}`, a plain Groq answer for now; it isn't streamed.

**Auth.** The UI sends the same access token it uses for ContactNexus-Service. [`TokenVerificationFilter`](src/main/java/com/sachingupta/contactnexus/ai/auth/TokenVerificationFilter.java) guards every request except actuator and `/error` (deny by default, matched on the decoded path, so `/%61pi/...` or `/api;x=1/...` can't slip past) and asks ContactNexus-Service whether the token is valid (`GET /api/v1/auth/verify`). This service never holds the JWT secret. The verified user reaches controllers as a `VerifiedUser` parameter, which is the only trusted source of the user id.

Successful checks are cached for 60 seconds, keyed by the token's SHA-256, so a conversation costs one call to the Service per minute. Trade-off: a deleted account keeps working for up to 60 seconds. Failed checks aren't cached. The Service call runs outside the cache, so one slow check never blocks other users.

| Status | `error` | When |
| --- | --- | --- |
| 401 | `missing_token` | No `Bearer` token |
| 401 | `invalid_token` | The Service rejected the token (401, 403 or another 4xx) |
| 503 | `auth_unavailable` | The Service is unreachable, timed out, answered 5xx or 429, or returned no user. Retry; don't sign the user out |
| 400 | `invalid_request` | Blank, too long, missing or unparseable message |
| 503 | `model_unavailable` | The Groq call failed (rate limit, timeout, 5xx) or returned no answer. Retry |

Timeouts are 5 s to connect and 60 s to read, because on Render free the Service may be waking up.

## Run locally

With AWS credentials (`aws configure`) that can read the parameters above:

```bash
./mvnw spring-boot:run
```

To connect without consuming events (for example while the Render instance is the consumer), add `--spring.rabbitmq.listener.simple.auto-startup=false`. Then `GET /actuator/health` still checks the broker connection.

The service listens on `PORT` (default `8081`; ContactNexus-Service uses 8080). Health: `GET /actuator/health`.

## Environment variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` | – | Credentials for Parameter Store (not needed with an IAM role) |
| `SSM_REGION` | `ap-south-1` | Region the parameters live in |
| `GROQ_CHAT_MODEL` | `openai/gpt-oss-120b` | Groq model |
| `CONTACTNEXUS_SERVICE_URL` | `http://localhost:8080` | ContactNexus-Service, which validates access tokens |
| `PORT` | `8081` | HTTP port |

## Deploy (Render)

[`render.yaml`](render.yaml) defines `contactnexus-ai`, a free Docker web service. It is built from the [`Dockerfile`](Dockerfile), and its health check is `/actuator/health/liveness`.

Render holds only `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY`. They belong to a dedicated IAM user, `contactnexus-ai`, whose only permission is `ssm:GetParameter` on `/ContactNexus/ai/*`. Both parameters from [Parameter Store](#parameter-store) must exist before the first deploy, or startup fails.

Free instances sleep after 15 minutes without HTTP traffic. That is safe: `ai.contact-changes` is durable, so events wait in RabbitMQ until the instance next wakes.

## Tests

```bash
./mvnw test
```

- `ContactnexusAiApplicationTests` boots the full context with a stubbed `ParameterStoreService` (no AWS, no broker). It checks the queue bindings and that the Groq chat model and the RabbitMQ connection are built from Parameter Store values.
- `ParameterStoreServiceTest` checks against a mocked `SsmClient` that values are decrypted and that a missing parameter fails with its name and region.
- `RabbitMQConfigTest` checks that `amqps://` gets TLS and port 5671 (or the URI's port), and that `amqp://` stays plain.
- `ContactNexusServiceClientTest` maps the Service's answers (200, 4xx, 429, 5xx, a 200 without a user) to a user, an invalid token or "unavailable", and checks that no error message contains the token.
- `TokenVerifierTest` checks the 60-second cache (hit, separate tokens, failures not cached) and that a slow check doesn't block another.
- `TokenVerificationFilterTest` covers missing, malformed, invalid and unverifiable tokens, the happy path, actuator passing through, and encoded or unusual paths still needing a token.
- `ChatControllerTest` (MockMvc, real filter, mocked model and verifier) covers a reply, 401 without a token, 400 for invalid bodies, and 503 when the model fails or returns nothing.
- `ContactEventListenerTest` converts a Debezium-shaped message (no content-type) into a `ContactEvent` and checks that incomplete events are dead-lettered.

## License

MIT. See [LICENSE](LICENSE).
