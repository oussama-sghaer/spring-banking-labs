Feature: Payment limits
  Limits protect the customer and the bank against fraud and mistakes.

  Rule: a SEPA Instant payment is capped at 15,000.00 EUR

    Scenario: an instant payment exactly at the cap is accepted
      Given a customer account with nothing sent today
      When they send 15000.00 EUR by INSTANT
      Then the payment is accepted
      And the fee is 0.50 EUR

    Scenario: an instant payment above the cap is rejected without a fee
      Given a customer account with nothing sent today
      When they send 15000.01 EUR by INSTANT
      Then the payment is rejected with reason "INSTANT_LIMIT"
      And the fee is 0.00 EUR

  Rule: a debtor account sends at most 50,000.00 EUR per day, counting only accepted payments

    Scenario: the payment that crosses the daily limit is rejected
      Given a customer account that already sent 45000.00 EUR today
      When they send 5000.01 EUR by SEPA
      Then the payment is rejected with reason "DAILY_LIMIT"

    Scenario: reaching the daily limit exactly is allowed
      Given a customer account that already sent 45000.00 EUR today
      When they send 5000.00 EUR by SEPA
      Then the payment is accepted

    Scenario: a rejected payment does not use the daily limit
      Given a customer account that already sent 45000.00 EUR today
      And they sent 20000.00 EUR by SEPA, which was rejected
      When they send 5000.00 EUR by SWIFT
      Then the payment is accepted
      And the fee is 5.00 EUR
