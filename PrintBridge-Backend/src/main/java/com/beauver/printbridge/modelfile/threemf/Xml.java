package com.beauver.printbridge.modelfile.threemf;

import com.beauver.printbridge.modelfile.exception.ModelAnalysisException;
import com.beauver.printbridge.modelfile.ReadBudget;
import org.w3c.dom.Document;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.stream.XMLEventReader;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Streaming XML reading with DTDs and external entities switched off (XXE protection). */
final class Xml {

    private static final XMLInputFactory FACTORY = createFactory();

    private Xml() {
    }

    private static XMLInputFactory createFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setProperty(XMLInputFactory.IS_COALESCING, false);
        return factory;
    }

    static XMLStreamReader reader(InputStream in) throws XMLStreamException {
        return FACTORY.createXMLStreamReader(in);
    }

    /** For copying a document while changing parts of it (#109). */
    static XMLEventReader eventReader(InputStream in) throws XMLStreamException {
        return FACTORY.createXMLEventReader(in);
    }

    /**
     * A DOM of a small document (project metadata), with DTDs and external entities switched off.
     * The caller limits how much is read.
     */
    static Document document(InputStream in) throws IOException, ModelAnalysisException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(in);
        } catch (ParserConfigurationException | SAXException e) {
            throw failure("Invalid project metadata", e);
        }
    }

    /** Writes a DOM as indented UTF-8. */
    static void write(Document document, OutputStream out) throws IOException {
        try {
            TransformerFactory factory = TransformerFactory.newInstance();
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "");
            Transformer transformer = factory.newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.transform(new DOMSource(document), new StreamResult(out));
        } catch (TransformerException e) {
            throw new IOException("Could not write project metadata", e);
        }
    }

    /** Attribute by local name, ignoring its namespace (3MF uses prefixes like {@code p:path}). */
    static String attribute(XMLStreamReader reader, String localName) {
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            if (reader.getAttributeLocalName(i).equals(localName)) {
                return reader.getAttributeValue(i);
            }
        }
        return null;
    }

    static int intAttribute(XMLStreamReader reader, String localName) throws ModelAnalysisException {
        String value = attribute(reader, localName);
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException e) {
            throw new ModelAnalysisException("Invalid number in attribute " + localName, e);
        }
    }

    static double doubleAttribute(XMLStreamReader reader, String localName) throws ModelAnalysisException {
        String value = attribute(reader, localName);
        try {
            double number = Double.parseDouble(value == null ? "" : value.trim());
            if (!Double.isFinite(number)) {
                throw new ModelAnalysisException("Invalid number in attribute " + localName);
            }
            return number;
        } catch (NumberFormatException e) {
            throw new ModelAnalysisException("Invalid number in attribute " + localName, e);
        }
    }

    /**
     * The exception to report for a parse error. A limit hit while reading (see
     * {@link ReadBudget}) reaches us wrapped by the parser; that one is the real reason.
     */
    static ModelAnalysisException failure(String message, Throwable error) {
        Throwable cause = error;
        while (cause != null) {
            if (cause instanceof ModelAnalysisException analysisException) {
                return analysisException;
            }
            cause = wrappedBy(cause);
        }
        return new ModelAnalysisException(message, error);
    }

    /**
     * The exception inside another one. The JDK's XML parser (up to at least Java 21) keeps a
     * read error only as the "nested exception" of an XMLStreamException, not as its cause.
     */
    private static Throwable wrappedBy(Throwable error) {
        if (error instanceof XMLStreamException streamException && streamException.getNestedException() != null
                && streamException.getNestedException() != error) {
            return streamException.getNestedException();
        }
        return error.getCause();
    }

    static void close(XMLStreamReader reader) {
        try {
            reader.close();
        } catch (XMLStreamException e) {
            // Nothing left to read; the underlying stream is closed by its owner.
        }
    }
}
