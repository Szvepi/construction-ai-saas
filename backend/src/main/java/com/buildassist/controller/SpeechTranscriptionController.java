package com.buildassist.controller;

import com.buildassist.dto.SpeechDtos.TranscriptionResponse;
import com.buildassist.security.SecurityUtils;
import com.buildassist.service.GroqSpeechTranscriptionService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/speech")
public class SpeechTranscriptionController {

    private final GroqSpeechTranscriptionService transcriptionService;

    public SpeechTranscriptionController(GroqSpeechTranscriptionService transcriptionService) {
        this.transcriptionService = transcriptionService;
    }

    @PostMapping(value = "/transcriptions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public TranscriptionResponse transcribe(
            @RequestPart(value = "file", required = false) MultipartFile file) {
        return new TranscriptionResponse(
                transcriptionService.transcribe(SecurityUtils.currentUserId(), file));
    }
}
