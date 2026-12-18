@REQ_ECO-35 @ECO-35 @US11
Feature: Vehicle usage end and return
  As a courier
  I want to return a bicycle at an authorized hub and end my usage session
  So that the vehicle is registered as returned and my usage duration is recorded

  The session ends when the hub's dock reports the bike (DEC-10); nobody selects a hub.

  Background:
    Given a courier is using bicycle "ECO-0100" since 07:30
    And the hub "Aveiro Estação" has 10 docks

  @BR5
  Scenario Outline: A return is accepted only while the hub has a free dock
    Given the hub "Aveiro Estação" holds <parked> bicycles
    When the dock of "Aveiro Estação" reports the bicycle at 10:00 with 35 % battery
    Then the return is <outcome>

    Examples:
      | parked | outcome  |
      | 9      | accepted |
      | 10     | rejected |

  @BR5
  Scenario: An accepted return ends the session and locks the bicycle
    Given the hub "Aveiro Estação" holds 3 bicycles
    When the dock of "Aveiro Estação" reports the bicycle at 10:00 with 35 % battery
    Then the session is completed at "Aveiro Estação" after 2:30
    And the bicycle is AVAILABLE at "Aveiro Estação" with 35 % battery
    And the hub locks the bicycle

  @BR5
  Scenario: A rejected return changes nothing
    Given the hub "Aveiro Estação" holds 10 bicycles
    When the dock of "Aveiro Estação" reports the bicycle at 10:00 with 35 % battery
    Then the session is still in use
    And the bicycle is not locked

  Scenario: A bicycle without a session in use cannot be returned
    Given the bicycle's session has already ended
    When the dock of "Aveiro Estação" reports the bicycle at 10:00 with 35 % battery
    Then the return is rejected

  @BR2
  Scenario: A bicycle sent to maintenance during its session stays in maintenance
    Given the bicycle was sent to maintenance during its session
    And the hub "Aveiro Estação" holds 3 bicycles
    When the dock of "Aveiro Estação" reports the bicycle at 10:00 with 35 % battery
    Then the session is completed at "Aveiro Estação" after 2:30
    And the bicycle is MAINTENANCE at "Aveiro Estação" with 35 % battery
