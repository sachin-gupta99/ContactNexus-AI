# Chat Token Verification Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** ContactNexus-AI answers `POST /api/v1/chat` only for users whose access token ContactNexus-Service confirms through a new `GET /api/v1/auth/verify`.

**Architecture:** The Service adds a thin verify endpoint behind its existing `JwtAuthFilter`. The AI service adds a servlet filter on `/api/**`. The filter forwards the Bearer token to that endpoint (via `RestClient`) and caches successful checks for 60 s, keyed by SHA-256 of the token. It then hands controllers a `VerifiedUser`. The first protected endpoint is a plain Groq chat.

**Tech Stack:** Spring Boot 4.0.x, Java 21, Maven. Service: Spring Security + jjwt, zonky embedded Postgres ITs. AI: Spring AI 2.0.3 `ChatModel`, `RestClient`, Caffeine (Boot-managed version), JUnit 5, Mockito, `MockRestServiceServer`, MockMvc.

**Spec:** `docs/superpowers/specs/2026-12-06-chat-token-verification-design.md` (this repo)

## Global Constraints

- Verify endpoint: `GET /api/v1/auth/verify` returns `200 {"userId": <long>, "email": "...", "name": "..."}`; missing, invalid, expired or deleted-account token returns `401`.
- AI config: `contactnexus.service.base-url` from env `CONTACTNEXUS_SERVICE_URL`, default `http://localhost:8080`; Render value `https://contactnexus-service.onrender.com`. Not in SSM.
- Timeouts: connect 5 s, read 60 s.
- Cache: successful checks only, key = SHA-256 hex of the token, expire 60 s after write, max 10,000 entries.
- AI responses: `401` (no or bad token), `503` (Service unreachable, timeout, `5xx`, `429`), errors as JSON `{"error": "<code>"}` with codes `missing_token`, `invalid_token`, `auth_unavailable`, `invalid_request`.
- Chat: `POST /api/v1/chat`, body `{"message": "..."}`, 1 to 4,000 characters after trimming; response `{"reply": "..."}`; not streamed.
- Actuator (`/actuator/**`) stays unauthenticated.
- Never log a token or put it in an exception message.
- Git: work on branch `feat/auth-verify` (Service) and `feat/chat-endpoint` (AI), each from `origin/main`. Commit and push only when Sachin asks. No `Co-Authored-By: Claude` lines, no "Generated with Claude Code" in PRs.

## Review Focus

- `Authorization` present but not `Bearer <token>` (other scheme, `Bearer` with blank token): `401 missing_token`, and the Service is never called. Test in Task 3.
- Service answers `403` or another non-401 `4xx`: treat as `401 invalid_token`. A `429` is temporary, so `503`. Test in Task 2.
- Service answers `200` with a body missing `userId`: do not authenticate; `503 auth_unavailable`. Test in Task 2.
- A failed check (Service down) must not be cached: the next request calls the Service again. Test in Task 2.
- An exception message from a failed check must not contain the token. Test in Task 2.

---

### Task 1: Service `GET /api/v1/auth/verify`

Repo: ContactNexus-Service, branch `feat/auth-verify` from `origin/main`.

**Files:**
- Create: `src/main/java/com/sachingupta/contactnexus/user/dto/VerifiedUserResponse.java`
- Modify: `src/main/java/com/sachingupta/contactnexus/user/AuthController.java` (next to `me()` at line 108)
- Test: `src/test/java/com/sachingupta/contactnexus/user/AuthVerifyIT.java`

**Interfaces:**
- Produces: `GET /api/v1/auth/verify`, JSON `{"userId", "email", "name"}`. Task 2 parses exactly these three fields.

- [ ] **Step 1: Write the failing tests** in `AuthVerifyIT extends IntegrationTest`

