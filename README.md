# ContactNexus AI

Agentic AI service for [ContactNexus](https://github.com/sachin-gupta99/ContactNexus-Service). Spring Boot 4 + Java 21 + Spring AI, with chat on Groq, contact change events over RabbitMQ, and secrets from AWS SSM Parameter Store.

> Status: configuration only (Parameter Store, Groq, RabbitMQ). The agent, RAG and CDC pieces come next.

## Stack

| | Version | Why this version |
| --- | --- | --- |
| Spring Boot | 4.0.10 | Spring Cloud AWS 4.x targets Boot 4.0 / Spring Cloud 2025.1 |
| Spring AI | 2.0.3 | The 2.0 line for Boot 4.0 (what start.spring.io picks for 4.0.x) |
| Spring Cloud AWS | 4.2.2 | `spring.config.import=aws-parameterstore:` |

## Configuration

### Parameter Store

[`application.yml`](src/main/resources/application.yml) imports two paths. `?prefix=` turns each parameter into the property Spring already understands, so there is no custom secret-loading code ([docs](https://docs.awspring.io/spring-cloud-aws/docs/4.2.2/reference/html/index.html#spring-cloud-aws-parameter-store)):

| SSM parameter (SecureString, `ap-south-1`) | Becomes | Example value |
| --- | --- | --- |
| `/ContactNexus/ai/groq/api-key` | `spring.ai.openai.api-key` | `gsk_…` |
| `/ContactNexus/ai/rabbitmq/addresses` | `spring.rabbitmq.addresses` | `amqps://user:pass@host/vhost` |

Adding a parameter under either path adds a property, with no code change. For example, `/ContactNexus/ai/groq/chat.model` overrides the model.

**Fail-fast.** Spring Cloud AWS fails on errors (access denied, wrong region) but **not** on an empty or misspelled path; the app would start without a key. `ParameterStoreGuard` stops startup and names the missing parameters. Values that come from anywhere other than Parameter Store don't count.

**Region.** Parameter Store has its own region setting (`SSM_REGION`, default `ap-south-1`) and ignores `AWS_REGION`, so a shell or host set up for Bedrock in `us-east-1` still reads the right parameters.

Create the parameters (Git Bash needs `MSYS_NO_PATHCONV=1` so it doesn't rewrite `/ContactNexus/...` into a Windows path):

```bash
MSYS_NO_PATHCONV=1 aws ssm put-parameter --region ap-south-1 --type SecureString \
  --name /ContactNexus/ai/groq/api-key --value "gsk_..."
MSYS_NO_PATHCONV=1 aws ssm put-parameter --region ap-south-1 --type SecureString \
  --name /ContactNexus/ai/rabbitmq/addresses --value "amqps://user:pass@host/vhost"
```

**IAM.** Give the service its own IAM user or role, never admin keys. The import uses `GetParametersByPath`:

```json
{
  "Version": "2012-10-17",
  "Statement": [{
    "Effect": "Allow",
    "Action": "ssm:GetParametersByPath",
    "Resource": "arn:aws:ssm:ap-south-1:<account-id>:parameter/ContactNexus/ai/*"
  }]
}
```

SecureStrings encrypted with the default `aws/ssm` key need nothing more. A customer-managed KMS key also needs `kms:Decrypt` on that key.

### Groq

Spring AI's OpenAI client is pointed at Groq's OpenAI-compatible API ([docs](https://docs.spring.io/spring-ai/reference/2.0/api/chat/groq-chat.html)):

- `spring.ai.openai.base-url=https://api.groq.com/openai/v1`. Spring AI 2.0 needs the `/v1`; 1.x did not.
- Model: `GROQ_CHAT_MODEL`, default `llama-3.3-70b-versatile` (see [Groq models](https://console.groq.com/docs/models); `openai/gpt-oss-120b` is a strong alternative for tool calling).
- Embeddings, image, audio and moderation auto-config are off (`spring.ai.model.*=none`). Groq is used for chat only.

### RabbitMQ

Connection: `spring.rabbitmq.addresses` from Parameter Store. An `amqps://` URI turns TLS on.

Topology ([`RabbitMQConfig`](src/main/java/com/sachingupta/contactnexus/ai/config/RabbitMQConfig.java), names in `app.messaging.*`):

```
contactnexus.events (topic) --contact.#-----> ai.contact-changes
                            --interaction.#-->        | rejected after 3 tries
                                                      v
contactnexus.events.dlx (direct) ----------> ai.contact-changes.dlq
```

`contactnexus.events` is owned by ContactNexus-Service; Debezium publishes its outbox rows there with routing key = event type (`contact.updated`, `interaction.logged`, ...). It is declared here too, with the same arguments, so this service can start on an empty broker. The queue, DLQ and bindings belong to this service.

- JSON messages (`JacksonJsonMessageConverter`).
- Messages: [`ContactEvent`](src/main/java/com/sachingupta/contactnexus/ai/events/ContactEvent.java) (`eventId`, `eventType`, `aggregateType`, `aggregateId`, `occurredAt`, `payload`). Debezium sends no content-type; the converter treats that as JSON.
- [`ContactEventListener`](src/main/java/com/sachingupta/contactnexus/ai/events/ContactEventListener.java) dead-letters an event without id or type straight away and hands the rest to a `ContactEventHandler`. The current handler only logs metadata (never the payload, which holds contact PII). Delivery is at-least-once, so the real handler must be idempotent on `eventId`.
- Listener: prefetch 10, 3 attempts with backoff (2 s, 4 s, capped at 10 s), then dead-lettered (`default-requeue-rejected: false`) instead of requeued forever.

## Run locally

With AWS credentials for `ap-south-1` (`aws configure`) and the parameters above:

```bash
./mvnw spring-boot:run
```

Without AWS, turn Parameter Store off and pass the values directly:

```bash
SPRING_CLOUD_AWS_PARAMETERSTORE_ENABLED=false \
GROQ_API_KEY=gsk_... \
RABBITMQ_ADDRESSES=amqp://guest:guest@localhost:5672 \
./mvnw spring-boot:run
```

The service listens on `PORT` (default `8081`; ContactNexus-Service uses 8080). Health: `GET /actuator/health`.

## Environment variables

| Variable | Default | Purpose |
| --- | --- | --- |
| `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY` | – | Credentials for Parameter Store (not needed with an IAM role) |
| `SSM_REGION` | `ap-south-1` | Region the parameters live in |
| `SPRING_CLOUD_AWS_PARAMETERSTORE_ENABLED` | `true` | `false` for local runs without AWS |
| `GROQ_API_KEY` | – | Local fallback when Parameter Store is off |
| `GROQ_CHAT_MODEL` | `llama-3.3-70b-versatile` | Groq model |
| `RABBITMQ_ADDRESSES` | `amqp://guest:guest@localhost:5672` | Local fallback when Parameter Store is off |
| `PORT` | `8081` | HTTP port |

## Deploy (Render)

[`render.yaml`](render.yaml) defines a free Docker web service, `contactnexus-ai`. It is built from [`Dockerfile`](Dockerfile), and its health check is `/actuator/health/liveness`.

Render holds only `AWS_ACCESS_KEY_ID` / `AWS_SECRET_ACCESS_KEY`, and they belong to a dedicated IAM user, `contactnexus-ai`, whose only permission is `ssm:GetParametersByPath` on `/ContactNexus/ai/*`. Both parameters from [Parameter Store](#parameter-store) must exist before the first deploy, or `ParameterStoreGuard` stops startup.

Free instances sleep after 15 minutes without HTTP traffic. That is safe: `ai.contact-changes` is durable, so events wait in RabbitMQ and are consumed when the instance next wakes.

## Tests

```bash
./mvnw test
```

- `ParameterStoreGuardTest` runs the real Spring Cloud AWS property source with a mocked `SsmClient`. It checks that `?prefix=` maps parameters correctly, that a missing parameter stops startup (and its name appears in the error without leaking any value), and that fallback values don't satisfy the guard.
- `ContactnexusAiApplicationTests` boots the full context with Parameter Store off and checks the Groq and RabbitMQ settings and the queue bindings.
- `ContactEventListenerTest` converts a Debezium-shaped message (no content-type) into a `ContactEvent` and checks that incomplete events are dead-lettered.

## License

MIT. See [LICENSE](LICENSE).
