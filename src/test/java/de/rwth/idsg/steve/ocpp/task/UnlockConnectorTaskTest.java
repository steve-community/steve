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
package de.rwth.idsg.steve.ocpp.task;

import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.repository.dto.ChargePointSelect;
import de.rwth.idsg.steve.web.dto.ocpp.UnlockConnectorParams;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;

import jakarta.xml.ws.AsyncHandler;
import jakarta.xml.ws.Response;
import java.util.List;

/**
 * https://github.com/steve-community/steve/issues/2199
 */
public class UnlockConnectorTaskTest {

    private static final String CHARGE_BOX_ID = "CP";

    @ParameterizedTest
    @CsvSource({"ACCEPTED, Unlocked", "REJECTED, UnlockFailed"})
    public void testOcpp12ResponseStatus(ocpp.cp._2010._08.UnlockStatus status, String expected) throws Exception {
        var task = createTask(OcppProtocol.V_12_JSON);
        var response = new ocpp.cp._2010._08.UnlockConnectorResponse().withStatus(status);

        handleResponse(task.getOcpp12Handler(CHARGE_BOX_ID), response);

        assertResponse(task, expected);
    }

    @ParameterizedTest
    @CsvSource({"ACCEPTED, Unlocked", "REJECTED, UnlockFailed"})
    public void testOcpp15ResponseStatus(ocpp.cp._2012._06.UnlockStatus status, String expected) throws Exception {
        var task = createTask(OcppProtocol.V_15_JSON);
        var response = new ocpp.cp._2012._06.UnlockConnectorResponse().withStatus(status);

        handleResponse(task.getOcpp15Handler(CHARGE_BOX_ID), response);

        assertResponse(task, expected);
    }

    private static UnlockConnectorTask createTask(OcppProtocol protocol) {
        var params = new UnlockConnectorParams();
        params.setChargePointSelectList(List.of(new ChargePointSelect(protocol, CHARGE_BOX_ID)));
        return new UnlockConnectorTask(params);
    }

    @SuppressWarnings("unchecked")
    private static <T> void handleResponse(AsyncHandler<T> handler, T payload) throws Exception {
        Response<T> response = Mockito.mock(Response.class);
        Mockito.when(response.get()).thenReturn(payload);
        handler.handleResponse(response);
    }

    private static void assertResponse(UnlockConnectorTask task, String expected) {
        var result = task.getResultMap().get(CHARGE_BOX_ID);
        Assertions.assertNull(result.getErrorMessage());
        Assertions.assertEquals(expected, result.getResponse());
        Assertions.assertTrue(task.isFinished());
    }
}