```java
@Test
void validTokenReturnsTheUser() throws Exception {
    TestUser u = newUser();
    mvc.perform(get("/api/v1/auth/verify").header("Authorization", u.bearer()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.userId").value(u.id()))
            .andExpect(jsonPath("$.email").value(u.email()))
            .andExpect(jsonPath("$.name").isNotEmpty())
            .andExpect(jsonPath("$.profile").doesNotExist());
}

@Test
void missingOrGarbageTokenIs401() throws Exception {
    mvc.perform(get("/api/v1/auth/verify")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/v1/auth/verify").header("Authorization", "Bearer not-a-jwt"))
            .andExpect(status().isUnauthorized());
}

@Test
void deletedAccountIs401() throws Exception {
    TestUser u = newUser();
    // delete the account the same way UserController's DELETE /api/v1/users/me does
    // (use the same request the existing delete-account test uses, if one exists)
    ...
    mvc.perform(get("/api/v1/auth/verify").header("Authorization", u.bearer()))
            .andExpect(status().isUnauthorized());
}
```

For `deletedAccountIs401`, the implementer fills in the delete call from `UserController.java:79` (`DELETE /api/v1/users/me`), with whatever body or confirmation it requires.

- [ ] **Step 2: Run to verify they fail**

Run: `./mvnw -q test -Dtest=AuthVerifyIT`
Expected: `validTokenReturnsTheUser` FAILS with 404. The 401 tests may already pass, because the path is unmapped and unauthenticated.

- [ ] **Step 3: Implement**
  - `public record VerifiedUserResponse(Long userId, String email, String name)` in the dto package.
  - In `AuthController`: `@GetMapping("/verify") public VerifiedUserResponse verify(@AuthenticationPrincipal AuthUser principal)`. Build it from `service.getById(principal.getId())` (`UserResponse.id/email/name`). The Javadoc says the endpoint exists for ContactNexus-AI to check tokens, and returns only identity, not the profile.

- [ ] **Step 4: Run the class, then the whole suite**

Run: `./mvnw -q test -Dtest=AuthVerifyIT`, then `./mvnw -q test`
Expected: all pass.

- [ ] **Step 5: Commit** (only when asked)

```bash
git add src/main/java/com/sachingupta/contactnexus/user src/test/java/com/sachingupta/contactnexus/user/AuthVerifyIT.java
git commit -m "Add GET /api/v1/auth/verify for ContactNexus-AI"
```

---

### Task 2: AI service client and cached `TokenVerifier`

Repo: ContactNexus-AI, branch `feat/chat-endpoint` from `origin/main` (includes the vector store PR once merged; otherwise branch from `feat/vector-store`).

**Files:**
- Modify: `pom.xml`: add `com.github.ben-manes.caffeine:caffeine` (no version; Boot-managed).
- Modify: `src/main/resources/application.yml`: add

```yaml
contactnexus:
  service:
    # ContactNexus-Service, which validates access tokens (GET /api/v1/auth/verify).
    base-url: ${CONTACTNEXUS_SERVICE_URL:http://localhost:8080}
    connect-timeout: 5s
    # Long on purpose: on Render free the Service may be waking up.
    read-timeout: 60s
```
- Create in `src/main/java/com/sachingupta/contactnexus/ai/auth/`: `VerifiedUser.java`, `ServiceClientProperties.java`, `ContactNexusServiceClient.java`, `InvalidTokenException.java`, `AuthUnavailableException.java`, `TokenVerifier.java`
- Test: `src/test/java/com/sachingupta/contactnexus/ai/auth/ContactNexusServiceClientTest.java`, `TokenVerifierTest.java`

