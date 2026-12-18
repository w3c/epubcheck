/*
 * Copyright (c) 2007 Adobe Systems Incorporated
 *
 *  Permission is hereby granted, free of charge, to any person obtaining a copy of
 *  this software and associated documentation files (the "Software"), to deal in
 *  the Software without restriction, including without limitation the rights to
 *  use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of
 *  the Software, and to permit persons to whom the Software is furnished to do so,
 *  subject to the following conditions:
 *
 *  The above copyright notice and this permission notice shall be included in all
 *  copies or substantial portions of the Software.
 *
 *  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 *  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 *  FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 *  COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER
 *  IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
 *  CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 *
 */

package com.adobe.epubcheck.ops;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Stack;
import java.util.stream.Collectors;

import org.w3c.epubcheck.constants.MIMEType;
import org.w3c.epubcheck.core.references.Reference;
import org.w3c.epubcheck.core.references.Reference.Type;
import org.w3c.epubcheck.util.url.URLUtils;
import org.xml.sax.SAXException;

import com.adobe.epubcheck.api.EPUBLocation;
import com.adobe.epubcheck.css.CSSChecker;
import com.adobe.epubcheck.messages.MessageId;
import com.adobe.epubcheck.opf.OPFChecker;
import com.adobe.epubcheck.opf.ValidationContext;
import com.adobe.epubcheck.util.EPUBVersion;
import com.adobe.epubcheck.util.EpubConstants;
import com.adobe.epubcheck.util.FeatureEnum;
import com.adobe.epubcheck.util.URISchemes;
import com.adobe.epubcheck.xml.handlers.XMLHandler;
import com.adobe.epubcheck.xml.model.XMLElement;

import io.mola.galimatias.URL;
import net.sf.saxon.trans.XPathException;
import net.sf.saxon.tree.util.ProcInstParser;

public class OPSHandler extends XMLHandler
{

  private static final String OBJECT_URL = "object-url";
  private static final String OBJECT_FALLBACK = "object-fallback";
  private int epub2ObjectDepth;

  protected long openElements;
  protected long charsCount;
  protected int tableDepth = 0;
  protected boolean hasTh = false;
  protected boolean hasThead = false;
  protected boolean hasCaption = false;
  protected boolean hasCSS = false;
  protected boolean epubTypeInUse = false;
  protected StringBuilder textNode;
  protected Stack<EPUBLocation> elementLocationStack = new Stack<EPUBLocation>();

  public OPSHandler(ValidationContext context)
  {
    super(context);
  }

