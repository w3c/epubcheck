<sch:schema xmlns:sch="http://purl.oclc.org/dsdl/schematron" queryBinding="xslt2">

  <sch:ns prefix="h" uri="http://www.w3.org/1999/xhtml"/>
  <sch:ns prefix="xs" uri="http://www.w3.org/2001/XMLSchema"/>

  <sch:let name="document-ids" value="for $id in (//@id | //@xml:id) return normalize-space($id)"/>

  <sch:pattern id="nested_hyperlinks">
    <sch:rule context="h:a">
      <sch:report test="descendant::h:a">The "a" element cannot contain any nested "a"
        elements.</sch:report>
    </sch:rule>
  </sch:pattern>

  <sch:pattern id="table_headers_idrefs">
    <sch:rule context="h:td[@headers] | h:th[@headers]">
      <!-- Leave malformed lists to the grammar so the same field is not reported twice. -->
      <sch:let name="refs" value="tokenize(normalize-space(@headers), '\s+')"/>
      <sch:assert test="if (every $ref in $refs satisfies ($ref castable as xs:NCName))
        then (every $ref in $refs satisfies ($ref = $document-ids))
        else true()"
        >The headers attribute must refer to IDs in the same document.</sch:assert>
    </sch:rule>
  </sch:pattern>

</sch:schema>