**Interfaces:**
- Produces:
  - `public record VerifiedUser(long userId, String email, String name)`, with `public static final String ATTRIBUTE = "contactnexus.verifiedUser"`.
  - `@ConfigurationProperties("contactnexus.service") public record ServiceClientProperties(@NotBlank String baseUrl, @NotNull Duration connectTimeout, @NotNull Duration readTimeout)`, enabled with `@EnableConfigurationProperties` on the client.
  - `public class InvalidTokenException extends RuntimeException` and `public class AuthUnavailableException extends RuntimeException`. Both take a message and an optional cause, and the message never contains the token.
  - `@Component public class ContactNexusServiceClient`
    - `public ContactNexusServiceClient(RestClient.Builder builder, ServiceClientProperties props)`. It takes a `RestClient.Builder`, so tests can bind `MockRestServiceServer`. Production wiring passes `RestClient.builder()` with a `JdkClientHttpRequestFactory` (or `SimpleClientHttpRequestFactory`) set to the two timeouts.
    - `public VerifiedUser verify(String token)` calls `GET {baseUrl}/api/v1/auth/verify` with `Authorization: Bearer <token>`.
    - It maps 401/403 and other 4xx (except 429) to `InvalidTokenException`, and 429, 5xx, I/O errors, timeouts and a 200 body without `userId` to `AuthUnavailableException`.
  - `@Component public class TokenVerifier`
    - `public TokenVerifier(ContactNexusServiceClient client)`.
    - `public VerifiedUser verify(String token)` reads through a Caffeine `Cache<String, VerifiedUser>` (`expireAfterWrite(60s)`, `maximumSize(10_000)`), using `cache.get(sha256Hex(token), k -> client.verify(token))`. Exceptions propagate and nothing is cached for them.
    - Package-private `static String sha256Hex(String token)`.

