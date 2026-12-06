# Chat requests authenticated through ContactNexus-Service

Date: 2026-12-06. Repos: ContactNexus-Service, ContactNexus-AI.

## Intent

The UI will send each chat prompt to ContactNexus-AI together with the user's
access token. The AI service must answer only users with a valid token, and only
with that user's data. ContactNexus-Service stays the only holder of the JWT
secret: the AI service asks it whether a token is valid instead of verifying the
token itself.

## Goals

- ContactNexus-Service gets a small endpoint that says whether an access token is
  valid and who it belongs to.
- ContactNexus-AI rejects every `/api/**` request without a valid token, and gives
  controllers the verified user id (the id later used to filter `document_chunk`).
- A first chat endpoint to protect, so the flow can be tried end to end.

## Non-goals

- The UI chat panel (next step, its own design).
- RAG, tools, streaming, semantic cache, conversation history.
- Early token revocation (the Service has none today; a token is valid until it
  expires).

## Anti-goals

- The AI service trusting a user id sent by the UI or produced by the model.
- Tokens in logs, or used as a cache key in plain text.
- A cold-start timeout of the Service logging the user out of the UI.

## Approaches

- **A. Plain verify endpoint + short cache in the AI service.** Chosen. Smallest,
  no new secret, the Service keeps the JWT secret.
- B. RFC 7662 token introspection + Spring Security opaque-token resource server.
  Standard, but needs a client secret between the services and Spring Security on
  both sides; little gain with one consumer.
- (Not considered: verifying the JWT in the AI service with a copy of the secret.
  Rejected by the decision that the Service owns token validity.)

## Design

### ContactNexus-Service

- `GET /api/v1/auth/verify`, behind the existing `JwtAuthFilter`.
  - Valid token: `200 {"userId": 42, "email": "...", "name": "..."}`. Looks the
    user up, so a deleted account fails.
  - Missing, invalid or expired token: `401`, from the existing filter.
- No new secret: anyone with a token can already call `/api/v1/auth/me`, which
  returns more.

### ContactNexus-AI

- `contactnexus.service.base-url` (env `CONTACTNEXUS_SERVICE_URL`, default
  `http://localhost:8080`; Render: `https://contactnexus-service.onrender.com`).
  Not a secret, so not in SSM.
- `TokenVerificationFilter` on `/api/**` (actuator stays open):
  - No `Authorization: Bearer ...`: `401`.
  - Calls `GET {base-url}/api/v1/auth/verify` with the same header, via
    `RestClient`. Connect timeout 5 s, read timeout 60 s (the Service may be
    waking up on Render free).
  - Service `200`: the user goes into a request attribute; controllers take it as
    a `VerifiedUser` argument.
  - Service `401`: `401` to the UI (the UI then refreshes or signs out, as it does
    today).
  - Service unreachable, timeout or `5xx`: `503`, so the UI shows a retry instead
    of signing out.
- Cache (Caffeine, from the Boot BOM): only successful checks, keyed by SHA-256 of
  the token, 60 s after write, at most 10,000 entries. A chat therefore costs one
  call to the Service per minute, not one per message. Trade-off: a deleted account
  keeps working for up to 60 s.
- `POST /api/v1/chat`, body `{"message": "..."}` (1 to 4,000 chars): plain Groq
  reply through the existing `ChatModel`, with a short system prompt. Response
  `{"reply": "..."}`. Not streamed yet.
- Errors are JSON `{"error": "..."}`. Tokens are never logged.

### How the UI will reach it (next step, noted here for context)

A Vercel rewrite `/ai/(.*)` to the AI service and a matching Vite dev proxy keep
calls same-origin, like `/api` today. So no CORS setup in the AI service.

## Testing

- Service: `/auth/verify` returns the user for a valid token and `401` without one.
- AI: filter tests against a mocked Service (`MockRestServiceServer`): `401` with no
  header, `401` when the Service says 401, `503` when it fails, second call served
  from cache. Chat controller test with a mocked `ChatModel`.
- Manual: Service and AI run locally, a real token from login, chat answers; a bad
  token gets `401`.

## Left to the builder

Class and package names, the system prompt wording, exact JSON field names for
errors.
