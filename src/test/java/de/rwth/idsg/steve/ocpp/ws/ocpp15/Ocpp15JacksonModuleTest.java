/*
 * SteVe - SteckdosenVerwaltung - https://github.com/steve-community/steve
 * Copyright (C) 2013-2026 SteVe Community Team
 * All Rights Reserved.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package de.rwth.idsg.steve.ocpp.ws.ocpp15;

import de.rwth.idsg.steve.ocpp.ws.JsonObjectMapper;
import ocpp.cs._2012._06.MeterValue;
import ocpp.cs._2012._06.MeterValuesRequest;
import ocpp.cs._2012._06.StopTransactionRequest;
import org.joda.time.DateTime;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/**
 * The field with the sampled values is called "value", but some stations send "values". We accept both.
 *
 * https://github.com/steve-community/steve/issues/2198
 */
public class Ocpp15JacksonModuleTest {

    private final ObjectMapper mapper = JsonObjectMapper.INSTANCE.getMapper();

    @Test
    public void testMeterValues() {
        String json = """
            {
              "connectorId": 1,
              "values": [
                {
                  "timestamp": "2026-12-13T15:07:27Z",
                  "value": [{"value": "10"}]
                }
              ]
            }
            """;

        var request = mapper.readValue(json, MeterValuesRequest.class);
        assertMeterValues(request.getValues());
    }

    @Test
    public void testMeterValues_wrongFieldName() {
        String json = """
            {
              "connectorId": 1,
              "values": [
                {
                  "timestamp": "2026-12-13T15:07:27Z",
                  "values": [{"value": "10"}]
                }
              ]
            }
            """;

        var request = mapper.readValue(json, MeterValuesRequest.class);
        assertMeterValues(request.getValues());
    }

    @Test
    public void testMeterValues_bothFieldNames() {
        String json = """
            {
              "connectorId": 1,
              "values": [
                {
                  "timestamp": "2026-12-13T15:07:27Z",
                  "value": [{"value": "10"}],
                  "values": [{"value": "20"}]
                },
                {
                  "timestamp": "2026-12-13T15:07:27Z",
                  "values": [{"value": "20"}],
                  "value": [{"value": "10"}]
                }
              ]
            }
            """;

        var request = mapper.readValue(json, MeterValuesRequest.class);

        Assertions.assertEquals(List.of(List.of("10", "20"), List.of("20", "10")), getReadings(request.getValues()));
    }

    @Test
    public void testMeterValues_bothFieldNames_wrongOneWithoutValues() {
        String json = """
            {
              "connectorId": 1,
              "values": [
                {
                  "timestamp": "2026-12-13T15:07:27Z",
                  "value": [{"value": "10"}],
                  "values": []
                },
                {
                  "timestamp": "2026-12-13T15:07:27Z",
                  "value": [{"value": "10"}],
                  "values": null
                }
              ]
            }
            """;

        var request = mapper.readValue(json, MeterValuesRequest.class);

        Assertions.assertEquals(List.of(List.of("10"), List.of("10")), getReadings(request.getValues()));
    }

    @Test
    public void testMeterValues_empty() {
        String json = """
            {
              "connectorId": 1,
              "values": []
            }
            """;

        var request = mapper.readValue(json, MeterValuesRequest.class);
        Assertions.assertTrue(request.getValues().isEmpty());
    }

    @Test
    public void testStopTransaction() {
        String json = """
            {
              "transactionId": 1,
              "timestamp": "2026-12-13T15:07:27Z",
              "meterStop": 10,
              "transactionData": [
                {
                  "values": [
                    {
                      "timestamp": "2026-12-13T15:07:27Z",
                      "value": [{"value": "10"}]
                    }
                  ]
                }
              ]
            }
            """;

        var request = mapper.readValue(json, StopTransactionRequest.class);
        Assertions.assertEquals(1, request.getTransactionData().size());
        assertMeterValues(request.getTransactionData().getFirst().getValues());
    }

    @Test
    public void testStopTransaction_wrongFieldName() {
        String json = """
            {
              "transactionId": 1,
              "timestamp": "2026-12-13T15:07:27Z",
              "meterStop": 10,
              "transactionData": [
                {
                  "values": [
                    {
                      "timestamp": "2026-12-13T15:07:27Z",
                      "values": [{"value": "10"}]
                    }
                  ]
                }
              ]
            }
            """;

        var request = mapper.readValue(json, StopTransactionRequest.class);
        Assertions.assertEquals(1, request.getTransactionData().size());
        assertMeterValues(request.getTransactionData().getFirst().getValues());
    }

    @Test
    public void testStopTransaction_bothFieldNames() {
        String json = """
            {
              "transactionId": 1,
              "timestamp": "2026-12-13T15:07:27Z",
              "meterStop": 10,
              "transactionData": [
                {
                  "values": [
                    {
                      "timestamp": "2026-12-13T15:07:27Z",
                      "value": [{"value": "10"}],
                      "values": [{"value": "20"}]
                    },
                    {
                      "timestamp": "2026-12-13T15:07:27Z",
                      "values": [{"value": "20"}],
                      "value": [{"value": "10"}]
                    }
                  ]
                }
              ]
            }
            """;

        var request = mapper.readValue(json, StopTransactionRequest.class);

        Assertions.assertEquals(1, request.getTransactionData().size());
        var readings = getReadings(request.getTransactionData().getFirst().getValues());
        Assertions.assertEquals(List.of(List.of("10", "20"), List.of("20", "10")), readings);
    }

    @Test
    public void testStopTransaction_bothFieldNames_wrongOneWithoutValues() {
        String json = """
            {
              "transactionId": 1,
              "timestamp": "2026-12-13T15:07:27Z",
              "meterStop": 10,
              "transactionData": [
                {
                  "values": [
                    {
                      "timestamp": "2026-12-13T15:07:27Z",
                      "value": [{"value": "10"}],
                      "values": []
                    },
                    {
                      "timestamp": "2026-12-13T15:07:27Z",
                      "value": [{"value": "10"}],
                      "values": null
                    }
                  ]
                }
              ]
            }
            """;

        var request = mapper.readValue(json, StopTransactionRequest.class);

        Assertions.assertEquals(1, request.getTransactionData().size());
        var readings = getReadings(request.getTransactionData().getFirst().getValues());
        Assertions.assertEquals(List.of(List.of("10"), List.of("10")), readings);
    }

    private static void assertMeterValues(List<MeterValue> meterValues) {
        Assertions.assertEquals(1, meterValues.size());

        var meterValue = meterValues.getFirst();
        Assertions.assertTrue(DateTime.parse("2026-12-13T15:07:27Z").isEqual(meterValue.getTimestamp()));
        Assertions.assertEquals(1, meterValue.getValue().size());
        Assertions.assertEquals("10", meterValue.getValue().getFirst().getValue());
    }

    private static List<List<String>> getReadings(List<MeterValue> meterValues) {
        return meterValues.stream()
            .map(meterValue -> meterValue.getValue().stream().map(MeterValue.Value::getValue).toList())
            .toList();
    }
}
