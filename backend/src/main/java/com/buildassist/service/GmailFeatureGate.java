package com.buildassist.service;

import com.buildassist.config.AppProperties;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class GmailFeatureGate {
    private final AppProperties.Gmail properties;

    public GmailFeatureGate(AppProperties appProperties) {
        this.properties = appProperties.getGmail();
    }

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    public void requireEnabled() {
        if (!isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "A Gmail-integráció jelenleg nem érhető el.");
        }
    }
}
