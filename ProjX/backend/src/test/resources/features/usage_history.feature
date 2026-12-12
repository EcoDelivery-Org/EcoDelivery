@REQ_ECO-46 @ECO-46 @US12
Feature: Usage history and fee reporting
  As a courier
  I want to inspect past trip logs and itemized usage fees
  So that I can verify shift activity, duration breakdown, and financial debits

  Background:
    Given a courier with a completed trip on bicycle "ECO-0100" from hub 1 to hub 2, from 07:30 to 10:00

  Scenario: A completed trip shows its times, hubs, vehicle and itemized charges
    Given the trip was charged:
      | type    | amount |
      | DEPOSIT | 10.00  |
      | REFUND  | 10.00  |
      | USAGE   | 2.00   |
    When the courier opens his history
    Then he sees 1 trip on bicycle "ECO-0100" from hub 1 to hub 2 lasting 2:30
    And the trip shows a usage fee of 2.00, no penalty and a total of 2.00
    And expanding the trip shows the charges DEPOSIT, REFUND, USAGE

  Scenario: A trip in the free first hour shows a usage fee of 0.00
    Given the trip was charged:
      | type    | amount |
      | DEPOSIT | 10.00  |
      | REFUND  | 10.00  |
    When the courier opens his history
    Then the trip shows a usage fee of 0.00, no penalty and a total of 0.00

  Scenario: The session in use is shown apart from the trips
    Given the courier is now using another bicycle
    When the courier opens his history
    Then he sees 1 trip and his session in use apart

  Scenario Outline: A courier who owes 10 € or more must pay before using a bicycle again
    Given the courier owes <owed> €
    When the courier opens his history
    Then the owed amount is <owed> and the limit is <limit>
    And he <can> start a new session

    Examples:
      | owed  | limit       | can    |
      | 9.99  | not reached | can    |
      | 10.00 | reached     | cannot |
