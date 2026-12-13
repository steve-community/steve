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
package de.rwth.idsg.steve.repository.dto;

import de.rwth.idsg.steve.ocpp.OcppSecurityProfile;
import de.rwth.idsg.steve.utils.JsonUtils;
import de.rwth.idsg.steve.web.dto.ocpp.ConfigurationKeyEnum;
import ocpp.cs._2015._10.RegistrationStatus;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.node.ObjectNode;

public record ChargePointRegistration(
    int chargeBoxPk,
    String chargeBoxId,
    RegistrationStatus registrationStatus,
    OcppSecurityProfile securityProfile,
    String hashedAuthPassword,
    @NotNull ObjectNode ocppConfiguration,
    String serialNumber
) {

    public String cpoName() {
        return JsonUtils.getPropertyValueAsString(ocppConfiguration, ConfigurationKeyEnum.CpoName.name());
    }
}
