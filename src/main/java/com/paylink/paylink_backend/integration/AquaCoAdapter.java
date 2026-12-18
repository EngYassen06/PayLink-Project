package com.paylink.paylink_backend.integration;

import java.io.StringReader;
import java.math.BigDecimal;
import java.time.Duration;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

@Component
public class AquaCoAdapter implements BillerAdapter {

    private final String baseUrl;
    private final RestClient restClient;

    @Autowired
    public AquaCoAdapter(
            @Value("${biller.aquaco.base-url:http://aquaco:9002}") String baseUrl
    ) {
        this(baseUrl, createRestClient());
    }

    public AquaCoAdapter(String baseUrl, RestClient restClient) {
        this.baseUrl = stripTrailingSlash(baseUrl);
        this.restClient = restClient;
    }

    @Override
    public String getBillerCode() {
        return "AQUACO";
    }

    @Override
    public BillerInquiryResponse inquire(BillerInquiryRequest request) {
        String xml = envelope("""
                <GetWaterBillRequest>
                   <accountNumber>%s</accountNumber>
                </GetWaterBillRequest>
                """.formatted(escape(request.customerReference())));
        try {
            String responseXml = postSoap(xml);
            Document document = parse(responseXml);
            if (hasFault(document)) {
                return failedInquiry(faultString(document));
            }
            Element response = soapBodyOperation(document, "GetWaterBillResponse");
            if (response == null) {
                return unknownInquiry("AquaCo inquiry response was missing");
            }
            return new BillerInquiryResponse(
                    "AQUACO",
                    text(response, "billId"),
                    text(response, "subscriberName"),
                    decimal(text(response, "amount")),
                    text(response, "currency"),
                    text(response, "status")
            );
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 400) {
                try {
                    return failedInquiry(faultString(parse(ex.getResponseBodyAsString())));
                } catch (Exception ignored) {
                    return failedInquiry(ex.getResponseBodyAsString());
                }
            }
            return unknownInquiry("AquaCo returned HTTP " + ex.getStatusCode().value());
        } catch (RestClientException ex) {
            return unknownInquiry(ex.getMessage());
        } catch (Exception ex) {
            return unknownInquiry("Could not parse AquaCo inquiry response");
        }
    }

    @Override
    public BillerPayResponse pay(BillerPayRequest request) {
        String xml = envelope("""
                <PayWaterBillRequest>
                   <billId>%s</billId>
                   <paymentRef>%s</paymentRef>
                   <amount>%s</amount>
                </PayWaterBillRequest>
                """.formatted(
                        escape(request.customerReference()),
                        escape(request.paymentReference()),
                        request.amount()
                ));
        try {
            String responseXml = postSoap(xml);
            Document document = parse(responseXml);
            if (hasFault(document)) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("FAILED", request.paymentReference(),
                                faultString(document), null, request.customerReference()),
                        request.paymentReference(),
                        request.amount(),
                        request.customerReference(),
                        request.currency()
                );
            }
            Element response = soapBodyOperation(document, "PayWaterBillResponse");
            if (response == null) {
                return response("UNKNOWN", request.paymentReference(),
                        "AquaCo payment response was missing");
            }
            String status = text(response, "status");
            String paymentRef = text(response, "paymentRef");
            String message = text(response, "message");
            if ("PAID".equalsIgnoreCase(status)) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("SUCCESS", paymentRef, message, response,
                                request.customerReference()),
                        request.paymentReference(),
                        request.amount(),
                        request.customerReference(),
                        request.currency()
                );
            }
            return response("UNKNOWN", paymentRef, message);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 400) {
                try {
                    Document document = parse(ex.getResponseBodyAsString());
                    Element operation = soapBodyOperation(document, "PayWaterBillResponse");
                    if (operation == null) {
                        // A transport-level rejection with no operation of its own carries no
                        // evidence about the outcome. Our own reference proves nothing here, so
                        // the payment stays Unknown rather than being failed on a guess.
                        return response("UNKNOWN", request.paymentReference(),
                                faultString(document));
                    }
                    String operationStatus = text(operation, "status");
                    if (!"FAILED".equalsIgnoreCase(operationStatus)
                            && !"REJECTED".equalsIgnoreCase(operationStatus)) {
                        return response("UNKNOWN", text(operation, "paymentRef"),
                                "AquaCo answered the payment request with status "
                                        + operationStatus);
                    }
                    return BillerAdapter.verifyTerminalResponse(
                            terminalResponse("FAILED", text(operation, "paymentRef"),
                                    text(operation, "message"), operation,
                                    request.customerReference()),
                            request.paymentReference(),
                            request.amount(),
                            request.customerReference(),
                            request.currency()
                    );
                } catch (Exception ignored) {
                    return response("UNKNOWN", request.paymentReference(),
                            ex.getResponseBodyAsString());
                }
            }
            return response("UNKNOWN", request.paymentReference(),
                    "AquaCo returned HTTP " + ex.getStatusCode().value());
        } catch (RestClientException ex) {
            return response("UNKNOWN", request.paymentReference(), ex.getMessage());
        } catch (Exception ex) {
            return response("UNKNOWN", request.paymentReference(),
                    "Could not parse AquaCo payment response");
        }
    }

    @Override
    public BillerPayResponse queryStatus(String paymentRef) {
        String xml = envelope("""
                <GetPaymentStatusRequest>
                   <paymentRef>%s</paymentRef>
                </GetPaymentStatusRequest>
                """.formatted(escape(paymentRef)));
        try {
            String responseXml = postSoap(xml);
            Document document = parse(responseXml);
            if (hasFault(document)) {
                return response("UNKNOWN", paymentRef,
                        "AquaCo status lookup fault: " + faultString(document));
            }
            Element response = soapBodyOperation(document, "GetPaymentStatusResponse");
            if (response == null) {
                return response("UNKNOWN", paymentRef,
                        "AquaCo payment-status response was missing");
            }
            String status = text(response, "status");
            if ("PAID".equalsIgnoreCase(status)) {
                return BillerAdapter.verifyTerminalResponse(
                        terminalResponse("SUCCESS", text(response, "paymentRef"), null,
                                response, text(response, "billId")),
                        paymentRef,
                        null,
                        null,
                        null
                );
            }
            return response("UNKNOWN", paymentRef, "AquaCo status is " + status);
        } catch (RestClientResponseException ex) {
            return response("UNKNOWN", paymentRef,
                    "AquaCo status lookup returned HTTP " + ex.getStatusCode().value());
        } catch (RestClientException ex) {
            return response("UNKNOWN", paymentRef, ex.getMessage());
        } catch (Exception ex) {
            return response("UNKNOWN", paymentRef,
                    "Could not parse AquaCo payment-status response");
        }
    }

    private String postSoap(String xml) {
        return restClient.post()
                .uri(baseUrl + "/ws/water")
                .contentType(MediaType.APPLICATION_XML)
                .body(xml)
                .retrieve()
                .body(String.class);
    }

    private BillerInquiryResponse unknownInquiry(String reason) {
        return new BillerInquiryResponse(
                "AQUACO", null, null, null, "EGP", "UNKNOWN:" + reason
        );
    }

    private BillerInquiryResponse failedInquiry(String reason) {
        return new BillerInquiryResponse(
                "AQUACO", null, null, null, "EGP", "FAILED:" + reason
        );
    }

    private BillerPayResponse response(String status, String reference, String message) {
        return new BillerPayResponse(status, reference, message);
    }

    private static RestClient createRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(10));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return RestClient.builder().requestFactory(factory).build();
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String envelope(String operation) {
        return """
                <soap:Envelope xmlns:soap="http://schemas.xmlsoap.org/soap/envelope/">
                   <soap:Body>
                %s
                   </soap:Body>
                </soap:Envelope>
                """.formatted(operation);
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private static boolean hasFault(Document document) {
        return soapBodyFault(document) != null;
    }

    private static String faultString(Document document) {
        Element fault = soapBodyFault(document);
        if (fault == null) {
            return "AquaCo SOAP fault";
        }
        String string = text(fault, "faultstring");
        return string == null || string.isBlank()
                ? "AquaCo SOAP fault"
                : string;
    }

    private BillerPayResponse terminalResponse(
            String status,
            String reference,
            String message,
            Element operation,
            String fallbackCustomerReference
    ) {
        return new BillerPayResponse(
                status,
                reference,
                message,
                operation == null ? fallbackCustomerReference : text(operation, "billId"),
                operation == null ? null : decimal(text(operation, "amount")),
                operation == null ? null : text(operation, "currency")
        );
    }

    private static Element soapBodyOperation(Document document, String operationName) {
        Element body = soapBody(document);
        if (body == null) {
            return null;
        }
        for (org.w3c.dom.Node child = body.getFirstChild(); child != null;
             child = child.getNextSibling()) {
            if (child instanceof Element element && operationName.equals(element.getLocalName())) {
                return element;
            }
        }
        return null;
    }

    private static Element soapBodyFault(Document document) {
        Element body = soapBody(document);
        if (body == null) {
            return null;
        }
        for (org.w3c.dom.Node child = body.getFirstChild(); child != null;
             child = child.getNextSibling()) {
            if (child instanceof Element element && "Fault".equals(element.getLocalName())) {
                return element;
            }
        }
        return null;
    }

    private static Element soapBody(Document document) {
        Element envelope = document.getDocumentElement();
        if (envelope == null
                || !"Envelope".equals(envelope.getLocalName())
                || !"http://schemas.xmlsoap.org/soap/envelope/".equals(envelope.getNamespaceURI())) {
            return null;
        }
        for (org.w3c.dom.Node child = envelope.getFirstChild(); child != null;
             child = child.getNextSibling()) {
            if (child instanceof Element element
                    && "Body".equals(element.getLocalName())
                    && "http://schemas.xmlsoap.org/soap/envelope/".equals(element.getNamespaceURI())) {
                return element;
            }
        }
        return null;
    }

    private static String text(Element parent, String tagName) {
        NodeList nodes = parent.getElementsByTagNameNS("*", tagName);
        if (nodes.getLength() == 0) {
            nodes = parent.getElementsByTagName(tagName);
        }
        return nodes.getLength() == 0 ? null : nodes.item(0).getTextContent().trim();
    }

    private static BigDecimal decimal(String value) {
        return value == null || value.isBlank() ? null : new BigDecimal(value);
    }
}