  private void checkSVGAttributeURLValue(String attributeName)
  {
    String value = currentElement().getAttribute(attributeName);
    // TODO replace by proper url-value parsing
    // see https://drafts.csswg.org/css-values-3/#urls
    if (value != null && value.startsWith("url(")
        && value.endsWith(")"))
    {
      value = value.substring(4, value.length() - 1);
      if ((value.charAt(0) == '\'' && value.charAt(value.length() - 1) == '\'')
          || (value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"'))
      {
        value = value.substring(1, value.length() - 1);
      }
      URL url = checkURL(value);
      switch (attributeName)
      {
      case "fill":
      case "stroke":
        registerReference(url, Reference.Type.SVG_PAINT);
        break;
      case "clip-path":
        registerReference(url, Reference.Type.SVG_CLIP_PATH);
        break;
      }
    }
  }

  protected void checkImage(String href)
  {
    URL imageURL = checkURL(href);
    if (imageURL != null)
    {
      registerReference(imageURL, Reference.Type.IMAGE);
      XMLElement image = currentElement();
      if (epub2ObjectDepth > 0 && EpubConstants.HtmlNamespaceUri.equals(image.getNamespace())
          && isObjectFallbackResource(imageURL, true))
      {
        image.setPrivateData(OBJECT_FALLBACK, true);
      }
    }
  }

  protected void checkObject()
  {
    // EPUB 2 (OPS 2.0.1 §2.3.6): determine inline fallback at the closing tag.
    // Resolve data now, where the element's base URI and source location apply.
    ++epub2ObjectDepth;
    XMLElement object = currentElement();
    object.setPrivateData(OBJECT_URL, checkURL(object.getAttribute("data")));
  }

  private boolean isObjectFallbackResource(URL url, boolean imageOnly)
  {
    if (url == null || !context.container.isPresent())
    {
      return false;
    }
    // A fragment selects part of a resource, not a separate packaged file.
    URL resourceURL = URLUtils.normalize(URLUtils.docURL(url));
    if (!context.container.get().contains(resourceURL))
    {
      return false;
    }
    String type = context.getMimeType(resourceURL);
    return type != null && (OPFChecker.isBlessedImageType(type, EPUBVersion.VERSION_2)
        || (!imageOnly && OPFChecker.isBlessedItemType(type, EPUBVersion.VERSION_2)));
  }

  private void endEpub2ObjectContent(XMLElement element, EPUBLocation start)
  {
    String name = element.getName();
    XMLElement parent = element.getParent();
    boolean hasFallback = Boolean.TRUE.equals(element.getPrivateData(OBJECT_FALLBACK));
    if ("object".equalsIgnoreCase(name))
    {
      --epub2ObjectDepth;
      URL url = (URL) element.getPrivateData(OBJECT_URL);
      if (context.referenceRegistry.isPresent())
      {
        context.referenceRegistry.get().registerReference(url, Type.GENERIC, start, hasFallback);
      }
      if (epub2ObjectDepth > 0 && (hasFallback
          || (element.getAttribute("classid") == null && isObjectFallbackResource(url, false))))
      {
        parent.setPrivateData(OBJECT_FALLBACK, true);
      }
    }
    else if ("param".equals(name))
    {
      // Only content after the last direct param is fallback.
      if (EpubConstants.HtmlNamespaceUri.equals(parent.getNamespace())
          && "object".equalsIgnoreCase(parent.getName()))
      {
        parent.setPrivateData(OBJECT_FALLBACK, false);
      }
    }
    else if (hasFallback && !"script".equals(name) && !"style".equals(name))
    {
      parent.setPrivateData(OBJECT_FALLBACK, true);
    }
  }

  protected void checkLink()
  {
    XMLElement e = currentElement();
    URL href = checkURL(e.getAttribute("href"));
    String rel = e.getAttribute("rel");
    if (href != null && rel != null
        && rel.toLowerCase(Locale.ROOT).contains("stylesheet"))
    {
      this.hasCSS = true;
      registerReference(href, Reference.Type.STYLESHEET);
    }
  }

  // end head: if no-css stylesheet found AND no css present, report CSS_010

  protected void checkSymbol()
  {
    getSVGHrefs().forEach(href -> {
      URL url = checkURL(href);
      if (url != null)
      {
        registerReference(url, Reference.Type.SVG_SYMBOL);
      }
    });
  }

  protected List<String> getSVGHrefs()
  {
    return Arrays.asList(currentElement().getAttributeNS("http://www.w3.org/1999/xlink", "href"));
  }

  private void checkHRef(String href)
  {
    if (href == null)
    {
      return;
    }
    href = href.trim();
    if (href.isEmpty())
    {
      // if href="" then selfreference which is valid,
      // but as per issue 225, issue a hint
      report.message(MessageId.HTM_045, location());
      return;
    }
    else if (".".equals(href))
    {
      // selfreference, no need to check
      return;
    }

    URL url = checkURL(href);

    // If the URL was not properly parsed, return early
    if (url == null) return;

    if (context.isRemote(url))
    {
      report.info(path, FeatureEnum.REFERENCE, href);
      if (!URISchemes.contains(url.scheme()))
      {
        report.message(MessageId.HTM_025, location().context(href));
      }
      return;
    }

    processHyperlink(url);
  }

  protected List<URL> checkSVGFontFaceURI()
  {
    List<URL> urls = getSVGHrefs().stream()
        .map(href -> checkURL(href))
        .filter(url -> url != null)
        .collect(Collectors.toList());
    urls.forEach(url -> registerReference(url, Reference.Type.FONT));
    return urls;
  }

  protected void processHyperlink(URL href)
  {
    registerReference(href, Reference.Type.HYPERLINK);
  }

  @Override
  public void startElement()
  {
    openElements++;
    XMLElement e = currentElement();
    elementLocationStack.push(location());

    String id = e.getAttribute("id");

    if (!epubTypeInUse)
    {
      String eNS = e.getAttributeNS(EpubConstants.EpubTypeNamespaceUri, "type");
      if (eNS != null)
      {
        epubTypeInUse = true;
      }
    }

    String ns = e.getNamespace();
    String name = e.getName().toLowerCase(Locale.ROOT);
    Reference.Type resourceType = Reference.Type.GENERIC;
    if (ns != null)
    {
      if (name.equals("style"))
      {
        textNode = new StringBuilder();
      }
      if (ns.equals("http://www.w3.org/2000/svg"))
      {
        if (name.equals("lineargradient") || name.equals("radialgradient")
            || name.equals("pattern"))
        {
          resourceType = Reference.Type.SVG_PAINT;
        }
        else if (name.equals("clippath"))
        {
          resourceType = Reference.Type.SVG_CLIP_PATH;
        }
        else if (name.equals("symbol"))
        {
          resourceType = Reference.Type.SVG_SYMBOL;
        }
        else if (name.equals("a"))
        {
          getSVGHrefs().forEach(href -> checkHRef(href));
        }
        else if (name.equals("use"))
        {
          checkSymbol();
        }
        else if (name.equals("image"))
        {
          getSVGHrefs().forEach(href -> checkImage(href));
        }
        else if (name.equals("font-face-uri"))
        {
          checkSVGFontFaceURI();
        }
        else if (name.equals("script"))
        {
          checkScript();
        }
        checkSVGAttributeURLValue("fill");
        checkSVGAttributeURLValue("stroke");
        checkSVGAttributeURLValue("clip-path");
      }
      else if (ns.equals(EpubConstants.HtmlNamespaceUri))
      {
        if (name.equals("a") || name.equals("area"))
        {
          checkHRef(e.getAttribute("href"));
        }
        else if (name.equals("img"))
        {
          checkImage(e.getAttribute("src"));
        }
        else if (name.equals("object"))
        {
          checkObject();
        }
        else if (name.equals("link"))
        {
          checkLink();
        }
        else if (name.equals("iframe"))
        {
          checkIFrame();
        }
        else if (name.equals("table"))
        {
          ++tableDepth;
        }
        else if (name.equals("th") && tableDepth > 0)
        {
          hasTh = true;
        }
        else if (name.equals("thead") && tableDepth > 0)
        {
          hasThead = true;
        }
        else if (name.equals("caption") && tableDepth > 0)
        {
          hasCaption = true;
        }
        else if (name.equals("i") || name.equals("b") || name.equals("em") || name.equals("strong"))
        {
          checkBoldItalics();
        }
        else if (name.equals("script"))
        {
          checkScript();
        }

        String style = e.getAttribute("style");
        if (style != null && style.length() > 0)
        {
          new CSSChecker(context, style, location().getLine(), true).check();
        }
      }
    }
    if (context.resourceRegistry.isPresent() && id != null)
    {
      context.resourceRegistry.get().registerID(id, resourceType, location().url);
    }
  }

  protected void checkBoldItalics()
  {
  }

  protected void checkIFrame()
  {
  }

  protected void checkScript()
  {
    String type = currentElement().getAttribute("type");
    if (type == null || OPFChecker.isScriptType(type))
    {
      processJavascript();
    }
  }

  protected void processJavascript()
  {
    report.info(path, FeatureEnum.HAS_SCRIPTS, "");
    context.featureReport.report(FeatureEnum.HAS_SCRIPTS, location());
  }

  @Override
  public void endElement()
  {
    openElements--;
    XMLElement e = currentElement();
    String ns = e.getNamespace();
    String name = e.getName();

    if (openElements == 0)
    {
      report.info(path, FeatureEnum.CHARS_COUNT, Long.toString(charsCount));
      if (!epubTypeInUse)
      {
        if (context.version == EPUBVersion.VERSION_3)
        {
          report.message(MessageId.ACC_007, EPUBLocation.of(context));
        }
      }
      else
      {
        epubTypeInUse = false;
      }
    }

    EPUBLocation currentLocation = elementLocationStack.pop();

    if ("style".equals(name))
    {
      String style = textNode.toString();
      if (style.length() > 0)
      {
        this.hasCSS = true;
        new CSSChecker(context, style, currentLocation.getLine(), false).check();
      }
      textNode = null;
    }

    if (EpubConstants.HtmlNamespaceUri.equals(ns))
    {
      if (epub2ObjectDepth > 0)
      {
        endEpub2ObjectContent(e, currentLocation);
      }

      if ("table".equals(name))
      {
        if (tableDepth > 0)
        {
          --tableDepth;
          EPUBLocation location = currentLocation.context("table");

          checkDependentCondition(MessageId.ACC_005, tableDepth == 0, hasTh, location);
          checkDependentCondition(MessageId.ACC_006, tableDepth == 0, hasThead, location);
          checkDependentCondition(MessageId.ACC_012, tableDepth == 0, hasCaption, location);

          hasTh = hasThead = hasCaption = false;
        }
      }
    }
  }

  // Report the message id when primary condition1 is true but dependent
  // condition2 is false.
  protected void checkDependentCondition(MessageId id, boolean condition1, boolean condition2,
      EPUBLocation location)
  {
    if (condition1 && !condition2)
    {
      report.message(id, location);
    }
  }

  @Override
  public void characters(char[] chars, int start, int length)
  {
    charsCount += length;
    if (epub2ObjectDepth > 0 && EpubConstants.HtmlNamespaceUri.equals(currentElement().getNamespace()))
    {
      for (int i = start; i < start + length; ++i)
      {
        char c = chars[i];
        if (c != ' ' && c != '\t' && c != '\r' && c != '\n')
        {
          currentElement().setPrivateData(OBJECT_FALLBACK, true);
          break;
        }
      }
    }
    if (textNode != null)
    {
      textNode.append(chars, start, length);
    }
  }

  @Override
  public void processingInstruction(String target, String data)
    throws SAXException
  {
    super.processingInstruction(target, data);

    // for SVG documents, parse 'xml-stylesheet' processing instructions
    if (MIMEType.SVG.is(context.mimeType) && "xml-stylesheet".equals(target))
    {
      checkXMLStylesheetPI(data);
    }
  }

  protected void checkXMLStylesheetPI(String data)
  {
    assert data != null;
    try
    {
      String type = ProcInstParser.getPseudoAttribute(data, "type");
      if (type == null || MIMEType.CSS.is(type))
      {
        String href = ProcInstParser.getPseudoAttribute(data, "href");
        URL url = checkURL(href);
        if (url != null)
        {
          hasCSS = true;
          registerReference(url, Type.STYLESHEET);
        }
      }
    } catch (XPathException e1)
    {
      // ignore invalid declaration, must have been reported earlier
    }
  }

}
