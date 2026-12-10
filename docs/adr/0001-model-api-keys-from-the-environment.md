# 1. Model API Keys Come From The Environment, Never From The Repository

- Status: Accepted
- Date: 2026-11-06

## Context

The agent calls OpenAI or Anthropic with a paid API key. A key committed to the repository, or written into `application.properties` inside the jar, can leak through the Git history, a published jar, or a build log, and every copy must be found and rotated.

## Decision

`application.properties` only refers to the key: `spring.ai.openai.api-key=${OPENAI_API_KEY:}` and `spring.ai.anthropic.api-key=${ANTHROPIC_API_KEY:}`. The value is given when the agent starts, as an environment variable or a JVM argument. No key is written to a tracked file, a test, or the README; examples use placeholders such as `sk-...`.

## Consequences

- The jar and the repository hold no secret, and the same jar runs with any key.
- The agent starts without a key. Health and Swagger work, and a question returns HTTP 502 until a key is set. The local feature checks rely on this.
- Tests use the literal `test-key` and never call a real provider.
- A config server or Vault could supply the key later through the same `spring.ai.*.api-key` property, with no code change.

## Alternatives Considered

- A key in a git-ignored local properties file: one file away from being committed by mistake.
