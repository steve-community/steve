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
import de.rwth.idsg.steve.web.dto.ocpp.UpdateFirmwareParams;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import jakarta.xml.ws.Response;
import java.net.ConnectException;
import java.util.List;
import java.util.concurrent.ExecutionException;

public class UpdateFirmwareTaskTest {

    private static final String CHARGE_BOX_ID = "CP";

    @ParameterizedTest
    @EnumSource
    @SuppressWarnings("unchecked")
    public void testSuccess(OcppProtocol protocol) {
        var task = createTask(protocol);

        task.getHandler(CHARGE_BOX_ID).handleResponse(Mockito.mock(Response.class));

        var result = task.getResultMap().get(CHARGE_BOX_ID);
        Assertions.assertEquals("OK", result.getResponse());
        Assertions.assertNull(result.getErrorMessage());
        Assertions.assertTrue(task.isFinished());
    }

    /**
     * With SOAP, the handler is also called when the station could not be reached or answered with a fault.
     * In this case, {@link Response#get()} throws.
     */
    @ParameterizedTest
    @EnumSource
    @SuppressWarnings("unchecked")
    public void testFailure(OcppProtocol protocol) throws Exception {
        var task = createTask(protocol);
        var exception = new ExecutionException(new ConnectException("Connection refused"));

        var response = Mockito.mock(Response.class);
        Mockito.when(response.get()).thenThrow(exception);
        task.getHandler(CHARGE_BOX_ID).handleResponse(response);

        var result = task.getResultMap().get(CHARGE_BOX_ID);
        Assertions.assertNull(result.getResponse());
        Assertions.assertEquals(exception.getMessage(), result.getErrorMessage());
        Assertions.assertTrue(task.isFinished());
    }

    private static UpdateFirmwareTask createTask(OcppProtocol protocol) {
        var params = new UpdateFirmwareParams();
        params.setChargePointSelectList(List.of(new ChargePointSelect(protocol, CHARGE_BOX_ID)));
        return new UpdateFirmwareTask(params);
    }
}
