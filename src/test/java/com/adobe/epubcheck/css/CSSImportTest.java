package com.adobe.epubcheck.css;

import static org.junit.Assert.assertEquals;

import java.io.StringReader;
import java.util.Set;

import org.idpf.epubcheck.util.css.CssParser;
import org.junit.Test;

import com.adobe.epubcheck.opf.ValidationContext;
import com.adobe.epubcheck.util.ThrowingResourceProvider;
import com.adobe.epubcheck.util.ValidationReport;
import com.google.common.collect.ImmutableSet;

public class CSSImportTest
{
  private Set<String> parsedURLs(String css) throws Exception
  {
    ValidationContext context = ValidationContext.test()
        .report(new ValidationReport("style.css"))
        .resourceProvider(new ThrowingResourceProvider()).build();
    CSSHandler handler = new CSSHandler(context, CSSChecker.Mode.FILE);
    new CssParser().parse(new StringReader(css), "style.css", handler, handler);
    return handler.parsedURLs.keySet();
  }

  @Test
  public void checksOnlyImportsBeforeAStyleRule() throws Exception
  {
    String css = "@charset \"utf-8\"; /* comment */ @layer book;"
        + "@import 'first.css'; @import url('second.css');"
        + "p { background: url(cover.png); margin: 0; }"
        + "@import 'late.css'; @import url('also-late.css');"
        + "body { background: url(back.png); }";
    assertEquals(ImmutableSet.of("first.css", "second.css", "cover.png", "back.png"), parsedURLs(css));
  }

  @Test
  public void recognizesBasicSelectorListsAndCombinators() throws Exception
  {
    for (String selector : new String[] { "*", ".body", "#page", "p.lead#intro > em, li + li",
        ".閱讀", ".\\66 igure" })
    {
      assertEquals(selector, ImmutableSet.of(), parsedURLs(selector + " {} @import 'late.css';"));
    }
  }

  @Test
  public void discardedRulesDoNotHideImports() throws Exception
  {
    for (String rule : new String[] { "@unknown { p {} }",
        "@unknown { @media print { p {} } p {} }", "p, :an-unknown-pseudo {}",
        "noSuchNamespace|p {}", "10% {}", "#123 {}", "*p {}" })
    {
      assertEquals(rule, ImmutableSet.of("active.css"), parsedURLs(rule + " @import 'active.css';"));
    }
  }
}
