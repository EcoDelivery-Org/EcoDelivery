@REQ_ECO-33 @US09
Feature: Vehicle reservation and temporal hold
  As a courier
  I want to reserve an e-bike for a time window
  So that it is kept for me until I start using it

  A reservation locks the bicycle (RESERVED) for the configured hold window; if the courier does not
  start in time the hold expires and the bicycle becomes AVAILABLE again.

  Background:
    Given the platform time is 10:00
    And a registered courier of the company "Rapid Parcels"
    And the bicycle "ECO-0100" is parked at "Aveiro Centro" with 80 % battery in state AVAILABLE

  @AC-LOCK
  Scenario: A reservation locks the bicycle for the hold window
    When the courier reserves the bicycle with the default hold
    Then the reservation is confirmed
    And the reserved bicycle state is RESERVED
    And the hold lasts until 10:15

  @BR1
  Scenario Outline: A reservation requires the minimum battery level
    Given the bicycle has <battery> % battery
    When the courier reserves the bicycle with the default hold
    Then the reservation is <outcome>

    Examples:
      | battery | outcome   |
      | 19      | refused   |
      | 20      | confirmed |
      | 80      | confirmed |

  @BR2
  Scenario Outline: A bicycle that is out of service cannot be reserved
    Given the bicycle is in state <state>
    When the courier reserves the bicycle with the default hold
    Then the reservation is refused
    And the reserved bicycle state is <state>

    Examples:
      | state       |
      | MAINTENANCE |
      | RETIRED     |
      | IN_USE      |
      | RESERVED    |

  @BR2
  Scenario: A deactivated bicycle cannot be reserved
    Given the bicycle has been deactivated
    When the courier reserves the bicycle with the default hold
    Then the reservation is refused

  @PROP2
  Scenario: A bicycle that is not parked at a hub cannot be reserved
    Given the bicycle is not parked at any hub
    When the courier reserves the bicycle with the default hold
    Then the reservation is refused

  @BR7
  Scenario: A courier without a company cannot reserve
    Given the courier does not belong to any company
    When the courier reserves the bicycle with the default hold
    Then the reservation is refused
    And the reserved bicycle state is AVAILABLE

  @DEC4
  Scenario: A courier can only have one active reservation
    Given the courier already has an active reservation
    When the courier reserves the bicycle with the default hold
    Then the reservation is refused

  @BR3
  Scenario: A bicycle held by another courier cannot be reserved
    Given another courier holds the bicycle from 10:00 to 10:15
    When the courier reserves the bicycle with the default hold
    Then the reservation is refused
    And the reserved bicycle state is RESERVED

  @DEC5
  Scenario Outline: A reservation must start within the start window
    When the courier reserves the bicycle from <start> for 30 minutes
    Then the reservation is <outcome>
    And the reserved bicycle state is <state>

    Examples:
      | start | outcome   | state     |
      | 10:00 | confirmed | RESERVED  |
      | 10:15 | confirmed | RESERVED  |
      | 10:16 | refused   | AVAILABLE |
      | 14:00 | refused   | AVAILABLE |

  @DEC1
  Scenario Outline: A reservation cannot exceed the maximum duration
    When the courier reserves the bicycle from 10:00 for <minutes> minutes
    Then the reservation is <outcome>

    Examples:
      | minutes | outcome   |
      | 360     | confirmed |
      | 361     | refused   |

  @AC-EXPIRE
  Scenario: An unstarted hold expires and frees the bicycle
    Given the courier holds a reservation from 10:00 to 10:15
    When the holds are checked at 10:40
    Then the reservation is EXPIRED
    And the reserved bicycle state is AVAILABLE

  @AC-EXPIRE
  Scenario: A hold still inside its window is kept
    Given the courier holds a reservation from 10:00 to 10:15
    When the holds are checked at 10:05
    Then the reservation is RESERVED
    And the reserved bicycle state is RESERVED
