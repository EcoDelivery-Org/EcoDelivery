@REQ_ECO-34 @US10
Feature: Vehicle usage start
  As a courier
  I want to start using a bicycle, with or without a reservation
  So that the hub releases it to me once the rules and the security deposit are satisfied

  Background:
    Given at 10:00 the bicycle "ECO-0100" is parked at "Aveiro Centro" with 80 % battery
    And the courier belongs to the company "Rapid Parcels"
    And a security deposit of 10.00 is configured

  @BR4
  Scenario Outline: A reservation can only be started around its planned start
    Given the courier has a reservation planned for 10:00
    When the courier starts the reservation at <time>
    Then the usage start is <outcome>

    Examples:
      | time  | outcome  |
      | 9:44  | rejected |
      | 9:45  | accepted |
      | 10:15 | accepted |
      | 10:16 | rejected |

  @BR8
  Scenario: Starting a reservation charges the deposit and releases the bicycle
    Given the courier has a reservation planned for 10:00
    When the courier starts the reservation at 10:05
    Then the usage start is accepted
    And a deposit of 10.00 was charged
    And the session is IN_USE since 10:05
    And the bicycle is unlocked and released by the hub

  @BR8
  Scenario: A refused deposit blocks the start
    Given the payment gateway refuses the deposit
    And the courier has a reservation planned for 10:00
    When the courier starts the reservation at 10:05
    Then the usage start is rejected
    And the reservation remains RESERVED
    And the hub does not release the bicycle

  @BR8
  Scenario: No deposit is charged when none is configured
    Given no security deposit is configured
    And the courier has a reservation planned for 10:00
    When the courier starts the reservation at 10:00
    Then the usage start is accepted
    And no deposit was charged

  @BR1
  Scenario Outline: A reservation cannot be started with a low battery
    Given the bicycle charge is <battery> %
    And the courier has a reservation planned for 10:00
    When the courier starts the reservation at 10:00
    Then the usage start is <outcome>

    Examples:
      | battery | outcome  |
      | 19      | rejected |
      | 20      | accepted |

  @BR7
  Scenario: A courier without a company cannot start
    Given the courier has a reservation planned for 10:00
    And the courier leaves the company
    When the courier starts the reservation at 10:00
    Then the usage start is rejected

  Scenario: Only the owner of a reservation can start it
    Given the courier has a reservation planned for 10:00
    When another courier tries to start that reservation at 10:00
    Then the usage start is rejected

  @US10-immediate
  Scenario: Immediate use without a reservation
    When the courier starts using the bicycle immediately at 10:00
    Then the usage start is accepted
    And a deposit of 10.00 was charged
    And the session is IN_USE since 10:00
    And the bicycle is unlocked and released by the hub

  @US10-immediate @BR3
  Scenario: Immediate use is refused when another reservation is about to begin
    Given another courier has reserved the bicycle for 11:00
    When the courier starts using the bicycle immediately at 10:00
    Then the usage start is rejected
    And the hub does not release the bicycle

  @US10-immediate @DEC4
  Scenario: Immediate use is refused to a courier already in use
    Given the courier already has an active session
    When the courier starts using the bicycle immediately at 10:00
    Then the usage start is rejected
