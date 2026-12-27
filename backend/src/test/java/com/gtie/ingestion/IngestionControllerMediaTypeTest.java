package com.gtie.ingestion;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IngestionControllerMediaTypeTest extends IngestionControllerTestSupport {
    private static final String VALID_CSV = HEADER + "IND,DEU,2025,X,85,1000,,\n";

    @Test
    void rejectsUnsupportedUploadContentType() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "data.csv", "image/png",
                VALID_CSV.getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(importWithFile(file))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.error").value("Unsupported Media Type"))
                .andExpect(jsonPath("$.message").value(containsString("Unsupported CSV content type")))
                .andExpect(jsonPath("$.message").value(containsString("image/png")))
                .andExpect(jsonPath("$.path").value(IMPORT_URL));
        assertEquals(0L, batchCount());
    }

    @Test
    void rejectsNonMultipartRequestContentType() throws Exception {
        mockMvc.perform(post(IMPORT_URL).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.error").value("Unsupported Media Type"))
                .andExpect(jsonPath("$.message").value(containsString("application/json")))
                .andExpect(jsonPath("$.path").value(IMPORT_URL));
        assertEquals(0L, batchCount());
    }

    @Test
    void rejectsOversizedFileWithPayloadTooLarge() throws Exception {
        byte[] oversized = new byte[25 * 1024 * 1024 + 1];
        MockMultipartFile file = new MockMultipartFile("file", "oversized.csv", "text/csv", oversized);

        mockMvc.perform(importWithFile(file))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.message").value("File exceeds the 25 MB upload limit"))
                .andExpect(jsonPath("$.path").value(IMPORT_URL));
        assertEquals(0L, batchCount());
    }
}
