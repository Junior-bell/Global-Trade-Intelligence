package com.gtie.reference;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Loads the byte-identical official reference fixtures copied from temp/comtrade-research. */
final class OfficialReferenceFixtures {
    static final String REPORTERS_SHA256 =
            "e4e1114a11f59580428ece93ab22f4a1c2522ff239860bc54d52c94ec4bcd34d";
    static final String PARTNERS_SHA256 =
            "624c1b17fffb8bc74608c4caee4e80f5635bafb479bacf2b17bd7ad94d347a22";

    static final ReferenceSource REPORTERS_SOURCE = new ReferenceSource(
            "UN Comtrade official reporters reference", null, "reporters.json",
            "application/json", "Official reference fixture from research directory");
    static final ReferenceSource PARTNERS_SOURCE = new ReferenceSource(
            "UN Comtrade official partner areas reference", null, "partnerAreas.json",
            "application/json", "Official reference fixture from research directory");

    private static final byte[] REPORTERS = read("/reference/reporters.json");
    private static final byte[] PARTNERS = read("/reference/partnerAreas.json");

    private OfficialReferenceFixtures() {
    }

    static byte[] reportersBytes() {
        return REPORTERS;
    }

    static byte[] partnersBytes() {
        return PARTNERS;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static byte[] read(String resource) {
        try (InputStream input = OfficialReferenceFixtures.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("Missing test fixture resource: " + resource);
            }
            return input.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
