Feature: EPUB 3 — Content Documents — Directionality

  Background:
    Given EPUB test files located at '/epub3/07-content-documents/files/'
    And EPUBCheck with default settings

  Scenario: Accept case-insensitive direction keywords and auto outside bdo
    When checking document 'directionality-valid.xhtml'
    Then no errors or warnings are reported

  Scenario: Reject whitespace around a direction keyword
    When checking document 'directionality-whitespace-error.xhtml'
    Then error RSC-005 is reported 3 times
    And no other errors or warnings are reported

  Scenario: Reject auto on bdo without changing its missing-attribute diagnostic
    When checking document 'directionality-bdo-error.xhtml'
    Then error RSC-005 is reported 3 times
    And no other errors or warnings are reported
