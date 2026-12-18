Feature: Answers from the stock tools

  Scenario: the README question returns the quote and both tool calls
    Given the MCP server returns the symbols sample for findSymbol
    And the MCP server returns the quotes sample for getQuote
    And the model calls findSymbol with "{\"query\":\"Aselsan\"}"
    And the model calls getQuote with "{\"symbols\":[\"ASELS\"]}"
    And the model answers with the sample answer
    When user "readme" asks "Aselsan hissesi şu an kaç TL?"
    Then the response status is 200
    And the response JSON matches
      | path                                   | value                                                                                                                    |
      | $.answer                               | ASELSAN (ASELS) 15:40 itibarıyla 330,75 TL, günlük değişim %0,53. Veri TradingView'den ve yaklaşık 15 dakika gecikmeli. |
      | $.quotes[0].symbol                     | ASELS                                                                                                                    |
      | $.quotes[0].price                      | 330.75                                                                                                                   |
      | $.toolCalls[0].tool                    | findSymbol                                                                                                               |
      | $.toolCalls[0].arguments.query         | Aselsan                                                                                                                  |
      | $.toolCalls[1].tool                    | getQuote                                                                                                                 |
      | $.toolCalls[1].arguments.symbols[0]    | ASELS                                                                                                                    |
      | $.warnings                             | []                                                                                                                       |

  Scenario: a question that already names the ticker calls getQuote only
    Given the MCP server returns the quotes sample for getQuote
    And the model calls getQuote with "{\"symbols\":[\"ASELS\"]}"
    And the model answers with the sample answer
    When user "quote-only" asks "ASELS fiyatı nedir?"
    Then the response status is 200
    And the JSON path "$.quotes[0].symbol" is "ASELS"
    And the JSON path "$.toolCalls[0].tool" is "getQuote"
    And the JSON path "$.toolCalls" has 1 entries
