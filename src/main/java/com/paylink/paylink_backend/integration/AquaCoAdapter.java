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
            Element response = firstElement(document, "GetWaterBillResponse");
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
            if (ex.getStatusCode().is4xxClientError()) {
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
                return response("FAILED", request.paymentReference(), faultString(document));
            }
            Element response = firstElement(document, "PayWaterBillResponse");
            if (response == null) {
                return response("UNKNOWN", request.paymentReference(),
                        "AquaCo payment response was missing");
            }
            String status = text(response, "status");
            String paymentRef = text(response, "paymentRef");
            String message = text(response, "message");
            if ("PAID".equalsIgnoreCase(status)) {
                return response("SUCCESS", paymentRef, message);
            }
            return response("UNKNOWN", paymentRef, message);
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().is4xxClientError()) {
                try {
                    return response("FAILED", request.paymentReference(),
                            faultString(parse(ex.getResponseBodyAsString())));
                } catch (Exception ignored) {
                    return response("FAILED", request.paymentReference(),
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
            Element response = firstElement(document, "GetPaymentStatusResponse");
            if (response == null) {
                return response("UNKNOWN", paymentRef,
                        "AquaCo payment-status response was missing");
            }
            String status = text(response, "status");
            if ("PAID".equalsIgnoreCase(status)) {
                return response("SUCCESS", text(response, "paymentRef"), null);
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
        return firstElement(document, "Fault") != null;
    }

    private static String faultString(Document document) {
        Element fault = firstElement(document, "Fault");
        if (fault == null) {
            return "AquaCo SOAP fault";
        }
        String string = text(fault, "faultstring");
        return string == null || string.isBlank()
                ? "AquaCo SOAP fault"
                : string;
    }

    private static Element firstElement(Document document, String tagName) {
        NodeList nodes = document.getElementsByTagNameNS("*", tagName);
        if (nodes.getLength() == 0) {
            nodes = document.getElementsByTagName(tagName);
        }
        return nodes.getLength() == 0 ? null : (Element) nodes.item(0);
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
