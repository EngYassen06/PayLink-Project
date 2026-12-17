package com.paylink.paylink_backend.integration;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class BillerAdapterFactory {

    private final Map<String, BillerAdapter> adapters;

    public BillerAdapterFactory(List<BillerAdapter> adapters) {
        this.adapters = adapters.stream().collect(Collectors.toUnmodifiableMap(
                adapter -> normalize(adapter.getBillerCode()),
                adapter -> adapter
        ));
    }

    public BillerAdapter getAdapter(String billerCode) {
        if (billerCode == null) {
            throw new UnsupportedBillerException(null);
        }
        BillerAdapter adapter = adapters.get(normalize(billerCode));
        if (adapter == null) {
            throw new UnsupportedBillerException(billerCode);
        }
        return adapter;
    }

    private String normalize(String billerCode) {
        return billerCode == null
                ? ""
                : billerCode.trim().toUpperCase(Locale.ROOT);
    }
}
