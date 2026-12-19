Feature: EPUB 2 ▸ Open Publication Structure ▸ Table Header References

  Checks that each IDREF in an XHTML table cell's headers attribute matches an
  ID in the same document (OPS 2.0.1 § 1.4.1.2 and XML 1.0 § 3.3.1).

  Background:
    Given EPUBCheck configured to check an XHTML Content Document
    And EPUBCheck configured to check EPUB 2.0.1 rules
    And test files located at '/epub2/files/ops-document-xhtml/'

  Scenario: Verify multiple header IDs including a forward reference
    When checking document 'table-headers-idrefs-valid.xhtml'
    Then no errors or warnings are reported

  Scenario: Report unresolved IDs in table header and data cells
    When checking document 'table-headers-idrefs-error.xhtml'
    Then error RSC-005 is reported 2 times
    And the message contains 'The headers attribute must refer to IDs in the same document.'
    And no other errors or warnings are reported

  Scenario: Do not add an unresolved ID error to a malformed headers attribute
    When checking document 'table-headers-idrefs-malformed.xhtml'
    Then error RSC-005 is reported
    And the message contains 'must be a list of XML names without colons'
    And no other errors or warnings are reported
