Feature: User rate limit

  Scenario: the eleventh ask is rejected and a different user is not
    When user "limited" asks "Bugün hava nasıl?" 10 times
    Then the response status is 200
    And the model was not called
    When user "limited" asks "Bugün hava nasıl?"
    Then the response status is 429
    And the response reason is "Too many questions. Try again in a minute."
    When user "other" asks "Bugün hava nasıl?"
    Then the response status is 200
