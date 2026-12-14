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
import de.rwth.idsg.steve.service.ChargePointService;
import de.rwth.idsg.steve.web.dto.ocpp.ChangeConfigurationParams;
import de.rwth.idsg.steve.web.dto.ocpp.ChangeConfigurationParams.ConfigurationKeyType;
import de.rwth.idsg.steve.web.dto.ocpp.ConfigurationKeyEnum;
import ocpp.cp._2015._10.ChangeConfigurationRequest;
import ocpp.cp._2015._10.ChangeConfigurationResponse;
import ocpp.cp._2015._10.ConfigurationStatus;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import jakarta.xml.ws.Response;
import java.util.List;

public class ChangeConfigurationTaskTest {

    private static final String CHARGE_BOX_ID = "CP";

    @Test
    public void testCpoName() {
        ChangeConfigurationParams params = new ChangeConfigurationParams();
        params.setKeyType(ConfigurationKeyType.PREDEFINED);
        params.setConfKey(ConfigurationKeyEnum.CpoName.name());
        params.setValue("SteVe-CPO");

        ChangeConfigurationTask task = new ChangeConfigurationTask(params, null);
        ChangeConfigurationRequest request = task.getOcpp16Request();

        Assertions.assertEquals(ConfigurationKeyEnum.CpoName.name(), request.getKey());
        Assertions.assertEquals(params.getValue(), request.getValue());
    }

    /**
     * https://openchargealliance.org/wp-content/uploads/2025/12/CompliancyTestTool-TestCaseDocument.pdf
     */
    @Test
    public void testAuthorizationKey() {
        String plainText = "OCA_OCTT_admin_test";
        String hex = "4F43415F4F4354545F61646D696E5F74657374";

        ChangeConfigurationParams params = new ChangeConfigurationParams();
        params.setKeyType(ConfigurationKeyType.PREDEFINED);
        params.setConfKey(ConfigurationKeyEnum.AuthorizationKey.name());
        params.setValue(plainText);

        ChangeConfigurationTask task = new ChangeConfigurationTask(params, null);
        ChangeConfigurationRequest request = task.getOcpp16Request();

        Assertions.assertEquals(ConfigurationKeyEnum.AuthorizationKey.name(), request.getKey());
        Assertions.assertTrue(hex.equalsIgnoreCase(request.getValue()));
    }

    @ParameterizedTest
    @EnumSource
    public void testDatabaseUpdateForAuthorizationKey(ConfigurationStatus status) throws Exception {
        var chargePointService = handleResponse(ConfigurationKeyEnum.AuthorizationKey, "new-password", status);

        if (isChangedAtStation(status)) {
            Mockito.verify(chargePointService).updateBasicAuthPassword(CHARGE_BOX_ID, "new-password");
        }
        Mockito.verifyNoMoreInteractions(chargePointService);
    }

    @ParameterizedTest
    @EnumSource
    public void testDatabaseUpdateForSecurityProfile(ConfigurationStatus status) throws Exception {
        var chargePointService = handleResponse(ConfigurationKeyEnum.SecurityProfile, "2", status);

        if (isChangedAtStation(status)) {
            Mockito.verify(chargePointService).updateSecurityProfile(CHARGE_BOX_ID, "2");
        }
        Mockito.verifyNoMoreInteractions(chargePointService);
    }

    private static boolean isChangedAtStation(ConfigurationStatus status) {
        return status == ConfigurationStatus.ACCEPTED || status == ConfigurationStatus.REBOOT_REQUIRED;
    }

    @SuppressWarnings("unchecked")
    private static ChargePointService handleResponse(ConfigurationKeyEnum key, String value,
                                                     ConfigurationStatus status) throws Exception {
        var params = new ChangeConfigurationParams();
        params.setChargePointSelectList(List.of(new ChargePointSelect(OcppProtocol.V_16_JSON, CHARGE_BOX_ID)));
        params.setConfKey(key.name());
        params.setValue(value);

        var chargePointService = Mockito.mock(ChargePointService.class);
        var task = new ChangeConfigurationTask(params, chargePointService);

        Response<ChangeConfigurationResponse> response = Mockito.mock(Response.class);
        Mockito.when(response.get()).thenReturn(new ChangeConfigurationResponse().withStatus(status));
        task.getOcpp16Handler(CHARGE_BOX_ID).handleResponse(response);

        Assertions.assertEquals(status.value(), task.getResultMap().get(CHARGE_BOX_ID).getResponse());
        return chargePointService;
    }
}
