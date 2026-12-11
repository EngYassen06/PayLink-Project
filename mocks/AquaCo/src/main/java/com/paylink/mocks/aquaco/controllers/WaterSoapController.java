package com.paylink.mocks.aquaco.controllers;

import com.paylink.mocks.aquaco.services.WaterSoapService;
import com.paylink.mocks.aquaco.soap.SoapEnvelopeRequest;
import com.paylink.mocks.aquaco.soap.SoapEnvelopeResponse;
import com.paylink.mocks.aquaco.soap.SoapResponseBody;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/ws/water")
public class WaterSoapController {

    private final WaterSoapService soapService;

    public WaterSoapController(WaterSoapService soapService) {
        this.soapService = soapService;
    }

    @PostMapping(
            consumes = {MediaType.TEXT_XML_VALUE, MediaType.APPLICATION_XML_VALUE},
            produces = MediaType.TEXT_XML_VALUE
    )
    public ResponseEntity<SoapEnvelopeResponse> processSoap(@RequestBody SoapEnvelopeRequest request) {
        return soapService.dispatch(request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<SoapEnvelopeResponse> handleMalformedXml(HttpMessageNotReadableException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.TEXT_XML)
                .body(new SoapEnvelopeResponse(
                        SoapResponseBody.ofFault("soap:Client", "Malformed SOAP XML payload")
                ));
    }
}