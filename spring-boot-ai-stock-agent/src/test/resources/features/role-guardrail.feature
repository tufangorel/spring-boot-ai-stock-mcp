Feature: Role guardrail

  Scenario: a question with no stock cue is answered without the model
    When user "weather-user" asks "Bugün hava nasıl?"
    Then the response status is 200
    And the JSON path "$.answer" is "I can only answer questions about stocks listed on Borsa Istanbul."
    And the JSON path "$.quotes" is empty
    And the JSON path "$.histories" is empty
    And the JSON path "$.toolCalls" is empty
    And the JSON path "$.warnings" is empty
    And the model was not called

  Scenario: a stock question with no recorded tool call gets the same sentence
    Given the MCP server returns the quotes sample for getQuote
    And the model answers with the sample answer
    When user "no-tool-user" asks "ASELS fiyatı nedir?"
    Then the response status is 200
    And the JSON path "$.answer" is "I can only answer questions about stocks listed on Borsa Istanbul."
    And the JSON path "$.toolCalls" is empty
    And the JSON path "$.quotes" is empty
