package com.gtie.reference;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/** Embedded-PostgreSQL integration support for official reference-data tests. */
@SpringBootTest
@ActiveProfiles("local")
abstract class ReferenceIntegrationTestSupport {
    @Autowired protected ReferenceDataLoader loader;
    @Autowired protected ReferenceRepository repository;
    @Autowired protected ReporterReferenceResolver reporterResolver;
    @Autowired protected PartnerReferenceResolver partnerResolver;
    @Autowired protected JdbcClient jdbc;

    @BeforeEach
    void cleanReferenceTables() {
        jdbc.sql("DELETE FROM core.reporter_reference").update();
        jdbc.sql("DELETE FROM core.partner_reference").update();
        jdbc.sql("DELETE FROM core.reference_snapshot").update();
    }

    protected ReferenceLoadResult loadOfficialReporters() {
        return loader.loadReporters(OfficialReferenceFixtures.reportersBytes(),
                OfficialReferenceFixtures.REPORTERS_SOURCE);
    }

    protected ReferenceLoadResult loadOfficialPartners() {
        return loader.loadPartners(OfficialReferenceFixtures.partnersBytes(),
                OfficialReferenceFixtures.PARTNERS_SOURCE);
    }

    protected long countryId(String iso3) {
        return jdbc.sql("SELECT id FROM core.country WHERE iso3 = ?")
                .param(iso3).query(Long.class).single();
    }

    protected long snapshotCount() {
        return jdbc.sql("SELECT COUNT(*) FROM core.reference_snapshot").query(Long.class).single();
    }
}
