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

import de.rwth.idsg.steve.ocpp.OcppProtocol;
import de.rwth.idsg.steve.ocpp.OcppTransport;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * @author Sevket Goekay <sevketgokay@gmail.com>
 * @since 29.12.2014
 */
@RequiredArgsConstructor
@EqualsAndHashCode(of = "chargeBoxId")
@Getter
public final class ChargePointSelect {
    private final OcppProtocol ocppProtocol;
    private final String chargeBoxId;
    private final String endpointAddress;

    /**
     * For JSON stations, which have no endpoint address
     */
    public ChargePointSelect(OcppProtocol ocppProtocol, String chargeBoxId) {
        this(ocppProtocol, chargeBoxId, null);
    }

    public boolean isSoap() {
        return OcppTransport.SOAP == ocppProtocol.getTransport();
    }

    public boolean isJson() {
        return OcppTransport.JSON == ocppProtocol.getTransport();
    }
}