- [ ] **Step 1: Write the failing client tests** (`MockRestServiceServer.bindTo(builder).build()`, base URL `http://service.test`)
  - `okResponseBecomesVerifiedUser`: the server expects `GET http://service.test/api/v1/auth/verify` with header `Authorization` = `Bearer tok-1` and responds 200 `{"userId":42,"email":"a@b.c","name":"Ann"}`. Assert `new VerifiedUser(42, "a@b.c", "Ann")`.
  - `unauthorizedAndForbiddenAreInvalidToken`: 401, then (in a second test or a parameterized one) 403. Assert `InvalidTokenException`.
  - `tooManyRequestsAndServerErrorsAreUnavailable`: 429 and 503. Assert `AuthUnavailableException`.
  - `okWithoutUserIdIsUnavailable`: 200 `{"email":"a@b.c"}`. Assert `AuthUnavailableException`.
  - `exceptionMessagesNeverContainTheToken`: with token `secret-token-xyz`, for a 401 and a 503, assert `ex.getMessage()` does not contain `secret-token-xyz` (and neither does the cause's message, if present).

- [ ] **Step 2: Write the failing verifier tests** (mock `ContactNexusServiceClient` with Mockito)
  - `secondCallWithSameTokenIsCached`: `verify("t")` twice. The client is called once, and both results are equal.
  - `differentTokensAreCheckedSeparately`: `verify("t1")` and `verify("t2")` give two client calls.
  - `failuresAreNotCached`: the first call throws `AuthUnavailableException`, the second returns a user. Assert two client calls, and the second `verify` returns the user.
  - `sha256HexIsStable`: `sha256Hex("abc")` equals `"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"`.

- [ ] **Step 3: Run to verify they fail**

Run: `./mvnw -q test -Dtest='ContactNexusServiceClientTest,TokenVerifierTest'`
Expected: compilation failure (classes don't exist).

- [ ] **Step 4: Implement the classes above.** Parse the 200 body into a private record with nullable `Long userId`, so a missing field is detectable. Wrap `ResourceAccessException` as `AuthUnavailableException("ContactNexus-Service unreachable", e)`.

- [ ] **Step 5: Run the tests, then the full suite**

Run: `./mvnw -q test`
Expected: all pass. `ContactnexusAiApplicationTests` still boots; the client bean only needs the default base URL.

- [ ] **Step 6: Commit** (only when asked)

```bash
git add pom.xml src/main/resources/application.yml src/main/java/com/sachingupta/contactnexus/ai/auth src/test/java/com/sachingupta/contactnexus/ai/auth
git commit -m "Verify access tokens through ContactNexus-Service, cached for 60 s"
```

---

### Task 3: `TokenVerificationFilter` and `VerifiedUser` controller argument

**Files:**
- Create in `src/main/java/com/sachingupta/contactnexus/ai/auth/`: `TokenVerificationFilter.java`, `VerifiedUserArgumentResolver.java`, `AuthWebConfig.java` (a `WebMvcConfigurer` that registers the resolver)
- Test: `src/test/java/com/sachingupta/contactnexus/ai/auth/TokenVerificationFilterTest.java`

**Interfaces:**
- Consumes: `TokenVerifier.verify(String)`, `VerifiedUser.ATTRIBUTE`, `InvalidTokenException`, `AuthUnavailableException` (Task 2).
- Produces:
  - `@Component public class TokenVerificationFilter extends OncePerRequestFilter`, with `shouldNotFilter` true unless the request URI starts with `/api/`.
  - On success it sets the request attribute `VerifiedUser.ATTRIBUTE` and continues the chain. On failure it writes the status, `Content-Type: application/json` and `{"error":"<code>"}`, and stops.
  - A controller method parameter of type `VerifiedUser` is resolved from that attribute. If it's absent, the resolver throws `IllegalStateException`, which only happens if the filter isn't applied (a programming error).

- [ ] **Step 1: Write the failing filter tests** (plain `MockHttpServletRequest` / `MockHttpServletResponse` / `MockFilterChain`, with a Mockito `TokenVerifier`)
  - `noHeaderIs401MissingToken`: URI `/api/v1/chat`, no header. Status 401, body `{"error":"missing_token"}`, chain not invoked, verifier never called.
  - `nonBearerOrBlankBearerIs401MissingToken`: `Basic abc`, then `Bearer   `. Same assertions.
  - `invalidTokenIs401`: the verifier throws `InvalidTokenException`. Status 401, body `{"error":"invalid_token"}`, chain not invoked.
  - `serviceDownIs503`: the verifier throws `AuthUnavailableException`. Status 503, body `{"error":"auth_unavailable"}`.
  - `validTokenSetsAttributeAndContinues`: `Bearer good` returns `VerifiedUser(7, "x@y.z", "X")`. Chain invoked, attribute equals that user, and the verifier was called with `"good"` (the token without the `Bearer ` prefix).
  - `actuatorIsNotFiltered`: URI `/actuator/health`, no header. Chain invoked, verifier never called.

- [ ] **Step 2: Run to verify they fail**

Run: `./mvnw -q test -Dtest=TokenVerificationFilterTest`
Expected: compilation failure.

- [ ] **Step 3: Implement** the filter, the resolver (`supportsParameter`: the parameter type is `VerifiedUser`) and `AuthWebConfig#addArgumentResolvers`.

- [ ] **Step 4: Run the full suite**

Run: `./mvnw -q test`
Expected: all pass.

- [ ] **Step 5: Commit** (only when asked)

```bash
git add src/main/java/com/sachingupta/contactnexus/ai/auth src/test/java/com/sachingupta/contactnexus/ai/auth
git commit -m "Require a Service-verified token on /api/**"
```

---

### Task 4: `POST /api/v1/chat`, deploy config and docs

**Files:**
- Create in `src/main/java/com/sachingupta/contactnexus/ai/chat/`:
  - `ChatController.java`
  - `ChatMessageRequest.java`, `record ChatMessageRequest(@NotBlank @Size(max = 4000) String message)`
  - `ChatReply.java`, `record ChatReply(String reply)`. The name avoids clashing with Spring AI's `ChatResponse`.
  - `ChatErrorHandler.java`, a `@RestControllerAdvice` that maps `MethodArgumentNotValidException` and `HttpMessageNotReadableException` to `400 {"error":"invalid_request"}`.
- Modify: `render.yaml`: add env `CONTACTNEXUS_SERVICE_URL` = `https://contactnexus-service.onrender.com` (plain `value`, not `sync: false`).
- Modify: `README.md`: a "Chat API" section covering the endpoint, auth flow, error codes, cache trade-off (a deleted account works for up to 60 s) and `CONTACTNEXUS_SERVICE_URL`. Also add `CONTACTNEXUS_SERVICE_URL` to the env var table.
- Test: `src/test/java/com/sachingupta/contactnexus/ai/chat/ChatControllerTest.java`

**Interfaces:**
- Consumes: `VerifiedUser` as a controller parameter (Task 3); the existing `OpenAiChatModel chatModel` bean from `ChatModelConfig` (inject as `ChatModel`).
- Produces: `POST /api/v1/chat`, `{"message"}` to `{"reply"}`.

- [ ] **Step 1: Write the failing tests**: `@WebMvcTest(ChatController.class)`, with `@MockitoBean ChatModel` and `@MockitoBean TokenVerifier`. The filter `@Component` is picked up by the slice; if it isn't in the Boot 4 slice, add `@Import({TokenVerificationFilter.class, AuthWebConfig.class})`.
  - `repliesWithModelOutput`: the verifier returns `VerifiedUser(7, ...)` for `"good"`. `chatModel.call(any(Prompt.class))` returns `new ChatResponse(List.of(new Generation(new AssistantMessage("Hi Ann"))))`. POST `{"message":"hello"}` with `Authorization: Bearer good` gives 200 `{"reply":"Hi Ann"}`. Capture the `Prompt`: it holds a `SystemMessage` and the `UserMessage` `"hello"`.
  - `withoutTokenIs401AndModelNotCalled`: no header gives 401, and `verifyNoInteractions(chatModel)`.
  - `blankOrTooLongMessageIs400`: `{"message":"   "}` and a 4,001-character message, each with a valid token, give 400 `{"error":"invalid_request"}`, and the model isn't called.
  - `malformedJsonIs400`: body `not json` gives 400 `{"error":"invalid_request"}`.

- [ ] **Step 2: Run to verify they fail**

Run: `./mvnw -q test -Dtest=ChatControllerTest`
Expected: compilation failure.

- [ ] **Step 3: Implement `ChatController`**
  - `@PostMapping("/api/v1/chat") public ChatReply chat(@Valid @RequestBody ChatMessageRequest body, VerifiedUser user)`.
  - It calls `chatModel.call(new Prompt(List.of(new SystemMessage(SYSTEM_PROMPT), new UserMessage(body.message().strip()))))` and returns the first generation's text.
  - `SYSTEM_PROMPT`: a short constant saying it is the ContactNexus assistant, that it doesn't have access to the user's contacts yet, and that it should answer briefly. The `user` parameter is unused for now, but its presence documents that the endpoint is authenticated.

- [ ] **Step 4: Run the full suite**

Run: `./mvnw -q test`
Expected: all pass.

- [ ] **Step 5: Manual end-to-end check**
  1. Start the Service locally on 8080 with its usual local config. Sign in through the UI (`npm run dev`) or `POST /api/v1/auth/login`, and copy the `accessToken`.
  2. Start the AI service: `java -jar target/contactnexus-ai-0.0.1-SNAPSHOT.jar --server.port=8081 --spring.rabbitmq.listener.simple.auto-startup=false` (real SSM; Groq key from Parameter Store).
  3. `curl -s -X POST localhost:8081/api/v1/chat -H "Authorization: Bearer <token>" -H "Content-Type: application/json" -d '{"message":"hello"}'` returns `{"reply":"..."}`.
  4. The same call with `Bearer junk` returns 401 `{"error":"invalid_token"}`.
  5. With the Service stopped and a new token, it returns 503 `{"error":"auth_unavailable"}`.

- [ ] **Step 6: Commit** (only when asked)

```bash
git add src/main/java/com/sachingupta/contactnexus/ai/chat src/test/java/com/sachingupta/contactnexus/ai/chat render.yaml README.md
git commit -m "Add authenticated POST /api/v1/chat (plain Groq reply)"
```

After merge, set `CONTACTNEXUS_SERVICE_URL` on the existing Render service. It was created by hand, so `render.yaml` isn't applied to it.
