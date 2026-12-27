package com.gtie.ingestion;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

/** Shared MockMvc setup and multipart helpers for IngestionController tests. */
abstract class IngestionControllerTestSupport extends IngestionServiceTestSupport {
    protected static final String IMPORT_URL = "/api/v1/ingestion/import";
    protected static final String SOURCE_NAME = "SYNTHETIC_CONTROLLER_TEST";

    @Autowired protected WebApplicationContext webApplicationContext;
    protected MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
    }

    protected MockMultipartFile csvFile(String filename, String csv) {
        return new MockMultipartFile("file", filename, "text/csv", csv.getBytes(StandardCharsets.UTF_8));
    }

    protected MockMultipartHttpServletRequestBuilder validImport(String filename, String csv) {
        MockMultipartHttpServletRequestBuilder request = multipart(IMPORT_URL);
        request.file(csvFile(filename, csv));
        request.param("sourceName", SOURCE_NAME);
        request.param("sourceUrl", "https://example.invalid/" + filename);
        request.param("hsVersion", "HS2022");
        request.param("storagePath", "test://controller/" + filename);
        request.param("notes", "controller test");
        return request;
    }

    protected MockMultipartHttpServletRequestBuilder importWithFile(MockMultipartFile file) {
        MockMultipartHttpServletRequestBuilder request = multipart(IMPORT_URL);
        request.file(file);
        request.param("sourceName", SOURCE_NAME);
        request.param("sourceUrl", "https://example.invalid/upload.csv");
        request.param("hsVersion", "HS2022");
        request.param("storagePath", "test://controller/upload.csv");
        return request;
    }

    protected long onlyBatchId() {
        return jdbc.sql("SELECT id FROM raw.import_batch").query(Long.class).single();
    }
}
