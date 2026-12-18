Feature: Upstream failures

  Scenario: a model failure is a bad gateway
    Given the MCP server returns the quotes sample for getQuote
    And the model call fails with "401 Unauthorized"
    When user "model-fail" asks "Aselsan hissesi şu an kaç TL?"
    Then the response status is 502
    And the response reason contains "The model call failed: 401 Unauthorized"

  Scenario: a server that provides none of the stock tools is a bad gateway
    Given the MCP server provides only a "listFiles" tool
    When user "missing-tools" asks "ASELS fiyatı nedir?"
    Then the response status is 502
    And the response reason is "The stock MCP server did not provide findSymbol, getQuote, or getHistory."
    And the model was not called
