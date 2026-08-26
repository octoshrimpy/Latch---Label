package com.latchandlabel.client.book;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BookExportImportServiceTest {
    @Test
    void compressedAndLegacyPayloadsRoundTrip() throws Exception {
        String json = "{\"v\":3,\"t\":{" + "\"minecraft:stone\":\"building\",".repeat(500)
                + "\"minecraft:dirt\":\"terrain\"}}";
        String compressed = BookExportImportService.encodePayload(json);

        assertTrue(compressed.startsWith("gz:"));
        assertTrue(compressed.length() < json.length());
        assertEquals(json, BookExportImportService.decodePayload(compressed));
        assertEquals(json, BookExportImportService.decodePayload(json));
    }
}
