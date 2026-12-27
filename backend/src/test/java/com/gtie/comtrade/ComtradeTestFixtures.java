package com.gtie.comtrade;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Loads byte-identical official Comtrade preview fixtures copied from temp/comtrade-research. */
final class ComtradeTestFixtures {
    static final String PREVIEW_500 = "/comtrade/india_germany_2022_exports_HS_preview.json";
    static final String PREVIEW_854430 = "/comtrade/india_germany_2022_854430_exports_HS_preview.json";
    static final String PREVIEW_WORLD_TOTAL = "/comtrade/india_world_2022_exports_TOTAL_HS_preview.json";
    static final String ERROR_RESPONSE = "/comtrade/india_germany_2022_exports_error.json";

    static final String PREVIEW_500_SHA256 =
            "50da5cd196ce022af3e736cf974fcdc9a5caf9bc8d3245041d35bfcfe1771d29";
    static final String PREVIEW_854430_SHA256 =
            "8696301ce56dc07afb66b9778da41f4f2deab670b1f7e0beeafb6e335b37dd62";
    static final String PREVIEW_WORLD_TOTAL_SHA256 =
            "df369ecf41bf6face37a58bc3b4a00552d611b145ccc872edd56beccbb01b3b0";
    static final String ERROR_RESPONSE_SHA256 =
            "e390817fa6765e7756aeeb1539fff015d56af72272feb267beead33fe75df461";

    private ComtradeTestFixtures() {
    }

    static byte[] bytes(String resource) {
        try (InputStream input = ComtradeTestFixtures.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("Missing test fixture resource: " + resource);
            }
            return input.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
