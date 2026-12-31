package com.buildassist.dto;

public final class SpeechDtos {

    private SpeechDtos() {
    }

    public record TranscriptionResponse(String text) {
    }
}
