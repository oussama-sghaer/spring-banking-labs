Feature: Payment fees
  The customer sees the fee before the payment leaves. The bank charges by scheme:
  SEPA credit transfers are free, SEPA Instant costs 0.50 EUR, and SWIFT costs 0.1 % of the amount
  (rounded half up to the cent) with a minimum of 5.00 EUR and a maximum of 25.00 EUR.

  Background:
    Given a customer account with nothing sent today

  Scenario Outline: the fee depends on the scheme and the amount
    When they send <amount> EUR by <scheme>
    Then the payment is accepted
    And the fee is <fee> EUR

    Examples:
      | scheme  | amount   | fee   |
      | SEPA    | 250.00   | 0.00  |
      | INSTANT | 250.00   | 0.50  |
      | SWIFT   | 1000.00  | 5.00  |
      | SWIFT   | 12345.67 | 12.35 |
      | SWIFT   | 30000.00 | 25.00 |

  Scenario: a zero amount is refused before any rule runs
    When they send 0.00 EUR by SEPA
    Then the request is refused as invalid
