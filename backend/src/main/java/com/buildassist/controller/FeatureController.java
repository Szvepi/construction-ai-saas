package com.buildassist.controller;

import com.buildassist.service.GmailFeatureGate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class FeatureController {
    private final GmailFeatureGate gmailFeatureGate;

    public FeatureController(GmailFeatureGate gmailFeatureGate) {
        this.gmailFeatureGate = gmailFeatureGate;
    }

    @GetMapping("/api/features")
    public FeaturesResponse getFeatures() {
        return new FeaturesResponse(gmailFeatureGate.isEnabled());
    }

    public record FeaturesResponse(boolean gmailEnabled) {
    }
}
