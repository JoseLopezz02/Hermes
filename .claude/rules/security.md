# Security rules

## Spring Security

- The starter is in the build, so every endpoint is locked until a `SecurityFilterChain` allows it. Configure security only with `SecurityFilterChain` beans.
- Every URL starts with `/api`. Merchant API (`/api/v1/**`): its own filter chain, stateless, CSRF disabled for this chain only, authenticated by an API key header.
- API keys are stored only as a hash. The full key is shown to the merchant once.
- Create the API key filter with `new` inside the security configuration. Don't make it a `@Component`: Spring Boot would also register it as a servlet filter, and it would run twice.
- The dashboard gets a separate filter chain later.
- Actuator: only `/actuator/health` is public.

## Outside Spring Security

- Webhooks sent to merchants are signed with HMAC-SHA256 over a timestamp and the body, in plain Java.
- Card data protection (tokenization, encryption) lives in the `vault` area.
- No secrets in the repository. Local values come from environment variables or `../../docker-compose-dev.yaml`, and those are development values only.
