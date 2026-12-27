package com.gtie.ingestion;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IngestionControllerImportTest extends IngestionControllerTestSupport {

    @Test
    void importsCsvAndReturnsCreatedStructuredStatistics() throws Exception {
        String csv = HEADER + """
                IND,DEU,2025,X,85,1000,,
                IND,WLD,2024,M,84,2000,,
                ZZZ,DEU,2025,X,85,1000,,
                """;

        MvcResult response = mockMvc.perform(validImport("trade-data.csv", csv))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.batchId").isNumber())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.statistics.totalRows").value(3))
                .andExpect(jsonPath("$.statistics.validRows").value(2))
                .andExpect(jsonPath("$.statistics.invalidRows").value(1))
                .andExpect(jsonPath("$.statistics.insertedRows").value(2))
                .andExpect(jsonPath("$.statistics.duplicateRows").value(0))
                .andExpect(jsonPath("$.errorMessage").doesNotExist())
                .andReturn();

        long batchId = onlyBatchId();
        Number returnedBatchId = JsonPath.read(response.getResponse().getContentAsString(), "$.batchId");
        assertEquals(batchId, returnedBatchId.longValue());

        Map<String, Object> batch = batch(batchId);
        assertEquals("COMPLETED", batch.get("status"));
        assertEquals(SOURCE_NAME, batch.get("source_name"));
        assertEquals("https://example.invalid/trade-data.csv", batch.get("source_url"));
        assertEquals("HS2022", batch.get("hs_version"));
        assertEquals("trade-data.csv", batch.get("original_filename"));
        assertEquals("test://controller/trade-data.csv", batch.get("storage_path"));
        assertEquals("controller test", batch.get("notes"));
        assertEquals(3, ((Number) batch.get("total_rows")).intValue());
        assertEquals(2, ((Number) batch.get("accepted_rows")).intValue());
        assertEquals(1, ((Number) batch.get("rejected_rows")).intValue());
        assertEquals(0, ((Number) batch.get("duplicate_rows")).intValue());

        Map<String, Object> sourceFile = jdbc.sql("SELECT * FROM raw.source_file WHERE batch_id = ?")
                .param(batchId).query().singleRow();
        assertEquals("trade-data.csv", sourceFile.get("filename"));
        assertEquals("text/csv", sourceFile.get("content_type"));
        assertEquals(SOURCE_NAME, sourceFile.get("source_name"));
        assertEquals(3, rawRecords(batchId).size());
        assertEquals(2L, countTradeRecords());
        assertEquals(1L, issueCount(batchId));
    }

    @Test
    void rejectsDuplicateUploadWithConflictAndExistingBatchId() throws Exception {
        String csv = HEADER + "IND,DEU,2025,X,85,1000,,\n";
        mockMvc.perform(validImport("first.csv", csv)).andExpect(status().isCreated());
        long batchId = onlyBatchId();

        mockMvc.perform(validImport("renamed.csv", csv))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value(containsString("same SHA-256")))
                .andExpect(jsonPath("$.message").value(containsString(String.valueOf(batchId))))
                .andExpect(jsonPath("$.path").value(IMPORT_URL));

        assertEquals(1L, batchCount());
        assertEquals(1L, countTradeRecords());
    }

    @Test
    void returnsUnprocessableContentWithFailedBatchWhenCsvCannotBeParsed() throws Exception {
        String csv = "reporter,partner,year,flow,hs_code\nIND,DEU,2025,EXPORT,85\n";
        MvcResult response = mockMvc.perform(validImport("missing-value.csv", csv))
                .andExpect(status().is(422))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.batchId").isNumber())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.statistics.totalRows").value(0))
                .andExpect(jsonPath("$.statistics.validRows").value(0))
                .andExpect(jsonPath("$.statistics.invalidRows").value(0))
                .andExpect(jsonPath("$.statistics.insertedRows").value(0))
                .andExpect(jsonPath("$.statistics.duplicateRows").value(0))
                .andExpect(jsonPath("$.errorMessage").value(containsString("CSV parse failed")))
                .andReturn();

        long batchId = onlyBatchId();
        Number returnedBatchId = JsonPath.read(response.getResponse().getContentAsString(), "$.batchId");
        assertEquals(batchId, returnedBatchId.longValue());
        assertEquals("FAILED", batch(batchId).get("status"));
        assertEquals(0L, issueCount(batchId));
        assertEquals(0, rawRecords(batchId).size());
        assertEquals(0L, countTradeRecords());
    }
}
