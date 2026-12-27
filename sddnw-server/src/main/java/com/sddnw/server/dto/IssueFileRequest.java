package com.sddnw.server.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Файл задачи: имя и байты строкой base64 (снимок экрана из буфера или с диска). */
public record IssueFileRequest(
        @NotBlank @Size(max = 200) String fileName,
        @NotBlank String data
) {
}
