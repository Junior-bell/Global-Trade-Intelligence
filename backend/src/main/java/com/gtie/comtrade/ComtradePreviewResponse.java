package com.gtie.comtrade;

import java.util.List;

/**
 * Parsed UN Comtrade preview response envelope and its source rows.
 *
 * <p>The parser only returns successful responses with a blank error and a
 * {@code count} matching the number of rows. Rows remain in source order.
 */
public record ComtradePreviewResponse(
        String elapsedTime,
        int count,
        List<ComtradeSourceRow> data,
        String error
) {
    public ComtradePreviewResponse {
        data = List.copyOf(data);
    }
}
