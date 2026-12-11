package com.paylink.mocks.aquaco.soap;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlProperty;
import com.fasterxml.jackson.dataformat.xml.annotation.JacksonXmlRootElement;

@JacksonXmlRootElement(localName = "Envelope", namespace = "http://schemas.xmlsoap.org/soap/envelope/")
@JsonInclude(JsonInclude.Include.NON_NULL)
public class SoapEnvelopeResponse {

    @JacksonXmlProperty(localName = "Body", namespace = "http://schemas.xmlsoap.org/soap/envelope/")
    private SoapResponseBody body;

    public SoapEnvelopeResponse(SoapResponseBody body) {
        this.body = body;
    }

    public SoapResponseBody getBody() { return body; }
}