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
package de.rwth.idsg.steve.service;

import de.rwth.idsg.steve.SteveException;
import de.rwth.idsg.steve.config.SteveProperties;
import de.rwth.idsg.steve.service.notification.OcppStationSecurityBasicAuthChanged;
import de.rwth.idsg.steve.web.dto.RestCallback;
import ocpp.cp._2015._10.ConfigurationStatus;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;

public class ChargePointConfigUpdaterTest {

    private static final String CHARGE_BOX_ID = "CP";

    private OcppOperationsService ocppOperationsService;
    private ChargePointConfigUpdater updater;

    @BeforeEach
    public void setup() {
        ocppOperationsService = Mockito.mock(OcppOperationsService.class);
        updater = new ChargePointConfigUpdater(
            Mockito.mock(SteveProperties.class),
            Mockito.mock(ChargePointService.class),
            ocppOperationsService,
            Mockito.mock(ChargePointServiceClient.class)
        );
    }

    @ParameterizedTest
    @EnumSource(names = {"ACCEPTED", "REBOOT_REQUIRED"})
    public void testChangedAtStation(ConfigurationStatus status) throws Exception {
        stationRespondsWith(status);
        Assertions.assertDoesNotThrow(this::changePassword);
    }

    @ParameterizedTest
    @EnumSource(names = {"ACCEPTED", "REBOOT_REQUIRED"}, mode = EnumSource.Mode.EXCLUDE)
    public void testNotChangedAtStation(ConfigurationStatus status) throws Exception {
        stationRespondsWith(status);
        Assertions.assertThrows(SteveException.class, this::changePassword);
    }

    private void changePassword() {
        updater.tryToChangeAuthorizationKeyAtStation(new OcppStationSecurityBasicAuthChanged(CHARGE_BOX_ID, "new-password"));
    }

    private void stationRespondsWith(ConfigurationStatus status) throws Exception {
        var callback = new RestCallback<ConfigurationStatus>(Duration.ofSeconds(1), new CountDownLatch(1));
        callback.success(null, CHARGE_BOX_ID, status);
        callback.waitForResponses();
        Mockito.when(ocppOperationsService.changeConfiguration(Mockito.any())).thenReturn(callback);
    }
}
