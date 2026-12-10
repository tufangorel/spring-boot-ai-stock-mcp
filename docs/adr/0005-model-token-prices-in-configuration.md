# 5. Model Token Prices In Configuration, Not In Source Code

- Status: Accepted
- Date: 2026-12-10

## Context

`ModelCallCostLogger` writes one line per model call with the token counts and an estimated cost. The input and output prices per million tokens were a hardcoded map in that class. Providers change prices and new models appear, so each change meant editing Java, rebuilding, and releasing a new jar. The project's Centralize Configuration principle keeps settings that change independently of the code in `application.properties`.

## Decision

- The prices are properties keyed by model id, in the agent's `application.properties`. The brackets keep the dots in a model id:

  ```properties
  stocks.model-prices[gpt-6.1-sol].input-per-million=2
  stocks.model-prices[gpt-6.1-sol].output-per-million=10
  ```

- `ModelPriceProperties` binds the map. It is a separate record from `StockAgentProperties`, because only the logger uses prices.
- `ModelPrice` owns the cost calculation. `ModelPriceProperties.cost(modelId, input, output)` owns the lookup, so the logger makes one call and holds no prices.
- A model with no price, or with only the input or only the output price, is logged with its token counts and no `estimatedCostUsd`. The agent still starts and answers.

## Consequences

- Adding a model or changing a price is a property change, with no code change.
- A price can be overridden at startup with a program argument, a `-D` system property, or `SPRING_APPLICATION_JSON`. A plain environment variable cannot keep the dots in a model id.
- The prices are read once, when the chat model is wrapped at startup. A new price takes effect on restart. Changing prices without a restart, for example from a config server, would need the logger to read the current prices for each call.
- A mistake in a price setting can cost only the cost figure in a log line. It cannot fail a question.

## Alternatives Considered

- Refuse to start when a price is half set: it catches the mistake early, but a typo in a log-only setting would stop the whole agent.
- A new field on `StockAgentProperties`: every existing caller of that record would change for a value only the logger reads.
