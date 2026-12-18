Feature: Trace headers

  Scenario: a successful ask carries trace headers
    Given the MCP server returns the quotes sample for getQuote
    And the model calls getQuote with "{\"symbols\":[\"ASELS\"]}"
    And the model answers with the sample answer
    When user "trace-ok" asks "ASELS fiyatı nedir?"
    Then the response status is 200
    And the response carries trace headers

  Scenario: a rejected ask carries trace headers
    When user "trace-bad" asks "ASELS?"
    Then the response status is 400
    And the response carries trace headers

  Scenario: a rate limited ask carries trace headers
    When user "trace-limited" asks "Bugün hava nasıl?" 11 times
    Then the response status is 429
    And the response carries trace headers

  Scenario: caller sent trace headers are not echoed
    Given the request also sends header "X-Trace-Id" with "client-trace"
    And the request also sends header "X-Span-Id" with "client-span"
    When user "echo-user" asks "Bugün hava nasıl?"
    Then the response status is 200
    And the response carries trace headers
    And the response header "X-Trace-Id" is not "client-trace"
    And the response header "X-Span-Id" is not "client-span"
