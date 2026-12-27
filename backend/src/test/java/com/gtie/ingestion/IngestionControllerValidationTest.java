package com.gtie.ingestion;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IngestionControllerValidationTest extends IngestionControllerTestSupport {
    private static final String VALID_CSV = HEADER + "IND,DEU,2025,X,85,1000,,\n";

    @Test
    void rejectsMissingFileWithBadRequest() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart(IMPORT_URL);
        request.param("sourceName", SOURCE_NAME);
        request.param("hsVersion", "HS2022");
        request.param("storagePath", "test://controller/no-file.csv");

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("file is required"))
                .andExpect(jsonPath("$.path").value(IMPORT_URL));
        assertEquals(0L, batchCount());
    }

    @Test
    void rejectsEmptyFileWithBadRequest() throws Exception {
        mockMvc.perform(validImport("empty.csv", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("file must not be empty"));
        assertEquals(0L, batchCount());
    }

    @Test
    void rejectsMissingOrBlankRequiredMetadata() throws Exception {
        MockMultipartHttpServletRequestBuilder missingSource = multipart(IMPORT_URL);
        missingSource.file(csvFile("data.csv", VALID_CSV));
        missingSource.param("hsVersion", "HS2022");
        missingSource.param("storagePath", "test://controller/data.csv");
        mockMvc.perform(missingSource)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("sourceName is required"));

        MockMultipartHttpServletRequestBuilder blankHsVersion = multipart(IMPORT_URL);
        blankHsVersion.file(csvFile("data.csv", VALID_CSV));
        blankHsVersion.param("sourceName", SOURCE_NAME);
        blankHsVersion.param("hsVersion", "   ");
        blankHsVersion.param("storagePath", "test://controller/data.csv");
        mockMvc.perform(blankHsVersion)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("hsVersion is required"));

        MockMultipartHttpServletRequestBuilder missingStorage = multipart(IMPORT_URL);
        missingStorage.file(csvFile("data.csv", VALID_CSV));
        missingStorage.param("sourceName", SOURCE_NAME);
        missingStorage.param("hsVersion", "HS2022");
        mockMvc.perform(missingStorage)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("storagePath is required"));

        assertEquals(0L, batchCount());
    }

    @Test
    void rejectsInvalidSourceUrlWithBadRequest() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart(IMPORT_URL);
        request.file(csvFile("data.csv", VALID_CSV));
        request.param("sourceName", SOURCE_NAME);
        request.param("sourceUrl", "not-a-url");
        request.param("hsVersion", "HS2022");
        request.param("storagePath", "test://controller/data.csv");

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("sourceUrl must be an absolute http(s) URL"));
        assertEquals(0L, batchCount());
    }

    @Test
    void rejectsUnknownHsVersionThroughServiceValidation() throws Exception {
        MockMultipartHttpServletRequestBuilder request = multipart(IMPORT_URL);
        request.file(csvFile("data.csv", VALID_CSV));
        request.param("sourceName", SOURCE_NAME);
        request.param("hsVersion", "HS9999");
        request.param("storagePath", "test://controller/data.csv");

        mockMvc.perform(request)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Unknown HS version: HS9999"));
        assertEquals(0L, batchCount());
    }
}
